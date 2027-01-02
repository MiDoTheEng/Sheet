package com.sheet.viewer;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Xfermode;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.OverScroller;

import java.util.ArrayList;
import java.util.List;

/**
 * Shows one page and everything drawn on it. Zooming and panning only move pictures that are
 * already made, so they follow the fingers at the screen's full frame rate; the sharp picture
 * catches up from the render thread.
 */
final class PageView extends View {

    interface Host {
        void onViewChanged();

        /** Design: a tap inside walls with the Rooms tool (page units). */
        void onSpaceTap(float px, float py);

        void onPageFling(int dir);

        void onMarksChanged();

        /** Something armed from a menu was put down. */
        default void onPlaced() {
        }

        /** The user double-tapped a text stamp: open it for editing. */
        void onEditStamp(Marks.Stamp s);

        /** The user double-tapped a pipe, duct, fixture or piece of equipment. */
        void onEditSite(Marks.Item it);

        /** The user tapped an item (to edit it), or empty page (it == null). */
        void onTapItem(Marks.Item it);

        /** A point was added to or taken off the pipe/duct being drawn. */
        void onDraftChanged(int points);

        /** A new fixture/equipment stamp of the kind chosen in the MEP bar (or null). */
        Marks.Stamp makeSymbol();

        /** The text a dimension shows (its real length, or a prompt to set the scale). */
        String dimText(Marks.Dim d);

        /** A calibration line was drawn: ask for its real length. */
        void onCalibrate(float pageLength);

        /** A new pipe/duct (system, size, widths set) drawn out of a fixture's "+". */
        Marks.Run newConnectedRun(Marks.Stamp from);

        /** The "+" was tapped instead of dragged. */
        void onPlusTap();

        /** A pen touched the screen for the first time. */
        void onPenSeen();

        /** The box selection changed (Select tool). */
        void onPicked();

        /** The + on an item was tapped (not dragged): choose what to connect. */
        void onPlusPick(Marks.Stamp s);

        /** A quick tap with two fingers (undo) or three fingers (redo). */
        void onFingerTap(int fingers);

        /** The polyline being drawn now has this many points. */
        void onPolyChanged(int points);
    }

    /** What the render thread needs to know about the view. */
    static final class Viewport {
        int page, vw, vh;
        float scale, offX, offY, pageW, pageH, baseScale;
    }

    static final int HAND = 0, PEN = 1, HI = 2, ERASER = 3, RUN = 4, SYMBOL = 5, DIM = 6, CAL = 7, SELECT = 8, SHAPE = 9, POLY = 10, WALL = 11, SPACE = 12;

    private static final int G_NONE = 0, G_NAV = 1, G_DRAW = 2, G_ERASE = 3, G_MOVE = 4,
            G_RESIZE = 5, G_DELETE = 6, G_PINCH = 7, G_RUN_MOVE = 8, G_RUN_DELETE = 9,
            G_RUN_DRAG = 10, G_ROTATE = 11, G_DIM_DRAG = 12, G_PLUS = 13,
            G_DIM_OFF = 14, G_BOX = 15, G_GROUP_MOVE = 16, G_SHAPE = 17, G_ITEM_DRAG = 18, G_POLY = 19, G_RUN_PLUS = 20, G_TIP = 21, G_FIT_BRANCH = 22, G_WALL = 23, G_FIT_FLIP = 24;

    int tool = HAND;
    int penColor = 0xFFE53935, hiColor = 0xFFFFEB3B;
    float penWidthPx, hiWidthPx;

    private Host host;
    private Marks marks;

    private boolean hasPage;
    private int pageIndex;
    private float pageW, pageH;
    private Bitmap base;
    private float baseScale = 1;
    private Bitmap patch;
    private final RectF patchRect = new RectF();
    private float patchScale;

    private float scale = 1, offX, offY, fitScale = 1;
    private final Object lock = new Object();
    private final Viewport pub = new Viewport();
    private boolean pubValid;

    private ArrayList<Marks.Item> items;
    /**
     * Polyline tool: each drag draws one straight leg, from where the pen goes down to where it
     * lifts. A leg started on the end of a polyline carries that polyline on, so what is drawn
     * becomes one polyline (like AutoCAD); it can then be made a pipe, duct or flexible.
     */
    private boolean polyRub;
    private float polySX, polySY, polyRX, polyRY;
    /** The polyline whose end the current leg starts from (null: a new one). */
    private Marks.Stroke polyOn;
    private boolean polyAtStart;
    /** Polyline colour and width (page units) for new ones. */
    int polyColor = 0xFF37474F;
    /** The polyline being drawn: every new leg carries it on from its end until Done. */
    private Marks.Stroke polyCur;

    /** Ends the polyline being drawn (AutoCAD's Enter); returns it (or null). */
    Marks.Stroke polyDone() {
        Marks.Stroke done = polyActive() ? polyCur : null;
        polyCur = null;
        polyRub = false;
        invalidate();
        return done;
    }

    /** Joins the polyline back to its start and ends it (AutoCAD's Close). */
    void polyCloseCur() {
        if (polyCur != null && items != null && items.contains(polyCur) && polyCur.n >= 6) {
            polyOn = polyCur;
            polyAtStart = false;
            polyLeg(polyCur.pts[polyCur.n - 2], polyCur.pts[polyCur.n - 1], polyCur.pts[0], polyCur.pts[1]);
        }
        polyCur = null;
        polyRub = false;
        invalidate();
    }

    /** The last polyline finished (for Close), so its type can be chosen. */
    Marks.Stroke polyLast() {
        return polyCur;
    }

    /** True while a polyline is being drawn (its next leg starts from its end). */
    boolean polyActive() {
        return polyCur != null && items != null && items.contains(polyCur);
    }

    int polyPoints() {
        return 0;
    }

    void polyBack() {
    }

    void polyClear() {
        polyRub = false;
        polyCur = null;
        invalidate();
    }

    void polyClose() {
    }

    void polyFinish(int as, int sys) {
        polyClear();
    }

    /** A polyline point: onto an end / corner nearby, else straight / 45 degrees (or ortho) from the leg's start. */
    private float[] snapPoly(float x, float y, boolean fromStart) {
        float px = Math.max(0, Math.min(pageW, (x - offX) / scale));
        float py = Math.max(0, Math.min(pageH, (y - offY) / scale));
        float best = Ui.dp(getContext(), 16) / scale;
        boolean snapped = false;
        if (!fromStart) {
            polyOn = null;
        }
        if (items != null) {
            for (Marks.Item it : items) {
                float[] q;
                int n;
                if (it instanceof Marks.Run) {
                    q = ((Marks.Run) it).pts;
                    n = ((Marks.Run) it).n;
                } else if (it instanceof Marks.Stroke && ((Marks.Stroke) it).straight) {
                    q = ((Marks.Stroke) it).pts;
                    n = ((Marks.Stroke) it).n;
                } else continue;
                for (int i = 0; i + 1 < n; i += 2) {
                    float d = (float) Math.hypot(q[i] - px, q[i + 1] - py);
                    if (d < best) {
                        best = d;
                        px = q[i];
                        py = q[i + 1];
                        snapped = true;
                        if (!fromStart) {
                            // starting on a polyline's end: this leg carries it on
                            boolean end = it instanceof Marks.Stroke && (i == 0 || i == n - 2);
                            polyOn = end ? (Marks.Stroke) it : null;
                            polyAtStart = i == 0;
                        }
                    }
                }
            }
        }
        if (!snapped && fromStart) {
            float lx = polySX, ly = polySY;
            if (ortho) {
                float[] o = orthoPt(lx, ly, px, py);
                px = o[0];
                py = o[1];
            } else {
                float dx = px - lx, dy = py - ly, len = (float) Math.hypot(dx, dy);
                if (len > 0) {
                    double a = Math.atan2(dy, dx), step = Math.PI / 4, sa = Math.round(a / step) * step;
                    if (Math.abs(a - sa) < Math.toRadians(8)) {
                        px = lx + (float) (Math.cos(sa) * len);
                        py = ly + (float) (Math.sin(sa) * len);
                    }
                }
            }
        }
        return new float[]{px, py};
    }

    /** Puts a drawn leg in: a new polyline, or the one it started from made one leg longer (one undo step). */
    private void polyLeg(float x1, float y1, float x2, float y2) {
        if (Math.hypot(x2 - x1, y2 - y1) < Ui.dp(getContext(), 4) / scale) return;
        Marks.Stroke s = new Marks.Stroke();
        s.straight = true;
        if (polyOn != null && items != null && items.contains(polyOn)) {
            s.color = polyOn.color;
            s.width = polyOn.width;
            if (polyAtStart) {
                s.add(x2, y2);
                for (int i = 0; i + 1 < polyOn.n; i += 2) s.add(polyOn.pts[i], polyOn.pts[i + 1]);
            } else {
                for (int i = 0; i + 1 < polyOn.n; i += 2) s.add(polyOn.pts[i], polyOn.pts[i + 1]);
                s.add(x2, y2);
            }
            marks.replace(pageIndex, java.util.Collections.singletonList((Marks.Item) polyOn), s);
            polyCur = s;
        } else {
            s.color = penColor;
            s.width = Math.max(penWidthPx, Ui.dp(getContext(), 1.5f)) / scale;
            s.add(x1, y1);
            s.add(x2, y2);
            marks.add(pageIndex, s);
            polyCur = s;
        }
        polyOn = null;
        if (host != null) host.onMarksChanged();
    }

    /** The pen hovering over the screen: the polyline's next leg follows it, like the cursor in CAD. */
    @Override
    public boolean onHoverEvent(MotionEvent e) {
        if (false) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_HOVER_MOVE || a == MotionEvent.ACTION_HOVER_ENTER) {
                float[] s = snapPoly(e.getX(), e.getY(), true);
                polyRX = s[0];
                polyRY = s[1];
                polyRub = true;
                invalidate();
                return true;
            } else if (a == MotionEvent.ACTION_HOVER_EXIT) {
                polyRub = false;
                invalidate();
                return true;
            }
        }
        return super.onHoverEvent(e);
    }

    /** Shape tool: 0 rectangle, 1 square, 2 oval, 3 circle; its colour and line width (page units, 0 = auto). */
    int shapeKind;
    /** Walls keep drawing: the next starts at the last one's end (chainX), until a tap or closing the run. */
    boolean wallChain = true;
    float chainX = Float.NaN, chainY = Float.NaN, chainSX = Float.NaN, chainSY = Float.NaN;
    /** Alignment guides while drawing a wall: the corner it lines up with (NaN = none). */
    private float guideX = Float.NaN, guideXy, guideY = Float.NaN, guideYx;

    void endWallChain() {
        chainX = chainY = Float.NaN;
        invalidate();
    }

    /** Every wall corner on the page. */
    private ArrayList<float[]> wallCorners() {
        ArrayList<float[]> out = new ArrayList<>();
        if (items == null) return out;
        for (Marks.Item it : items) {
            if (!(it instanceof Marks.Stroke) || !((Marks.Stroke) it).wall) continue;
            Marks.Stroke s = (Marks.Stroke) it;
            for (int i = 0; i + 1 < s.n; i += 2) out.add(new float[]{s.pts[i], s.pts[i + 1]});
        }
        return out;
    }

    /**
     * Lines the point up with other walls' corners (shown as guides): straight across or straight
     * down from a corner, so rooms come out square. lockX / lockY: that coordinate is held (ortho).
     */
    private float[] alignWall(float x, float y, boolean lockX, boolean lockY) {
        guideX = guideY = Float.NaN;
        float tol = Ui.dp(getContext(), 10) / scale;
        ArrayList<float[]> cs = wallCorners();
        // already on a corner: nothing to line up
        for (float[] c : cs) if (Math.abs(c[0] - x) < 1e-4f && Math.abs(c[1] - y) < 1e-4f) return new float[]{x, y};
        float bx = tol, by = tol, nx = x, ny = y;
        for (float[] c : cs) {
            if (lineDrag && Math.abs(c[0] - lsx) < 1e-4f && Math.abs(c[1] - lsy) < 1e-4f) continue; // its own start
            if (!lockX && Math.abs(c[0] - x) < bx) {
                bx = Math.abs(c[0] - x);
                nx = c[0];
                guideX = c[0];
                guideXy = c[1];
            }
            if (!lockY && Math.abs(c[1] - y) < by) {
                by = Math.abs(c[1] - y);
                ny = c[1];
                guideY = c[1];
                guideYx = c[0];
            }
        }
        return new float[]{nx, ny};
    }

    /** Design: rooms coloured by their group in this system (0 = by type). */
    int groupView;

    /** Design: wall thickness (page units), colour, and a box of four walls in one drag. */
    float wallW;
    int wallColor = 0xFF37474F;
    boolean wallBox;
    /** Design mode: rooms are picked anywhere inside; the type new rooms get; public building. */
    boolean design, designPublic;
    int roomType;

    interface PointPick {
        void pick(float px, float py);
    }

    /** The next tap gives a point on the page (e.g. where a route starts) instead of its usual job. */
    PointPick pointPick;

    /** Review: a picture laid over the page (the comparison), its pixels to page units; a place to flash. */
    Bitmap overlay;
    int overlayPage = -1;
    final Matrix overlayM = new Matrix();
    private final Paint overlayPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    RectF flash;

    float pageWidth() {
        return pageW;
    }

    float pageHeight() {
        return pageH;
    }

    /** Zooms so this part of the page fills the screen, with some room around it. */
    void showRect(RectF r) {
        if (!hasPage || r == null) return;
        int vw = getWidth(), vh = getHeight();
        float w = Math.max(r.width(), 20), h = Math.max(r.height(), 20);
        float s = Math.min(vw / (w * 2.2f), vh / (h * 2.2f));
        scale = Math.max(fitScale, Math.min(maxScale(), s));
        offX = vw / 2f - r.centerX() * scale;
        offY = vh / 2f - r.centerY() * scale;
        flash = new RectF(r);
        viewChanged();
    }
    int shapeColor = 0xFFE53935;
    /** Colour of notes and clouds (from the Notes menu). */
    int noteColor = 0xFFE53935;
    float shapeLw;
    /** The shape being dragged out (screen pixels). */
    private float shX0, shY0, shX1, shY1;

    /** The dragged-out box, made square for squares and circles (screen pixels: l, t, r, b). */
    private float[] shapeBox() {
        float dx = shX1 - shX0, dy = shY1 - shY0;
        if (shapeKind == 1 || shapeKind == 3) {
            float side = Math.max(Math.abs(dx), Math.abs(dy));
            dx = Math.signum(dx == 0 ? 1 : dx) * side;
            dy = Math.signum(dy == 0 ? 1 : dy) * side;
        }
        float x2 = shX0 + dx, y2 = shY0 + dy;
        return new float[]{Math.min(shX0, x2), Math.min(shY0, y2), Math.max(shX0, x2), Math.max(shY0, y2)};
    }

    /** What the Select tool has picked on this page. */
    final ArrayList<Marks.Item> picked = new ArrayList<>();
    /** The selection box being dragged (screen pixels), and how far a group move has gone (page units). */
    private float boxX0, boxY0, boxX1, boxY1, groupDx, groupDy;
    /** A multi-finger tap: when the first finger went down, how many fingers, and the view then. */
    private long tapDownT;
    private int tapFingers;
    private float tapScale, tapOffX, tapOffY;
    private Marks.Stroke cur;
    private Marks.Stamp selected;
    /** The pipe or duct being drawn point by point, and a selected one. */
    private Marks.Run draft, selRun;
    private Marks.Dim selDim;
    /** End style for new dimensions: 0 ticks, 1 arrows, 2 dots. */
    int dimHead;
    /** Colour for new dimensions. */
    int dimColor = 0xFF1E88E5;
    /** A dimension / calibration line or a "+" pipe being dragged out (page units). */
    private boolean lineDrag;
    private float lsx, lsy, lex, ley;
    private float downX, downY;
    private long downT;
    /** This touch already turned the page (so a slow swipe isn't counted twice). */
    private boolean turned;
    /** Dragging out the next stretch of pipe: where the finger is now (page units). */
    private boolean rubber, rubAddedStart;
    private float rubX, rubY;
    /** The last size used for each kind of fixture/equipment, so the next one matches. */
    private final android.util.SparseArray<float[]> symSizes = new android.util.SparseArray<>();
    /** The last rotation given to each kind of fixture/equipment. */
    private final android.util.SparseArray<Float> symRots = new android.util.SparseArray<>();

    /** Remember this fixture's size and rotation for the next one of its kind. */
    void rememberSym(Marks.Stamp s) {
        if (s == null || s.kind != Marks.Stamp.SYM) return;
        symSizes.put(s.sym, new float[]{s.rect.width(), s.rect.height()});
        symRots.put(s.sym, s.rot);
    }
    private final int touchSlop;

    private int gesture = G_NONE;
    private float lastX, lastY, lastFx, lastFy, grabDx, grabDy, grabAspect;
    /** While resizing a turned item: its top-left corner, which stays put (page units). */
    private float anchorX, anchorY;
    private boolean moved;

    private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint white = new Paint();
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint selLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pickFill = new Paint();
    private final Paint boxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final DashPathEffect boxDash;
    private final Paint handle = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handleMark = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Xfermode multiply = new PorterDuffXfermode(PorterDuff.Mode.MULTIPLY);
    private final Matrix tmpM = new Matrix();
    private final RectF tmpR = new RectF();

    private final GestureDetector det;
    private final ScaleGestureDetector scaleDet;
    private final OverScroller scroller;
    private ValueAnimator anim;
    private final float handleR, hitR;

    PageView(Context c) {
        super(c);
        white.setColor(0xFFFFFFFF);
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeCap(Paint.Cap.ROUND);
        ink.setStrokeJoin(Paint.Join.ROUND);
        pickFill.setColor(0x26FFB020);
        boxPaint.setStrokeWidth(Ui.dp(c, 1.5f));
        boxDash = new DashPathEffect(new float[]{Ui.dp(c, 6), Ui.dp(c, 4)}, 0);
        selLine.setStyle(Paint.Style.STROKE);
        selLine.setStrokeWidth(Ui.dp(c, 1.5f));
        selLine.setColor(Ui.ACCENT);
        selLine.setPathEffect(new DashPathEffect(new float[]{Ui.dp(c, 6), Ui.dp(c, 4)}, 0));
        handleMark.setStyle(Paint.Style.STROKE);
        handleMark.setStrokeWidth(Ui.dp(c, 2));
        handleMark.setStrokeCap(Paint.Cap.ROUND);
        handleMark.setColor(0xFFFFFFFF);
        touchSlop = android.view.ViewConfiguration.get(c).getScaledTouchSlop();
        handleR = Ui.dp(c, 13);
        hitR = Ui.dp(c, 24);
        penWidthPx = Ui.dp(c, 3.2f);
        hiWidthPx = Ui.dp(c, 16);
        scroller = new OverScroller(c);

        det = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                if (e2.getPointerCount() > 1 || scaleDet.isInProgress()) return false;
                offX -= dx;
                offY -= dy;
                viewChanged();
                return true;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (scale <= fitScale * 1.05f) {
                    // Whole page on screen: a sideways flick turns the page.
                    if (!turned && Math.abs(vx) > Math.abs(vy) * 1.2f && Math.abs(vx) > Ui.dp(getContext(), 220)) {
                        turned = true;
                        if (host != null) host.onPageFling(vx < 0 ? 1 : -1);
                    }
                    return true;
                }
                float cw = pageW * scale, ch = pageH * scale;
                int minX = cw <= getWidth() ? (int) offX : (int) (getWidth() - cw);
                int maxX = cw <= getWidth() ? (int) offX : 0;
                int minY = ch <= getHeight() ? (int) offY : (int) (getHeight() - ch);
                int maxY = ch <= getHeight() ? (int) offY : 0;
                scroller.fling((int) offX, (int) offY, (int) vx, (int) vy, minX, maxX, minY, maxY);
                postInvalidateOnAnimation();
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (tool == RUN) return true; // taps add route points instead
                Marks.Stamp hit = tool == SELECT ? null : stampAt(e.getX(), e.getY());
                if (hit != null && hit.kind == Marks.Stamp.SYM) {
                    selected = hit;
                    selRun = null;
                    invalidate();
                    if (host != null) host.onEditSite(hit);
                    return true;
                }
                if (hit == null && tool != SELECT) {
                    Marks.Run r = runAt(e.getX(), e.getY());
                    if (r != null) {
                        selRun = r;
                        selected = null;
                        invalidate();
                        if (host != null) host.onEditSite(r);
                        return true;
                    }
                }
                if (hit != null && (hit.kind == Marks.Stamp.TEXT || hit.kind == Marks.Stamp.RECT
                        || hit.kind == Marks.Stamp.OVAL || hit.kind == Marks.Stamp.ROOM)) {
                    selected = hit;
                    invalidate();
                    if (host != null) host.onEditStamp(hit);
                    return true;
                }
                if (tool == SYMBOL) return true;
                float target = scale < fitScale * 1.5f ? fitScale * 3.5f : fitScale;
                animateZoom(target, e.getX(), e.getY());
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                if (pointPick != null) {
                    PointPick pp = pointPick;
                    pointPick = null;
                    float px = (e.getX() - offX) / scale, py = (e.getY() - offY) / scale;
                    // on a unit / riser drawn on the plan: from its middle
                    Marks.Stamp on = stampAt(e.getX(), e.getY());
                    if (on != null && on.kind == Marks.Stamp.SYM) {
                        px = on.rect.centerX();
                        py = on.rect.centerY();
                    }
                    pp.pick(px, py);
                    invalidate();
                    return true;
                }
                if (tool == SPACE) {
                    // on a pipe, unit, fixture, note\u2026: open that (rooms are for the space itself)
                    Marks.Item on = itemAt(e.getX(), e.getY());
                    if (on != null && !(on instanceof Marks.Stamp && ((Marks.Stamp) on).kind == Marks.Stamp.ROOM)
                            && !(on instanceof Marks.Stroke && ((Marks.Stroke) on).wall)) {
                        if (host != null) host.onTapItem(on);
                        return true;
                    }
                    if (host != null) host.onSpaceTap((e.getX() - offX) / scale, (e.getY() - offY) / scale);
                    return true;
                }
                if (tool == WALL) {
                    endWallChain();
                    return true;
                }
                if (tool == RUN || tool == SYMBOL || tool == DIM || tool == CAL) return true;
                if (tool == SELECT) {
                    // a finger tap (pen in use): add / take off the item under it
                    Marks.Item it = itemAt(e.getX(), e.getY());
                    if (it == null) picked.clear();
                    else if (!picked.remove(it)) picked.add(it);
                    invalidate();
                    if (host != null) host.onPicked();
                    return true;
                }
                Marks.Stamp hit = stampAt(e.getX(), e.getY());
                Marks.Run r = hit == null ? runAt(e.getX(), e.getY()) : null;
                Marks.Dim dm = hit == null && r == null ? dimAt(e.getX(), e.getY()) : null;
                selected = hit;
                selRun = r;
                selDim = dm;
                invalidate();
                Marks.Item tapped = hit != null ? hit : r != null ? r : dm != null ? dm : fitAt(e.getX(), e.getY());
                if (tapped == null && tool == HAND) tapped = strokeAt(e.getX(), e.getY());
                if (host != null) host.onTapItem(tapped);
                return true;
            }
        });

        scaleDet = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScaleBegin(ScaleGestureDetector d) {
                lastFx = d.getFocusX();
                lastFy = d.getFocusY();
                return true;
            }

            @Override
            public boolean onScale(ScaleGestureDetector d) {
                float fx = d.getFocusX(), fy = d.getFocusY();
                zoomBy(d.getScaleFactor(), fx, fy);
                offX += fx - lastFx;
                offY += fy - lastFy;
                lastFx = fx;
                lastFy = fy;
                viewChanged();
                return true;
            }
        });
        scaleDet.setQuickScaleEnabled(false);
        scaleDet.setStylusScaleEnabled(false); // the pen's button never zooms
    }

    void setHost(Host h) {
        host = h;
    }

    void setMarks(Marks m) {
        marks = m;
        if (hasPage) items = m.list(pageIndex);
        selected = null;
        invalidate();
    }

    // ---- pictures from the render thread ----

    /** Shows another page. Returns the pictures no longer needed. */
    Bitmap[] setPage(int index, float w, float h, Bitmap b, float bScale) {
        Bitmap[] old = {base, patch};
        scroller.forceFinished(true);
        if (anim != null) anim.cancel();
        pageIndex = index;
        flash = null;
        pageW = w;
        pageH = h;
        base = b;
        baseScale = bScale;
        patch = null;
        hasPage = true;
        items = marks.list(index);
        picked.clear();
        selected = null;
        selRun = null;
        selDim = null;
        if (draft != null) draft.n = 0; // still drawing the same system on the new page
        rubber = false;
        rubAddedStart = false;
        cur = null;
        gesture = G_NONE;
        computeFit();
        scale = fitScale;
        offX = offY = 0;
        viewChanged();
        return old;
    }

    Bitmap setBase(Bitmap b, float bScale) {
        Bitmap old = base;
        base = b;
        baseScale = bScale;
        publish();
        invalidate();
        return old;
    }

    Bitmap setPatch(Bitmap b, RectF r, float s) {
        Bitmap old = patch;
        patch = b;
        if (b != null) {
            patchRect.set(r);
            patchScale = s;
        }
        invalidate();
        return old;
    }

    boolean snapshot(Viewport out) {
        synchronized (lock) {
            if (!pubValid) return false;
            out.page = pub.page;
            out.vw = pub.vw;
            out.vh = pub.vh;
            out.scale = pub.scale;
            out.offX = pub.offX;
            out.offY = pub.offY;
            out.pageW = pub.pageW;
            out.pageH = pub.pageH;
            out.baseScale = pub.baseScale;
            return true;
        }
    }

    private void publish() {
        synchronized (lock) {
            pubValid = hasPage && getWidth() > 0 && getHeight() > 0;
            pub.page = pageIndex;
            pub.vw = getWidth();
            pub.vh = getHeight();
            pub.scale = scale;
            pub.offX = offX;
            pub.offY = offY;
            pub.pageW = pageW;
            pub.pageH = pageH;
            pub.baseScale = baseScale;
        }
    }

    // ---- view position ----

    private void computeFit() {
        if (!hasPage || getWidth() == 0 || getHeight() == 0) return;
        float pad = Ui.dp(getContext(), 6);
        fitScale = Math.min((getWidth() - 2 * pad) / pageW, (getHeight() - 2 * pad) / pageH);
        if (fitScale <= 0) fitScale = 0.01f;
    }

    /** How far past "whole page on screen" the user may zoom. CAD drawings allow much more. */
    float maxZoom = 60f;

    private float maxScale() {
        return Math.max(fitScale * maxZoom, 14f);
    }

    private void zoomBy(float f, float fx, float fy) {
        float ns = Math.max(fitScale, Math.min(maxScale(), scale * f));
        f = ns / scale;
        offX = fx - (fx - offX) * f;
        offY = fy - (fy - offY) * f;
        scale = ns;
    }

    private void clamp() {
        float cw = pageW * scale, ch = pageH * scale;
        int vw = getWidth(), vh = getHeight();
        if (cw <= vw) offX = (vw - cw) / 2f;
        else offX = Math.min(0, Math.max(vw - cw, offX));
        if (ch <= vh) offY = (vh - ch) / 2f;
        else offY = Math.min(0, Math.max(vh - ch, offY));
    }

    private void viewChanged() {
        if (!hasPage) return;
        clamp();
        publish();
        invalidate();
        if (host != null) host.onViewChanged();
    }

    private void animateZoom(final float target, final float fx, final float fy) {
        if (anim != null) anim.cancel();
        final float start = scale;
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(240);
        anim.setInterpolator(new DecelerateInterpolator());
        anim.addUpdateListener(a -> {
            float t = (Float) a.getAnimatedValue();
            float s = (float) (start * Math.pow(target / start, t));
            zoomBy(s / scale, fx, fy);
            viewChanged();
        });
        anim.start();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (!hasPage) return;
        boolean wasFit = scale <= fitScale * 1.02f;
        computeFit();
        if (wasFit || scale < fitScale) scale = fitScale;
        viewChanged();
    }

    @Override
    public void computeScroll() {
        if (scroller.computeScrollOffset()) {
            offX = scroller.getCurrX();
            offY = scroller.getCurrY();
            viewChanged();
        }
    }

    // ---- drawing ----

    @Override
    protected void onDraw(Canvas c) {
        c.drawColor(Ui.BG);
        if (!hasPage) return;

        c.drawRect(offX, offY, offX + pageW * scale, offY + pageH * scale, white);
        if (base != null && !base.isRecycled()) {
            tmpR.set(offX, offY, offX + pageW * scale, offY + pageH * scale);
            c.drawBitmap(base, null, tmpR, bmpPaint);
        }
        if (patch != null && !patch.isRecycled() && patchScale > baseScale) {
            tmpR.set(offX + patchRect.left * scale, offY + patchRect.top * scale,
                    offX + patchRect.right * scale, offY + patchRect.bottom * scale);
            c.drawBitmap(patch, null, tmpR, bmpPaint);
        }

        c.save();
        c.clipRect(offX, offY, offX + pageW * scale, offY + pageH * scale);
        c.translate(offX, offY);
        c.scale(scale, scale);
        if (overlay != null && !overlay.isRecycled() && overlayPage == pageIndex) c.drawBitmap(overlay, overlayM, overlayPaint);
        if (items != null) {
            int num = marks.notesBefore(pageIndex);
            for (int i = 0, n = items.size(); i < n; i++) {
                Marks.Item it = items.get(i);
                drawItem(c, it, Marks.hasNote(it) ? ++num : 0);
            }
        }
        if (cur != null) drawItem(c, cur, 0);
        if (tool == WALL) {
            // the corners there are to snap and line up to, and where the next wall starts
            Paint cp = new Paint(Paint.ANTI_ALIAS_FLAG);
            cp.setStyle(Paint.Style.STROKE);
            cp.setColor(0xFFFF6D00);
            cp.setStrokeWidth(Ui.dp(getContext(), 1.2f) / scale);
            float hs = Ui.dp(getContext(), 3.5f) / scale;
            for (float[] k : wallCorners()) c.drawRect(k[0] - hs, k[1] - hs, k[0] + hs, k[1] + hs, cp);
            if (wallChain && !Float.isNaN(chainX) && !lineDrag) {
                cp.setStyle(Paint.Style.FILL);
                cp.setColor(0xCCFF6D00);
                c.drawCircle(chainX, chainY, Ui.dp(getContext(), 7) / scale, cp);
            }
        }
        if (flash != null) {
            Paint fp = new Paint(Paint.ANTI_ALIAS_FLAG);
            fp.setStyle(Paint.Style.STROKE);
            fp.setColor(0xFFFFB020);
            fp.setStrokeWidth(Ui.dp(getContext(), 3) / scale);
            fp.setPathEffect(new DashPathEffect(new float[]{Ui.dp(getContext(), 8) / scale, Ui.dp(getContext(), 5) / scale}, 0));
            c.drawRect(flash, fp);
        }
        if (draft != null) {
            Mep.drawRun(c, draft, 0);
            handle.setColor(draft.color());
            float dr = Ui.dp(getContext(), 4.5f) / scale;
            for (int i = 0; i + 1 < draft.n; i += 2) c.drawCircle(draft.pts[i], draft.pts[i + 1], dr, handle);
            if (rubber && draft.points() >= 1) {
                ink.setXfermode(null);
                ink.setColor((draft.color() & 0x00FFFFFF) | 0xB0000000);
                ink.setStrokeWidth(draft.w);
                c.drawLine(draft.pts[draft.n - 2], draft.pts[draft.n - 1], rubX, rubY, ink);
                c.drawCircle(rubX, rubY, dr * 1.4f, handle);
            }
        }
        c.restore();

        if (lineDrag) {
            if (tool == DIM || tool == CAL) {
                Marks.Dim pv = new Marks.Dim();
                pv.x1 = lsx;
                pv.y1 = lsy;
                pv.x2 = lex;
                pv.y2 = ley;
                pv.th = Ui.dp(getContext(), 11) / scale;
                pv.head = dimHead;
                pv.color = tool == CAL ? 0xFFE53935 : dimColor;
                if (dimWidth && widthRun != null) {
                    pv.lead = widthLead;
                    pv.text = widthRun.size.trim();
                }
                c.save();
                c.translate(offX, offY);
                c.scale(scale, scale);
                Mep.drawDim(c, pv, tool == CAL ? "known length" : !pv.text.isEmpty() ? pv.text
                        : (host != null ? host.dimText(pv) : ""), true);
                c.restore();
            } else if (tool == WALL) {
                Paint gp = new Paint(Paint.ANTI_ALIAS_FLAG);
                gp.setStyle(Paint.Style.STROKE);
                gp.setColor(0xFFFF6D00);
                gp.setStrokeWidth(Ui.dp(getContext(), 1.2f));
                gp.setPathEffect(new DashPathEffect(new float[]{Ui.dp(getContext(), 6), Ui.dp(getContext(), 4)}, 0));
                if (!Float.isNaN(guideX)) {
                    c.drawLine(offX + guideX * scale, offY + guideXy * scale, offX + lex * scale, offY + ley * scale, gp);
                }
                if (!Float.isNaN(guideY)) {
                    c.drawLine(offX + guideYx * scale, offY + guideY * scale, offX + lex * scale, offY + ley * scale, gp);
                }
                ink.setXfermode(null);
                ink.setColor(0xB037474F);
                ink.setStrokeWidth(Math.max(wallW * scale, Ui.dp(getContext(), 2)));
                Paint.Cap cap = ink.getStrokeCap();
                ink.setStrokeCap(Paint.Cap.SQUARE);
                ink.setColor((wallColor & 0x00FFFFFF) | 0xB0000000);
                if (wallBox) {
                    Paint.Style st = ink.getStyle();
                    ink.setStyle(Paint.Style.STROKE);
                    c.drawRect(offX + Math.min(lsx, lex) * scale, offY + Math.min(lsy, ley) * scale,
                            offX + Math.max(lsx, lex) * scale, offY + Math.max(lsy, ley) * scale, ink);
                    ink.setStyle(st);
                } else {
                    c.drawLine(offX + lsx * scale, offY + lsy * scale, offX + lex * scale, offY + ley * scale, ink);
                }
                ink.setStrokeCap(cap);
                float mmU = marks.scaleOf(pageIndex);
                if (mmU > 0 && wallBox) {
                    Paint lp = new Paint(Paint.ANTI_ALIAS_FLAG);
                    lp.setTextSize(Ui.dp(getContext(), 13));
                    lp.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                    lp.setColor(0xFF37474F);
                    lp.setTextAlign(Paint.Align.CENTER);
                    float bw = Math.abs(lex - lsx) * mmU / 1000f, bh = Math.abs(ley - lsy) * mmU / 1000f;
                    c.drawText(Design.f2(bw) + " \u00D7 " + Design.f2(bh) + " m",
                            offX + (lsx + lex) / 2 * scale, offY + (lsy + ley) / 2 * scale, lp);
                } else if (mmU > 0) {
                    Paint lp = new Paint(Paint.ANTI_ALIAS_FLAG);
                    lp.setTextSize(Ui.dp(getContext(), 13));
                    lp.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                    lp.setColor(0xFF37474F);
                    c.drawText(Marks.fmtLen((float) Math.hypot(lex - lsx, ley - lsy) * mmU, true),
                            offX + lex * scale + Ui.dp(getContext(), 12), offY + ley * scale - Ui.dp(getContext(), 12), lp);
                }
            } else {
                ink.setXfermode(null);
                ink.setColor(0xB000A86B);
                ink.setStrokeWidth(Ui.dp(getContext(), 3.5f));
                c.drawLine(offX + lsx * scale, offY + lsy * scale, offX + lex * scale, offY + ley * scale, ink);
            }
        }
        if (!picked.isEmpty()) {
            float pad = Ui.dp(getContext(), 3);
            for (Marks.Item it : picked) {
                RectF b = Marks.bounds(it);
                tmpR.set(offX + b.left * scale - pad, offY + b.top * scale - pad,
                        offX + b.right * scale + pad, offY + b.bottom * scale + pad);
                c.drawRect(tmpR, pickFill);
                c.drawRect(tmpR, selLine);
            }
        }
        if (tool == POLY && polyActive()) {
            // the polyline being drawn, and its end the next leg starts from
            handle.setColor(Ui.ACCENT);
            c.drawCircle(offX + polyCur.pts[polyCur.n - 2] * scale, offY + polyCur.pts[polyCur.n - 1] * scale,
                    Ui.dp(getContext(), 6), handle);
        }
        if (tool == POLY && polyRub) {
            // like AutoCAD's dynamic input: the leg's length and angle beside it
            float lenU = (float) Math.hypot(polyRX - polySX, polyRY - polySY);
            float mmU = marks.scaleOf(pageIndex);
            double ang = Math.toDegrees(Math.atan2(-(polyRY - polySY), polyRX - polySX));
            if (ang < 0) ang += 360;
            String lab = (mmU > 0 ? Marks.fmtLen(lenU * mmU, true) : "") + (mmU > 0 ? "  " : "")
                    + Math.round(ang) + "\u00B0";
            Paint lp = new Paint(Paint.ANTI_ALIAS_FLAG);
            lp.setTextSize(Ui.dp(getContext(), 13));
            lp.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            float tx = offX + polyRX * scale + Ui.dp(getContext(), 14), ty = offY + polyRY * scale - Ui.dp(getContext(), 14);
            float tw = lp.measureText(lab);
            Paint bgp = new Paint(Paint.ANTI_ALIAS_FLAG);
            bgp.setColor(0xE6202228);
            c.drawRoundRect(tx - Ui.dp(getContext(), 6), ty - Ui.dp(getContext(), 16), tx + tw + Ui.dp(getContext(), 6),
                    ty + Ui.dp(getContext(), 6), Ui.dp(getContext(), 6), Ui.dp(getContext(), 6), bgp);
            lp.setColor(0xFFFFFFFF);
            c.drawText(lab, tx, ty, lp);
            boxPaint.setPathEffect(null);
            boxPaint.setStyle(Paint.Style.STROKE);
            boxPaint.setColor(penColor);
            boxPaint.setStrokeWidth(Math.max(Ui.dp(getContext(), 2), penWidthPx));
            float x1 = offX + polySX * scale, y1 = offY + polySY * scale;
            float x2 = offX + polyRX * scale, y2 = offY + polyRY * scale;
            c.drawLine(x1, y1, x2, y2, boxPaint);
            handle.setColor(penColor);
            c.drawCircle(x1, y1, Ui.dp(getContext(), 4), handle);
            c.drawCircle(x2, y2, Ui.dp(getContext(), 4), handle);
            boxPaint.setStrokeWidth(Ui.dp(getContext(), 1.5f));
        }
        if (gesture == G_SHAPE && moved) {
            float[] b = shapeBox();
            boxPaint.setPathEffect(null);
            boxPaint.setStyle(Paint.Style.STROKE);
            boxPaint.setColor(shapeKind == 4 || shapeKind == 5 ? noteColor : penColor);
            float lwPx = shapeLw > 0 ? shapeLw * scale
                    : Math.max(1.2f * scale, Math.min(b[2] - b[0], b[3] - b[1]) * 0.05f);
            boxPaint.setStrokeWidth(Math.max(1f, lwPx));
            tmpR.set(b[0], b[1], b[2], b[3]);
            if (shapeKind == 4) {
                float[] cp = Mep.cloudPoints(tmpR);
                android.graphics.Path cl = new android.graphics.Path();
                cl.moveTo(cp[0], cp[1]);
                for (int i = 2; i + 1 < cp.length; i += 2) cl.lineTo(cp[i], cp[i + 1]);
                cl.close();
                c.drawPath(cl, boxPaint);
            } else if (shapeKind == 5) {
                // exactly what it will be: the note box, a level shoulder, then the arrow
                Marks.Stamp pv = notePreview;
                pv.kind = Marks.Stamp.TEXT;
                pv.text = "Note";
                pv.boxed = true;
                float[] nat = Marks.StampArt.natural(pv);
                float hh = Ui.dp(getContext(), 30), ww = hh * nat[0] / nat[1];
                pv.rect.set(shX1 - ww / 2, shY1 - hh / 2, shX1 + ww / 2, shY1 + hh / 2);
                pv.lx = shX0;
                pv.ly = shY0;
                boxPaint.setStrokeWidth(Math.max(1.5f, hh * 0.05f));
                boxPaint.setStrokeJoin(Paint.Join.ROUND);
                boxPaint.setStrokeCap(Paint.Cap.ROUND);
                c.drawRect(pv.rect, boxPaint);
                float[] ld = Mep.leader(pv);
                if (ld != null) {
                    android.graphics.Path lp = new android.graphics.Path();
                    lp.moveTo(ld[0], ld[1]);
                    lp.lineTo(ld[2], ld[3]);
                    lp.lineTo(ld[4], ld[5]);
                    lp.moveTo(ld[6], ld[7]);
                    lp.lineTo(ld[4], ld[5]);
                    lp.lineTo(ld[8], ld[9]);
                    c.drawPath(lp, boxPaint);
                }
                boxPaint.setStrokeCap(Paint.Cap.BUTT);
            } else if (shapeKind == 6) {
                int rc = Design.TYPE_COLOR[Design.clampType(roomType)];
                boxPaint.setColor(rc);
                boxPaint.setStrokeWidth(Ui.dp(getContext(), 2));
                c.drawRect(tmpR, boxPaint);
                if (marks.scaleOf(pageIndex) > 0) {
                    float mm = marks.scaleOf(pageIndex);
                    float a = (b[2] - b[0]) / scale * mm / 1000f, bb = (b[3] - b[1]) / scale * mm / 1000f;
                    Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
                    tp.setColor(rc);
                    tp.setTextSize(Ui.dp(getContext(), 13));
                    tp.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                    tp.setTextAlign(Paint.Align.CENTER);
                    c.drawText(Design.f2(a) + " \u00D7 " + Design.f2(bb) + " m  =  " + Design.f1(a * bb) + " m\u00B2",
                            tmpR.centerX(), tmpR.centerY(), tp);
                }
            } else if (shapeKind <= 1) c.drawRect(tmpR, boxPaint);
            else c.drawOval(tmpR, boxPaint);
            boxPaint.setStrokeWidth(Ui.dp(getContext(), 1.5f));
        }
        if (gesture == G_BOX && moved) {
            boolean crossing = boxX1 < boxX0;
            tmpR.set(Math.min(boxX0, boxX1), Math.min(boxY0, boxY1), Math.max(boxX0, boxX1), Math.max(boxY0, boxY1));
            boxPaint.setStyle(Paint.Style.FILL);
            boxPaint.setColor(crossing ? 0x2243A047 : 0x221E88E5);
            c.drawRect(tmpR, boxPaint);
            boxPaint.setStyle(Paint.Style.STROKE);
            boxPaint.setColor(crossing ? 0xFF43A047 : 0xFF1E88E5);
            boxPaint.setPathEffect(crossing ? boxDash : null);
            c.drawRect(tmpR, boxPaint);
        }
        if (selDim != null) {
            float[] L = selDim.line();
            c.drawLine(offX + L[0] * scale, offY + L[1] * scale, offX + L[2] * scale, offY + L[3] * scale, selLine);
            float[] h = dimHandle(selDim);
            handle.setColor(0xFF1E88E5);
            c.drawCircle(h[0], h[1], handleR, handle);
            // a two-way arrow across the line: tap = other side, drag = nearer / farther
            float[] n = selDim.normal();
            float k = handleR * 0.55f, w = handleR * 0.28f;
            float ax = h[0] - n[0] * k, ay = h[1] - n[1] * k, bx = h[0] + n[0] * k, by = h[1] + n[1] * k;
            c.drawLine(ax, ay, bx, by, handleMark);
            c.drawLine(ax, ay, ax + n[0] * w - n[1] * w, ay + n[1] * w + n[0] * w, handleMark);
            c.drawLine(ax, ay, ax + n[0] * w + n[1] * w, ay + n[1] * w - n[0] * w, handleMark);
            c.drawLine(bx, by, bx - n[0] * w - n[1] * w, by - n[1] * w + n[0] * w, handleMark);
            c.drawLine(bx, by, bx - n[0] * w + n[1] * w, by - n[1] * w - n[0] * w, handleMark);
        }
        if (selRun != null && selRun.points() >= 2) {
            android.graphics.Path sp = new android.graphics.Path();
            sp.moveTo(offX + selRun.pts[0] * scale, offY + selRun.pts[1] * scale);
            for (int i = 2; i + 1 < selRun.n; i += 2) {
                sp.lineTo(offX + selRun.pts[i] * scale, offY + selRun.pts[i + 1] * scale);
            }
            c.drawPath(sp, selLine);
            float hx = offX + selRun.pts[0] * scale, hy = offY + selRun.pts[1] * scale;
            handle.setColor(0xFFE53935);
            c.drawCircle(hx, hy, handleR, handle);
            float k = handleR * 0.4f;
            c.drawLine(hx - k, hy - k, hx + k, hy + k, handleMark);
            c.drawLine(hx - k, hy + k, hx + k, hy - k, handleMark);
        }

        if (selected != null) {
            RectF rr = selected.rect;
            float[] tl = stampPt(selected, rr.left, rr.top), tr = stampPt(selected, rr.right, rr.top);
            float[] br = stampPt(selected, rr.right, rr.bottom), bl = stampPt(selected, rr.left, rr.bottom);
            android.graphics.Path outline = new android.graphics.Path();
            outline.moveTo(tl[0], tl[1]);
            outline.lineTo(tr[0], tr[1]);
            outline.lineTo(br[0], br[1]);
            outline.lineTo(bl[0], bl[1]);
            outline.close();
            c.drawPath(outline, selLine);
            // a small item: show the bigger grab frame its handles sit on
            RectF hf = handleFrame(selected);
            if (hf.width() > rr.width() + 0.001f || hf.height() > rr.height() + 0.001f) {
                tl = stampPt(selected, hf.left, hf.top);
                tr = stampPt(selected, hf.right, hf.top);
                br = stampPt(selected, hf.right, hf.bottom);
                bl = stampPt(selected, hf.left, hf.bottom);
                android.graphics.Path fr = new android.graphics.Path();
                fr.moveTo(tl[0], tl[1]);
                fr.lineTo(tr[0], tr[1]);
                fr.lineTo(br[0], br[1]);
                fr.lineTo(bl[0], bl[1]);
                fr.close();
                c.drawPath(fr, pickFill);
                c.drawPath(fr, selLine);
            }
            // rotate handle on a short stem above the top edge
            float[] tc = stampPt(selected, hf.centerX(), hf.top), rh = rotHandle(selected);
            c.drawLine(tc[0], tc[1], rh[0], rh[1], selLine);
            handle.setColor(0xFF1E88E5);
            c.drawCircle(rh[0], rh[1], handleR, handle);
            float ar = handleR * 0.5f;
            c.drawArc(rh[0] - ar, rh[1] - ar, rh[0] + ar, rh[1] + ar, -60, 270, false, handleMark);
            float k = handleR * 0.4f;
            handle.setColor(0xFFE53935);
            c.drawCircle(tl[0], tl[1], handleR, handle);
            c.drawLine(tl[0] - k, tl[1] - k, tl[0] + k, tl[1] + k, handleMark);
            c.drawLine(tl[0] - k, tl[1] + k, tl[0] + k, tl[1] - k, handleMark);
            handle.setColor(Ui.ACCENT);
            c.drawCircle(br[0], br[1], handleR, handle);
            c.drawLine(br[0] - k, br[1] - k, br[0] + k, br[1] + k, handleMark);
            if (!Float.isNaN(selected.lx)) {
                handle.setColor(Ui.ACCENT);
                c.drawCircle(offX + selected.lx * scale, offY + selected.ly * scale, handleR * 0.8f, handle);
            }
            float[] ph = plusHandle(selected);
            if (ph != null) {
                handle.setColor(0xFF00A86B);
                c.drawCircle(ph[0], ph[1], handleR * 1.1f, handle);
                float pk = handleR * 0.55f;
                c.drawLine(ph[0] - pk, ph[1], ph[0] + pk, ph[1], handleMark);
                c.drawLine(ph[0], ph[1] - pk, ph[0], ph[1] + pk, handleMark);
            }
        }
    }

    private void drawItem(Canvas c, Marks.Item it, int num) {
        if (it instanceof Marks.Dim) {
            Marks.Dim d = (Marks.Dim) it;
            Mep.drawDim(c, d, host != null ? host.dimText(d) : "", true);
        } else if (it instanceof Marks.Fit) {
            Mep.drawFit(c, (Marks.Fit) it);
        } else if (it instanceof Marks.Run) {
            Mep.drawRun(c, (Marks.Run) it, num);
        } else if (it instanceof Marks.Stroke) {
            Marks.Stroke s = (Marks.Stroke) it;
            ink.setColor(s.color);
            ink.setStrokeWidth(s.width);
            ink.setXfermode(s.hi ? multiply : null);
            if (s.wall) {
                Paint.Cap cap = ink.getStrokeCap();
                ink.setStrokeCap(Paint.Cap.SQUARE);
                c.drawPath(s.path(), ink);
                ink.setStrokeCap(cap);
            } else {
                c.drawPath(s.path(), ink);
            }
        } else {
            Marks.Stamp st = (Marks.Stamp) it;
            boolean turned = st.rot != 0;
            if (turned) {
                c.save();
                c.rotate(st.rot, st.rect.centerX(), st.rect.centerY());
            }
            drawStamp(c, st, num);
            if (turned) c.restore();
            float[] ld = Mep.leader(st);
            if (ld != null) {
                ink.setXfermode(null);
                ink.setColor(st.color);
                ink.setStyle(Paint.Style.STROKE);
                ink.setStrokeWidth(Math.max(0.6f, st.rect.height() * 0.05f));
                ink.setStrokeJoin(Paint.Join.ROUND);
                ink.setStrokeCap(Paint.Cap.ROUND);
                android.graphics.Path hd = new android.graphics.Path();
                hd.moveTo(ld[0], ld[1]);
                hd.lineTo(ld[2], ld[3]);
                hd.lineTo(ld[4], ld[5]);
                hd.moveTo(ld[6], ld[7]);
                hd.lineTo(ld[4], ld[5]);
                hd.lineTo(ld[8], ld[9]);
                c.drawPath(hd, ink);
            }
        }
    }

    private void drawStamp(Canvas c, Marks.Stamp st, int num) {
        {
            if (st.kind == Marks.Stamp.SIG) {
                Bitmap b = Sig.get(getContext());
                if (b != null) c.drawBitmap(b, null, st.rect, bmpPaint);
            } else if (st.kind == Marks.Stamp.SYM) {
                Mep.drawSym(c, st, num);
            } else if (st.kind == Marks.Stamp.ROOM) {
                Design.drawRoom(c, st, marks.scaleOf(pageIndex), designPublic, groupView);
            } else if (st.kind == Marks.Stamp.RECT || st.kind == Marks.Stamp.OVAL) {
                ink.setXfermode(null);
                ink.setColor(st.color);
                float sw = st.shapeWidth();
                ink.setStrokeWidth(sw);
                float in = sw / 2f;
                if (st.kind == Marks.Stamp.RECT && st.cloud) {
                    float[] cp = Mep.cloudPoints(new RectF(st.rect.left + in, st.rect.top + in,
                            st.rect.right - in, st.rect.bottom - in));
                    android.graphics.Path cl = new android.graphics.Path();
                    cl.moveTo(cp[0], cp[1]);
                    for (int i = 2; i + 1 < cp.length; i += 2) cl.lineTo(cp[i], cp[i + 1]);
                    cl.close();
                    ink.setStrokeJoin(Paint.Join.ROUND);
                    c.drawPath(cl, ink);
                    if (Review.isComment(st)) Review.drawTag(c, st);
                } else if (st.kind == Marks.Stamp.RECT) {
                    c.drawRect(st.rect.left + in, st.rect.top + in,
                            st.rect.right - in, st.rect.bottom - in, ink);
                } else {
                    c.drawOval(st.rect.left + in, st.rect.top + in,
                            st.rect.right - in, st.rect.bottom - in, ink);
                }
            } else {
                float[] nat = Marks.StampArt.natural(st);
                c.save();
                c.translate(st.rect.left, st.rect.top);
                c.scale(st.rect.width() / nat[0], st.rect.height() / nat[1]);
                Marks.StampArt.draw(c, st);
                c.restore();
            }
        }
    }

    /** A point given in the stamp's own (unturned) page frame, as it appears on screen. */
    private float[] stampPt(Marks.Stamp s, float lx, float ly) {
        float cx = s.rect.centerX(), cy = s.rect.centerY(), dx = lx - cx, dy = ly - cy;
        double a = Math.toRadians(s.rot);
        float c = (float) Math.cos(a), n = (float) Math.sin(a);
        return new float[]{offX + (cx + dx * c - dy * n) * scale, offY + (cy + dx * n + dy * c) * scale};
    }

    /** A screen point in the stamp's own (unturned) page frame. */
    private float[] toLocal(Marks.Stamp s, float x, float y) {
        float px = (x - offX) / scale, py = (y - offY) / scale;
        float cx = s.rect.centerX(), cy = s.rect.centerY(), dx = px - cx, dy = py - cy;
        double a = Math.toRadians(-s.rot);
        float c = (float) Math.cos(a), n = (float) Math.sin(a);
        return new float[]{cx + dx * c - dy * n, cy + dx * n + dy * c};
    }

    /** Where the "+" sits on a fixture that takes a pipe or duct (null if it takes none). */
    private float[] plusHandle(Marks.Stamp s) {
        if (s != null) return null; // no + any more: drag from a unit's edge instead
        RectF f = handleFrame(s);
        return stampPt(s, f.right + Ui.dp(getContext(), 24) / scale, f.centerY());
    }

    /** The point on a fixture's outline facing (fx, fy), so a new pipe starts at its edge. */
    private float[] edgePoint(Marks.Stamp s, float fx, float fy) {
        float cx = s.rect.centerX(), cy = s.rect.centerY();
        double a = Math.toRadians(-s.rot);
        float c = (float) Math.cos(a), n = (float) Math.sin(a);
        float dx = (fx - cx) * c - (fy - cy) * n, dy = (fx - cx) * n + (fy - cy) * c;
        float hw = s.rect.width() / 2, hh = s.rect.height() / 2;
        float t = Math.min(dx == 0 ? Float.MAX_VALUE : hw / Math.abs(dx), dy == 0 ? Float.MAX_VALUE : hh / Math.abs(dy));
        if (t == Float.MAX_VALUE) return new float[]{cx, cy};
        float lx = dx * t, ly = dy * t;
        double b = Math.toRadians(s.rot);
        float cb = (float) Math.cos(b), nb = (float) Math.sin(b);
        return new float[]{cx + lx * cb - ly * nb, cy + lx * nb + ly * cb};
    }

    /** Snaps a screen point to pipe/dimension ends, else to straight/45 degree from (sx, sy). */
    private float[] snapLine(float x, float y, boolean fromStart, float sx, float sy) {
        float px = Math.max(0, Math.min(pageW, (x - offX) / scale));
        float py = Math.max(0, Math.min(pageH, (y - offY) / scale));
        float best = Ui.dp(getContext(), 18) / scale;
        boolean snapped = false;
        if (items != null) {
            for (Marks.Item it : items) {
                float[] pts;
                int n;
                if (it instanceof Marks.Run) {
                    pts = ((Marks.Run) it).pts;
                    n = ((Marks.Run) it).n;
                } else if (it instanceof Marks.Dim) {
                    Marks.Dim d = (Marks.Dim) it;
                    pts = new float[]{d.x1, d.y1, d.x2, d.y2};
                    n = 4;
                } else if (it instanceof Marks.Stroke && ((Marks.Stroke) it).wall) {
                    pts = ((Marks.Stroke) it).pts;
                    n = ((Marks.Stroke) it).n;
                } else continue;
                for (int i = 0; i + 1 < n; i += 2) {
                    float d = (float) Math.hypot(pts[i] - px, pts[i + 1] - py);
                    if (d < best) {
                        best = d;
                        px = pts[i];
                        py = pts[i + 1];
                        snapped = true;
                    }
                }
            }
        }
        if (!snapped && fromStart) {
            float dx = px - sx, dy = py - sy, len = (float) Math.hypot(dx, dy);
            if (len > 0) {
                double a = Math.atan2(dy, dx), step = Math.PI / 4, sa = Math.round(a / step) * step;
                if (Math.abs(a - sa) < Math.toRadians(8)) {
                    px = sx + (float) (Math.cos(sa) * len);
                    py = sy + (float) (Math.sin(sa) * len);
                }
            }
        }
        if (ortho && fromStart) {
            float[] o = orthoPt(sx, sy, px, py);
            px = o[0];
            py = o[1];
        }
        return new float[]{px, py};
    }

    /** The side handle of a dimension: the middle of its line, on screen. */
    private float[] dimHandle(Marks.Dim d) {
        float[] L = d.line();
        return new float[]{offX + (L[0] + L[2]) / 2 * scale, offY + (L[1] + L[3]) / 2 * scale};
    }

    /** A pipe (or duct) of this kind that has this point on it (end, corner or along it), or null. */
    private Marks.Run runThrough(float px, float py, int kind) {
        if (items == null) return null;
        float eps = 0.02f;
        Marks.Run along = null;
        for (int k = items.size() - 1; k >= 0; k--) {
            Marks.Item it = items.get(k);
            if (!(it instanceof Marks.Run)) continue;
            Marks.Run r = (Marks.Run) it;
            if (r.kind != kind || !net(r)) continue;
            for (int i = 0; i + 1 < r.n; i += 2) {
                if (Math.abs(r.pts[i] - px) < eps && Math.abs(r.pts[i + 1] - py) < eps) return r; // an end
            }
            if (along == null && r.near(px, py, eps - r.w / 2)) along = r; // a branch along it
        }
        return along;
    }

    /** A pipe (or duct) of this kind that starts or ends exactly at this point, or null. */
    private Marks.Run runEndAt(float px, float py, int kind) {
        if (items == null) return null;
        float eps = 0.02f;
        for (int k = items.size() - 1; k >= 0; k--) {
            Marks.Item it = items.get(k);
            if (!(it instanceof Marks.Run) || ((Marks.Run) it).kind != kind || !net((Marks.Run) it)) continue;
            Marks.Run r = (Marks.Run) it;
            if (r.points() < 2) continue;
            if ((Math.abs(r.pts[0] - px) < eps && Math.abs(r.pts[1] - py) < eps)
                    || (Math.abs(r.pts[r.n - 2] - px) < eps && Math.abs(r.pts[r.n - 1] - py) < eps)) {
                return r;
            }
        }
        return null;
    }

    private static boolean isLast(Marks.Run r, float px, float py) {
        return Math.abs(r.pts[r.n - 2] - px) < 0.02f && Math.abs(r.pts[r.n - 1] - py) < 0.02f;
    }

    /**
     * A new pipe / duct leaving a tee on the side opposite its branch: the tee becomes a cross,
     * the new pipe starting at the main's far wall. Returns whether it did.
     */
    private boolean teeToCross(Marks.Run br, boolean atStart) {
        if (items == null || br.points() < 2) return false;
        int ji = atStart ? 0 : br.n - 2, ni = atStart ? 2 : br.n - 4;
        float jx = br.pts[ji], jy = br.pts[ji + 1];
        float ux = br.pts[ni] - jx, uy = br.pts[ni + 1] - jy, ul = (float) Math.hypot(ux, uy);
        if (ul == 0) return false;
        ux /= ul;
        uy /= ul;
        for (int k = items.size() - 1; k >= 0; k--) {
            Marks.Item it = items.get(k);
            if (!(it instanceof Marks.Fit)) continue;
            Marks.Fit f = (Marks.Fit) it;
            if (f.type != Marks.Fit.TEE || f.kind != br.kind || f.sys != br.sys) continue;
            float tol = Math.max(f.mw, f.w) * 0.9f + Ui.dp(getContext(), 8) / scale;
            if (Math.hypot(jx - f.cx, jy - f.cy) > tol) continue;
            double a = Math.toRadians(f.a1);
            float bx = (float) Math.cos(a), by = (float) Math.sin(a);
            if (ux * bx + uy * by > -0.7f) continue; // must leave the other way from the branch
            double m = Math.toRadians(f.sw);
            float sin = (float) Math.max(0.2, Math.abs(Math.sin(a - m)));
            float wall = f.mw / 2 / sin;
            if (ul > wall * 1.5f) {
                br.pts[ji] = f.cx + ux * wall;
                br.pts[ji + 1] = f.cy + uy * wall;
            } else {
                br.pts[ji] = f.cx;
                br.pts[ji + 1] = f.cy;
            }
            f.type = Marks.Fit.CROSS;
            String bs = br.size.trim();
            if (!bs.isEmpty() && !f.size.contains(bs)) f.size = f.size.isEmpty() ? bs : f.size + "\u00D7" + bs;
            invalidate();
            return true;
        }
        return false;
    }

    /**
     * A new pipe / duct starting (or ending) at an elbow's corner: the elbow becomes a tee — the
     * two pipes it joined run back to the corner, the new one starts there. Returns whether it did.
     */
    private boolean elbowToTee(Marks.Run br, boolean atStart) {
        if (items == null || br.points() < 2) return false;
        int ji = atStart ? 0 : br.n - 2, ni = atStart ? 2 : br.n - 4;
        float jx = br.pts[ji], jy = br.pts[ji + 1];
        for (int k = items.size() - 1; k >= 0; k--) {
            Marks.Item it = items.get(k);
            if (!(it instanceof Marks.Fit)) continue;
            Marks.Fit f = (Marks.Fit) it;
            if (f.type != Marks.Fit.ELBOW || f.kind != br.kind || f.sys != br.sys) continue;
            double a1 = Math.toRadians(f.a1), sw = Math.toRadians(f.sw), mid = a1 + sw / 2;
            float ch = (float) Math.cos(sw / 2);
            if (Math.abs(ch) < 0.05f) continue;
            float d = f.r / ch;
            float kx = f.cx + d * (float) Math.cos(mid), ky = f.cy + d * (float) Math.sin(mid);
            float ax = f.cx + f.r * (float) Math.cos(mid), ay = f.cy + f.r * (float) Math.sin(mid);
            float tol = Math.max(f.w * 0.8f, Ui.dp(getContext(), 16) / scale);
            // the pipes the elbow joined: their ends at the arc's two ends
            float[][] ends = {
                    {f.cx + f.r * (float) Math.cos(a1), f.cy + f.r * (float) Math.sin(a1)},
                    {f.cx + f.r * (float) Math.cos(a1 + sw), f.cy + f.r * (float) Math.sin(a1 + sw)}};
            // started at the joint: its corner, the bend, or where either pipe meets the bend
            float etol = Math.max(f.w * 0.6f, Ui.dp(getContext(), 4) / scale);
            boolean atJoint = Math.hypot(jx - kx, jy - ky) <= tol || Math.hypot(jx - ax, jy - ay) <= tol
                    || Math.hypot(jx - ends[0][0], jy - ends[0][1]) <= etol
                    || Math.hypot(jx - ends[1][0], jy - ends[1][1]) <= etol;
            if (!atJoint) continue;
            float et = Math.max(f.w * 0.5f, Ui.dp(getContext(), 2) / scale);
            Marks.Run[] rs = new Marks.Run[2];
            int[] ri = new int[2];
            for (int e = 0; e < 2; e++) {
                for (Marks.Item o : items) {
                    if (!(o instanceof Marks.Run) || o == br || ((Marks.Run) o).kind != br.kind || ((Marks.Run) o).sys != br.sys) continue;
                    Marks.Run r = (Marks.Run) o;
                    if (r.points() < 2) continue;
                    if (Math.hypot(r.pts[0] - ends[e][0], r.pts[1] - ends[e][1]) < et) {
                        rs[e] = r;
                        ri[e] = 0;
                    } else if (Math.hypot(r.pts[r.n - 2] - ends[e][0], r.pts[r.n - 1] - ends[e][1]) < et) {
                        rs[e] = r;
                        ri[e] = r.n - 2;
                    }
                    if (rs[e] != null) break;
                }
            }
            if (rs[0] == null || rs[1] == null) continue;
            for (int e = 0; e < 2; e++) {
                rs[e].pts[ri[e]] = kx;
                rs[e].pts[ri[e] + 1] = ky;
            }
            marks.remove(pageIndex, f);
            br.pts[ji] = kx;
            br.pts[ji + 1] = ky;
            // which two run straight through (the main) and which leaves it (the branch)
            Marks.Run[] all = {rs[0], rs[1], br};
            int[] idx = {ri[0], ri[1], ji};
            float[][] dir = new float[3][];
            for (int q = 0; q < 3; q++) {
                Marks.Run r = all[q];
                int o = idx[q] == 0 ? 2 : r.n - 4;
                float dx = r.pts[o] - kx, dy = r.pts[o + 1] - ky, l = (float) Math.hypot(dx, dy);
                dir[q] = l > 0 ? new float[]{dx / l, dy / l} : new float[]{1, 0};
            }
            int bi = 2;
            float bestDot = 2;
            for (int q = 0; q < 3; q++) {
                int u = (q + 1) % 3, v = (q + 2) % 3;
                float dot = dir[u][0] * dir[v][0] + dir[u][1] * dir[v][1];
                if (dot < bestDot) { // u and v nearly opposite: they are the main, q the branch
                    bestDot = dot;
                    bi = q;
                }
            }
            Marks.Run brn = all[bi], m = all[(bi + 1) % 3];
            float mx = dir[(bi + 1) % 3][0], my = dir[(bi + 1) % 3][1];
            float bx = dir[bi][0], by = dir[bi][1];
            float mw = Math.max(all[(bi + 1) % 3].w, all[(bi + 2) % 3].w);
            double ang = Math.toDegrees(Math.acos(Math.min(1, Math.abs(mx * bx + my * by))));
            // the branch starts at the main's wall
            float sin = (float) Math.max(0.2, Math.sin(Math.toRadians(ang)));
            float wall = mw / 2 / sin;
            int bj = idx[bi];
            int bo = bj == 0 ? 2 : brn.n - 4;
            float blen = (float) Math.hypot(brn.pts[bo] - kx, brn.pts[bo + 1] - ky);
            if (blen > wall * 1.5f) {
                brn.pts[bj] = kx + bx * wall;
                brn.pts[bj + 1] = ky + by * wall;
            }
            Marks.Fit t = new Marks.Fit();
            t.type = Marks.Fit.TEE;
            t.kind = br.kind;
            t.sys = m.sys;
            t.deg = Math.abs(ang - 90) < 2.5 ? 90 : Math.abs(ang - 45) < 2.5 ? 45 : (int) Math.round(ang);
            String ms = m.size.trim(), bs = brn.size.trim();
            t.size = ms.isEmpty() ? bs : bs.isEmpty() || bs.equals(ms) ? ms : ms + "\u00D7" + bs;
            t.w = brn.w;
            t.mw = mw;
            t.th = Math.max(m.th, brn.th);
            t.cx = kx;
            t.cy = ky;
            t.r = Math.max(t.w, t.mw) * 1.3f;
            t.a1 = (float) Math.toDegrees(Math.atan2(by, bx));
            t.sw = (float) Math.toDegrees(Math.atan2(my, mx));
            marks.add(pageIndex, t);
            return true;
        }
        return false;
    }

    /** Is (px, py) on another pipe / duct of this kind: an end or its side? */
    private boolean onRun(float px, float py, int kind, Marks.Run not) {
        if (items == null) return false;
        for (Marks.Item it : items) {
            if (!(it instanceof Marks.Run) || it == not || ((Marks.Run) it).kind != kind || !net((Marks.Run) it)) continue;
            if (((Marks.Run) it).near(px, py, 0.05f)) return true;
        }
        return false;
    }

    /**
     * Saves a finished pipe / duct and joins it to what it touches: one straight on with the
     * same size merges into it (one pipe); at an angle, an elbow; onto a side, a tee or take-off;
     * straight on with another size, a reducer.
     */
    /** While a run is committed: only runs of its own system join it (water never tees into drainage). */
    private int joinSys = -1;

    private boolean net(Marks.Run r) {
        return joinSys < 0 || r.sys == joinSys;
    }

    void commitRun(Marks.Run done, boolean dim) {
        int keep = joinSys;
        joinSys = done.sys;
        try {
            List<float[]> legs = done.flex ? null : legsOf(done);
            if (legs != null && legs.size() > 1) {
                // a run that turns corners: one straight run per leg, each corner gets its elbow
                int longest = 0;
                float best = -1;
                for (int i = 0; i < legs.size(); i++) {
                    float[] g = legs.get(i);
                    float l = 0;
                    for (int k = 2; k + 1 < g.length; k += 2) l += (float) Math.hypot(g[k] - g[k - 2], g[k + 1] - g[k - 1]);
                    if (l > best) {
                        best = l;
                        longest = i;
                    }
                }
                for (int i = 0; i < legs.size(); i++) {
                    Marks.Run leg = copyRun(done, legs.get(i));
                    if (i != longest) {
                        leg.tag = "";
                        leg.note = "";
                    }
                    commitRun0(leg, dim && i == longest);
                }
            } else {
                commitRun0(done, dim);
            }
        } finally {
            joinSys = keep;
        }
    }

    /** A run split at its corners (turns of 3\u00B0 or more): the points of each straight leg. */
    private static List<float[]> legsOf(Marks.Run r) {
        if (r.points() < 3) return null;
        ArrayList<float[]> out = new ArrayList<>();
        int start = 0;
        for (int i = 2; i + 3 < r.n; i += 2) {
            float ax = r.pts[i] - r.pts[i - 2], ay = r.pts[i + 1] - r.pts[i - 1];
            float bx = r.pts[i + 2] - r.pts[i], by = r.pts[i + 3] - r.pts[i + 1];
            float la = (float) Math.hypot(ax, ay), lb = (float) Math.hypot(bx, by);
            if (la == 0 || lb == 0) continue;
            double turn = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, (ax * bx + ay * by) / (la * lb)))));
            if (turn < 3) continue;
            out.add(java.util.Arrays.copyOfRange(r.pts, start, i + 2));
            start = i;
        }
        out.add(java.util.Arrays.copyOfRange(r.pts, start, r.n));
        return out;
    }

    private static Marks.Run copyRun(Marks.Run o, float[] pts) {
        Marks.Run r = new Marks.Run();
        r.kind = o.kind;
        r.sys = o.sys;
        r.size = o.size;
        r.tag = o.tag;
        r.note = o.note;
        r.load = o.load;
        r.lk = o.lk;
        r.w = o.w;
        r.th = o.th;
        r.col = o.col;
        for (int i = 0; i + 1 < pts.length; i += 2) r.add(pts[i], pts[i + 1]);
        return r;
    }

    /**
     * Pipes and ducts drawn before (or turned from polylines) that turn corners inside one run:
     * split at each corner with an elbow. Returns how many corners got one.
     */
    int elbowAllCorners() {
        if (items == null) return 0;
        ArrayList<Marks.Run> todo = new ArrayList<>();
        for (Marks.Item it : items) {
            if (!(it instanceof Marks.Run)) continue;
            Marks.Run r = (Marks.Run) it;
            List<float[]> legs = r.flex ? null : legsOf(r);
            if (legs != null && legs.size() > 1) todo.add(r);
        }
        int corners = 0;
        int mark = marks.undoMark();
        for (Marks.Run r : todo) {
            corners += legsOf(r).size() - 1;
            marks.remove(pageIndex, r);
            Marks.Run again = copyRun(r, java.util.Arrays.copyOf(r.pts, r.n));
            commitRun(again, false);
        }
        marks.squash(mark);
        invalidate();
        return corners;
    }

    private void commitRun0(Marks.Run done, boolean dim) {
        if (done.points() < 2) return;
        // joined to a pipe / duct given its own colour: the new one takes that colour too
        if (done.col == 0 && items != null) {
            float tol = Math.max(done.w, Ui.dp(getContext(), 4) / scale);
            outer:
            for (int e = 0; e < 2; e++) {
                int i = e == 0 ? 0 : done.n - 2;
                for (Marks.Item it : items) {
                    if (!(it instanceof Marks.Run) || it == done) continue;
                    Marks.Run o = (Marks.Run) it;
                    if (o.col != 0 && o.kind == done.kind && o.near(done.pts[i], done.pts[i + 1], tol + o.w / 2)) {
                        done.col = o.col;
                        break outer;
                    }
                }
                for (Marks.Item it : items) {
                    if (!(it instanceof Marks.Fit)) continue;
                    Marks.Fit f = (Marks.Fit) it;
                    if (f.col != 0 && f.kind == done.kind && f.near(done.pts[i], done.pts[i + 1], tol)) {
                        done.col = f.col;
                        break outer;
                    }
                }
            }
        }
        if (done.flex) {
            flexSystem(done);
            flexEnds(done);
        }
        // Started / ended on a tee, out of its open side: a cross. On an elbow's corner: a tee.
        boolean teeStart = !done.flex && (teeToCross(done, true) || elbowToTee(done, true));
        boolean teeEnd = !done.flex && (teeToCross(done, false) || elbowToTee(done, false));
        // Ortho, landing on another pipe's end: line the free start up so the pipe stays straight.
        if (ortho && !ortho45 && done.points() == 2) {
            float sx = done.pts[0], sy = done.pts[1], ex = done.pts[2], ey = done.pts[3];
            float dx = Math.abs(ex - sx), dy = Math.abs(ey - sy);
            boolean skew = dx > 0.01f && dy > 0.01f && Math.min(dx, dy) < Math.max(dx, dy) * 0.25f;
            if (skew && runEndAt(ex, ey, done.kind) != null && !onRun(sx, sy, done.kind, done)) {
                if (dx < dy) done.pts[0] = ex;
                else done.pts[1] = ey;
            }
        }
        float sx = done.pts[0], sy = done.pts[1];
        float ex = done.pts[done.n - 2], ey = done.pts[done.n - 1];
        Marks.Run inRun = teeStart ? null : runEndAt(sx, sy, done.kind);
        Marks.Run outRun = teeEnd ? null : runEndAt(ex, ey, done.kind);
        if (outRun == inRun) outRun = null;
        ArrayList<Marks.Item> absorbed = new ArrayList<>();
        Marks.Run cur = done;
        boolean mergedStart = false;
        if (inRun != null) {
            boolean inLast = isLast(inRun, sx, sy);
            if (canMerge(inRun, inLast, done, false)) {
                cur = merged(inRun, inLast, done, false);
                absorbed.add(inRun);
                mergedStart = true;
            } else {
                addElbow(inRun, inLast, done, false);
            }
        }
        if (outRun != null) {
            boolean outLast = isLast(outRun, ex, ey);
            if (canMerge(cur, true, outRun, outLast)) {
                cur = merged(cur, true, outRun, outLast);
                absorbed.add(outRun);
            } else {
                addElbow(cur, true, outRun, outLast);
            }
        }
        // Started / ended on the side of another: tee, lateral or take-off.
        if (inRun == null && !mergedStart && !teeStart) addBranchFit(cur, true);
        if (outRun == null && !teeEnd) addBranchFit(cur, false);
        // dimensions of pipes merged away go; the merged pipe gets one
        boolean hadDim = false;
        for (Marks.Item a : absorbed) {
            Marks.Run r = (Marks.Run) a;
            for (Marks.Dim d : dimsOf(r)) {
                marks.remove(pageIndex, d);
                if (d == selDim) selDim = null;
                hadDim = true;
            }
        }
        if (absorbed.isEmpty()) marks.add(pageIndex, cur);
        else marks.replace(pageIndex, absorbed, cur);
        // fittings made at its joints wear its colour
        if (cur.col != 0) {
            for (Marks.Item fi : fitsOf(cur)) {
                Marks.Fit f = (Marks.Fit) fi;
                if (f.col == 0) f.col = cur.col;
            }
        }
        // Joined straight on to one of another size: a reducer.
        updateReducers(cur, false);
        if ((dim || hadDim) && !cur.flex) selDim = addDimFor(cur, false); // a curve gets no straight dimension
        invalidate();
        if (host != null) host.onMarksChanged();
    }

    /**
     * A flexible duct takes the system of what it's connected to: the duct at either end
     * (end or side), else the air terminal at its end.
     */
    private void flexSystem(Marks.Run f) {
        if (items == null) return;
        float tol = Math.max(f.w * 0.6f, Ui.dp(getContext(), 3) / scale);
        int[] ends = {0, f.n - 2};
        // a rigid duct first, then another flexible
        for (int pass = 0; pass < 2; pass++) {
            for (int e : ends) {
                float x = f.pts[e], y = f.pts[e + 1];
                for (Marks.Item it : items) {
                    if (!(it instanceof Marks.Run) || it == f) continue;
                    Marks.Run r = (Marks.Run) it;
                    if (r.kind != Marks.Run.DUCT || r.flex != (pass == 1)) continue;
                    if (r.near(x, y, tol)) {
                        f.sys = r.sys;
                        return;
                    }
                }
            }
        }
        for (int e : ends) {
            float x = f.pts[e], y = f.pts[e + 1];
            for (Marks.Item it : items) {
                if (!(it instanceof Marks.Stamp) || ((Marks.Stamp) it).kind != Marks.Stamp.SYM) continue;
                Marks.Stamp s = (Marks.Stamp) it;
                int c = Mep.connectOf(s.sym);
                if (c < 100) continue;
                RectF b = Marks.bounds(s);
                b.inset(-tol, -tol);
                if (b.contains(x, y)) {
                    f.sys = c - 100;
                    return;
                }
            }
        }
    }

    /**
     * A flexible starting (or ending) on a rigid duct's end carries straight on out of it and
     * is as wide as it there, so the joint is clean; then it bends to wherever it goes.
     */
    private void flexEnds(Marks.Run f) {
        f.t0 = Float.NaN;
        f.t1 = Float.NaN;
        if (items == null || f.points() < 2) return;
        float tol = Math.max(f.w * 0.6f, Ui.dp(getContext(), 4) / scale);
        for (int e = 0; e < 2; e++) {
            int fi = e == 0 ? 0 : f.n - 2;
            float x = f.pts[fi], y = f.pts[fi + 1];
            for (Marks.Item it : items) {
                if (!(it instanceof Marks.Run) || it == f) continue;
                Marks.Run r = (Marks.Run) it;
                if (r.kind != Marks.Run.DUCT || r.flex || r.points() < 2) continue;
                int hit = -1;
                if (Math.hypot(r.pts[0] - x, r.pts[1] - y) < tol) hit = 0;
                else if (Math.hypot(r.pts[r.n - 2] - x, r.pts[r.n - 1] - y) < tol) hit = 1;
                if (hit < 0) continue;
                int ri = hit == 0 ? 0 : r.n - 2, rp = hit == 0 ? 2 : r.n - 4;
                // out of the rigid duct's end
                float ux = r.pts[ri] - r.pts[rp], uy = r.pts[ri + 1] - r.pts[rp + 1];
                float ang = (float) Math.toDegrees(Math.atan2(uy, ux));
                f.pts[fi] = r.pts[ri];
                f.pts[fi + 1] = r.pts[ri + 1];
                if (e == 0) f.t0 = ang;
                else f.t1 = ang + 180; // arriving: travelling into the duct
                f.w = r.w;
                break;
            }
        }
    }

    /**
     * Dimensions that measure this pipe: along it (parallel), their two ends on its line, over its
     * length (allowing for ends trimmed back for elbows since the dimension was made).
     */
    /** Takes items off the page; the dimensions on them go with them (one undo step). */
    void eraseItems(java.util.List<? extends Marks.Item> its) {
        ArrayList<Marks.Item> all = new ArrayList<>(its);
        for (Marks.Item it : its) {
            ArrayList<Marks.Dim> ds = it instanceof Marks.Run ? dimsOf((Marks.Run) it)
                    : it instanceof Marks.Stamp && ((Marks.Stamp) it).kind == Marks.Stamp.SYM
                    ? dimsOnStamp((Marks.Stamp) it) : null;
            if (ds != null) for (Marks.Dim d : ds) if (!all.contains(d)) all.add(d);
        }
        if (all.contains(selDim)) selDim = null;
        if (all.contains(selRun)) selRun = null;
        if (all.contains(selected)) selected = null;
        if (all.size() == 1) marks.remove(pageIndex, all.get(0));
        else marks.removeAll(pageIndex, all);
        invalidate();
    }

    private ArrayList<Marks.Dim> dimsOf(Marks.Run r) {
        ArrayList<Marks.Dim> out = new ArrayList<>();
        if (items == null || r.points() < 2) return out;
        float ax = r.pts[0], ay = r.pts[1], bx = r.pts[r.n - 2], by = r.pts[r.n - 1];
        float L = (float) Math.hypot(bx - ax, by - ay);
        if (L == 0) return out;
        float ux = (bx - ax) / L, uy = (by - ay) / L;
        float perp = r.w / 2 + Ui.dp(getContext(), 3) / scale;
        float ext = Math.max(r.w * 4f, Ui.dp(getContext(), 8) / scale);
        for (Marks.Item it : items) {
            if (!(it instanceof Marks.Dim)) continue;
            Marks.Dim d = (Marks.Dim) it;
            float dl = (float) Math.hypot(d.x2 - d.x1, d.y2 - d.y1);
            if (dl == 0) continue;
            // parallel to the pipe
            float cross = Math.abs(ux * (d.y2 - d.y1) - uy * (d.x2 - d.x1)) / dl;
            if (cross > 0.05f) continue;
            boolean ok = true;
            float[][] ends = {{d.x1, d.y1}, {d.x2, d.y2}};
            for (float[] p : ends) {
                float t = (p[0] - ax) * ux + (p[1] - ay) * uy;
                float off = Math.abs((p[0] - ax) * -uy + (p[1] - ay) * ux);
                if (off > perp || t < -ext || t > L + ext) {
                    ok = false;
                    break;
                }
            }
            // and about as long as the pipe (not a short dimension that happens to sit on it)
            if (ok && Math.abs(dl - L) <= 2 * ext) out.add(d);
        }
        out.addAll(widthDimsOf(r));
        return out;
    }

    /** Width dimensions across this pipe / duct (their middle on it, square to it, as long as it is wide). */
    private ArrayList<Marks.Dim> widthDimsOf(Marks.Run r) {
        ArrayList<Marks.Dim> out = new ArrayList<>();
        if (items == null || r.points() < 2) return out;
        for (Marks.Item it : items) {
            if (!(it instanceof Marks.Dim)) continue;
            Marks.Dim d = (Marks.Dim) it;
            float dl = (float) Math.hypot(d.x2 - d.x1, d.y2 - d.y1);
            if (dl == 0 || Math.abs(dl - r.w) > Math.max(r.w * 0.35f, 0.5f)) continue;
            float mx = (d.x1 + d.x2) / 2, my = (d.y1 + d.y2) / 2;
            if (!r.near(mx, my, Math.max(r.w * 0.1f, 0.3f))) continue;
            // square to the segment it sits on
            for (int i = 2; i + 1 < r.n; i += 2) {
                float sx = r.pts[i] - r.pts[i - 2], sy = r.pts[i + 1] - r.pts[i - 1], sl = (float) Math.hypot(sx, sy);
                if (sl == 0) continue;
                float dot = Math.abs((sx * (d.x2 - d.x1) + sy * (d.y2 - d.y1)) / (sl * dl));
                if (dot < 0.1f) {
                    out.add(d);
                    break;
                }
            }
        }
        return out;
    }

    /** Can a's end and b's end join into one pipe: same kind, system and size, straight on. */
    private static boolean canMerge(Marks.Run a, boolean aLast, Marks.Run b, boolean bLast) {
        if (a.sys != b.sys || a.kind != b.kind) return false;
        if (a.kind != b.kind || a.clampSys() != b.clampSys() || a.points() < 2 || b.points() < 2) return false;
        if (a.flex != b.flex) return false;
        if (a.flex) return true; // flexible ducts joined end to end become one, at any angle
        String as = a.size.trim(), bs = b.size.trim();
        if (!as.isEmpty() && !bs.isEmpty() && !as.equalsIgnoreCase(bs)) return false;
        int ai = aLast ? a.n - 2 : 0, ap = aLast ? a.n - 4 : 2;
        int bi = bLast ? b.n - 2 : 0, bp = bLast ? b.n - 4 : 2;
        float l1 = (float) Math.hypot(a.pts[ai] - a.pts[ap], a.pts[ai + 1] - a.pts[ap + 1]);
        float l2 = (float) Math.hypot(b.pts[bp] - b.pts[bi], b.pts[bp + 1] - b.pts[bi + 1]);
        if (l1 <= 0 || l2 <= 0) return false;
        float ux = (a.pts[ai] - a.pts[ap]) / l1, uy = (a.pts[ai + 1] - a.pts[ap + 1]) / l1;
        float vx = (b.pts[bp] - b.pts[bi]) / l2, vy = (b.pts[bp + 1] - b.pts[bi + 1]) / l2;
        return ux * vx + uy * vy > 0.9986f; // within about 3 degrees of straight
    }

    /** One pipe made of a (its joint end) followed by b (from its joint end); a's details are kept. */
    private static Marks.Run merged(Marks.Run a, boolean aLast, Marks.Run b, boolean bLast) {
        Marks.Run m = new Marks.Run();
        m.kind = a.kind;
        m.sys = a.sys;
        m.size = a.size.trim().isEmpty() ? b.size : a.size;
        m.tag = a.tag.isEmpty() ? b.tag : a.tag;
        m.note = a.note.isEmpty() ? b.note : a.note;
        m.w = a.w;
        m.th = a.th;
        m.flex = a.flex;
        m.col = a.col != 0 ? a.col : b.col;
        m.lk = a.lk != 0 ? a.lk : b.lk;
        m.load = Math.max(a.load, b.load);
        m.t0 = aLast ? a.t0 : a.t1 + 180;
        m.t1 = bLast ? b.t0 + 180 : b.t1;
        // a, ending at the joint (the joint point itself dropped: it is a straight run)
        int an = a.points(), bn = b.points();
        for (int i = 0; i < (a.flex ? an : an - 1); i++) {
            int k = aLast ? i : an - 1 - i;
            m.add(a.pts[k * 2], a.pts[k * 2 + 1]);
        }
        for (int i = 1; i < bn; i++) {
            int k = bLast ? bn - 1 - i : i;
            m.add(b.pts[k * 2], b.pts[k * 2 + 1]);
        }
        return m;
    }

    /**
     * Turns a polyline into pipes or ducts: a piece per straight leg, joined with elbows
     * (and to anything it starts or ends on), exactly as if each leg had been drawn by hand.
     */
    void makeRuns(float[] p, int n, int kind, int sys) {
        makeRuns(p, n, kind, sys, false);
    }

    /** flex: one flexible duct curving through all the points. */
    void makeRuns(float[] p, int n, int kind, int sys, boolean flex) {
        if (n < 4) return;
        if (flex) {
            boolean keepFlex = runFlex;
            runFlex = true;
            Marks.Run r = newDraft(Marks.Run.DUCT, sys);
            runFlex = keepFlex;
            for (int i = 0; i + 1 < n; i += 2) r.add(p[i], p[i + 1]);
            commitRun(r, false);
            return;
        }
        String keep = runSize;
        for (int i = 2; i + 1 < n; i += 2) {
            if (Math.hypot(p[i] - p[i - 2], p[i + 1] - p[i - 1]) < 1e-3) continue;
            Marks.Run r = newDraft(kind, sys);
            r.add(p[i - 2], p[i - 1]);
            r.add(p[i], p[i + 1]);
            commitRun(r, false);
        }
        runSize = keep;
    }

    /** One pipe / duct / flexible through all these points (a polyline made into one), joined to what it touches. */
    Marks.Run makeRun(float[] p, int n, int kind, int sys, boolean flex) {
        if (n < 4) return null;
        boolean keepFlex = runFlex;
        runFlex = flex;
        Marks.Run r = newDraft(kind, sys);
        runFlex = keepFlex;
        for (int i = 0; i + 1 < n; i += 2) r.add(p[i], p[i + 1]);
        commitRun(r, false);
        return r;
    }

    /** While a route is laid: what each new run carries (see Marks.Run.lk). */
    private int routeLk;
    private float routeLoad;

    interface Sizer {
        /** The size for a run carrying this much load to this many outlets. */
        String size(float load, int count);
    }

    /**
     * Lays a route: from (sx, sy) a feeder to a straight trunk, the trunk along the way the
     * targets spread, and a branch square off it to each target (ending on the target's edge
     * that faces the trunk). Each stretch of trunk is sized for what is still downstream of it,
     * with the step down just past each branch; tees, elbows and reducers come as when drawn by hand.
     */
    void route(int kind, int sys, float sx, float sy, RectF[] tg, float[] load, Sizer main, String[] branch, int lk) {
        routeLk = lk;
        try {
            route0(kind, sys, sx, sy, tg, load, main, branch);
        } finally {
            routeLk = 0;
            routeLoad = 0;
        }
    }

    private void route0(int kind, int sys, float sx, float sy, RectF[] tg, float[] load, Sizer main, String[] branch) {
        int m = tg.length;
        if (m == 0 || items == null) return;
        float mm = marks.scaleOf(pageIndex);
        float minX = sx, maxX = sx, minY = sy, maxY = sy;
        for (RectF r : tg) {
            minX = Math.min(minX, r.centerX());
            maxX = Math.max(maxX, r.centerX());
            minY = Math.min(minY, r.centerY());
            maxY = Math.max(maxY, r.centerY());
        }
        final boolean horiz = maxX - minX >= maxY - minY;
        float su = horiz ? sx : sy, sv = horiz ? sy : sx;
        float d = mm > 0 ? 450f / mm : Ui.dp(getContext(), 16) / scale;
        float[] u = new float[m], v = new float[m], ou = new float[m], hv = new float[m];
        float tv = 0, all = 0;
        for (int i = 0; i < m; i++) {
            u[i] = horiz ? tg[i].centerX() : tg[i].centerY();
            v[i] = horiz ? tg[i].centerY() : tg[i].centerX();
            hv[i] = (horiz ? tg[i].height() : tg[i].width()) / 2;
            ou[i] = u[i];
            tv += v[i];
            all += load[i];
        }
        tv /= m;
        // keep the trunk clear of the targets themselves
        for (int it = 0; it < 8; it++) {
            boolean clash = false;
            for (int i = 0; i < m; i++) if (Math.abs(v[i] - tv) < hv[i] + d * 1.5f) clash = true;
            if (!clash) break;
            tv += d * 2;
        }
        // a branch can't come off where the feeder joins
        for (int i = 0; i < m; i++) {
            if (Math.abs(u[i] - su) < d * 1.5f) u[i] = su + (u[i] >= su ? 1 : -1) * d * 1.5f;
        }
        String keep = runSize;
        routeLoad = all;
        if (Math.abs(sv - tv) > d * 0.2f) seg(kind, sys, horiz, su, sv, su, tv, main.size(all, m));
        for (int dir = 1; dir >= -1; dir -= 2) {
            ArrayList<Integer> idx = new ArrayList<>();
            for (int i = 0; i < m; i++) if ((u[i] - su) * dir > 0) idx.add(i);
            final int fd = dir;
            final float fsu = su;
            final float[] fu = u;
            java.util.Collections.sort(idx, (a, b) -> Float.compare((fu[a] - fsu) * fd, (fu[b] - fsu) * fd));
            float rem = 0;
            for (int i : idx) rem += load[i];
            int cnt = idx.size();
            float from = su, segLoad = rem;
            int segCnt = cnt;
            for (int k = 0; k < idx.size(); k++) {
                int i = idx.get(k);
                rem -= load[i];
                cnt--;
                if (k == idx.size() - 1) {
                    routeLoad = segLoad;
                    seg(kind, sys, horiz, from, tv, u[i], tv, main.size(segLoad, segCnt));
                    break;
                }
                float next = u[idx.get(k + 1)];
                if (Math.abs(next - u[i]) < d * 2) continue;
                float to = u[i] + dir * d;
                routeLoad = segLoad;
                seg(kind, sys, horiz, from, tv, to, tv, main.size(segLoad, segCnt));
                from = to;
                segLoad = rem;
                segCnt = cnt;
            }
        }
        for (int i = 0; i < m; i++) {
            float endV = v[i] + (tv > v[i] ? hv[i] : -hv[i]);
            String bs = branch[i];
            routeLoad = load[i];
            if (Math.abs(endV - tv) < d * 0.2f) continue;
            if (Math.abs(ou[i] - u[i]) > 1e-3f) {
                float[] p = horiz ? new float[]{u[i], tv, u[i], endV, ou[i], endV}
                        : new float[]{tv, u[i], endV, u[i], endV, ou[i]};
                runSize = bs;
                makeRun(p, 6, kind, sys, false);
            } else {
                seg(kind, sys, horiz, u[i], tv, u[i], endV, bs);
            }
        }
        runSize = keep;
        invalidate();
    }

    private void seg(int kind, int sys, boolean horiz, float u0, float v0, float u1, float v1, String size) {
        if (Math.hypot(u1 - u0, v1 - v0) < 1e-3f) return;
        runSize = size == null ? "" : size;
        float[] p = horiz ? new float[]{u0, v0, u1, v1} : new float[]{v0, u0, v1, u1};
        makeRun(p, 4, kind, sys, false);
    }

    /** Fittings that sit on this pipe / duct's ends or along it. */
    ArrayList<Marks.Item> fitsOf(Marks.Run r) {
        ArrayList<Marks.Item> out = new ArrayList<>();
        if (items == null) return out;
        float tol = r.w * 0.6f + Ui.dp(getContext(), 2) / scale;
        for (Marks.Item it : items) {
            if (!(it instanceof Marks.Fit)) continue;
            Marks.Fit f = (Marks.Fit) it;
            if (f.kind != r.kind) continue;
            boolean on;
            if (f.type == Marks.Fit.ELBOW) {
                double a1 = Math.toRadians(f.a1), a2 = Math.toRadians(f.a1 + f.sw);
                on = r.near(f.cx + f.r * (float) Math.cos(a1), f.cy + f.r * (float) Math.sin(a1), tol)
                        || r.near(f.cx + f.r * (float) Math.cos(a2), f.cy + f.r * (float) Math.sin(a2), tol);
            } else if (f.type == Marks.Fit.REDUCER) {
                double a = Math.toRadians(f.a1);
                float dx = (float) Math.cos(a) * f.r / 2, dy = (float) Math.sin(a) * f.r / 2;
                on = r.near(f.cx - dx, f.cy - dy, tol) || r.near(f.cx + dx, f.cy + dy, tol);
            } else {
                on = r.near(f.cx, f.cy, tol + f.mw / 2);
            }
            if (on) out.add(f);
        }
        return out;
    }

    /**
     * Makes a pipe / duct something else: to = 0 a plain polyline, 1 a pipe, 2 a duct, 3 a
     * flexible duct (of system sys, size). Its points stay; old fittings on it go. One undo step.
     */
    void changeRunType(Marks.Run r, int to, int sys, String size) {
        ArrayList<Marks.Item> old = fitsOf(r);
        old.add(0, r);
        if (to == 0) {
            Marks.Stroke s = new Marks.Stroke();
            s.straight = true;
            s.color = r.color();
            s.width = Math.max(penWidthPx, Ui.dp(getContext(), 1.5f)) / scale;
            for (int i = 0; i + 1 < r.n; i += 2) s.add(r.pts[i], r.pts[i + 1]);
            marks.replace(pageIndex, old, s);
        } else {
            int kind = to == 1 ? Marks.Run.PIPE : Marks.Run.DUCT;
            Marks.Run m = new Marks.Run();
            m.kind = kind;
            m.flex = to == 3;
            m.sys = sys;
            m.size = kind == r.kind ? r.size : size;
            m.tag = r.tag;
            m.note = r.note;
            m.w = kind == r.kind ? r.w : newRunW(kind);
            m.th = r.th;
            for (int i = 0; i + 1 < r.n; i += 2) m.add(r.pts[i], r.pts[i + 1]);
            marks.replace(pageIndex, old, m);
            if (m.flex) {
                flexSystem(m);
                flexEnds(m);
            }
        }
        selRun = null;
        invalidate();
        if (host != null) host.onMarksChanged();
    }

    /** Fewer points along a freehand line: corners kept, wobble dropped (tol in page units). */
    static float[] simplify(float[] p, int n, float tol) {
        int count = n / 2;
        if (count <= 2) return java.util.Arrays.copyOf(p, n);
        boolean[] keep = new boolean[count];
        keep[0] = keep[count - 1] = true;
        java.util.ArrayDeque<int[]> st = new java.util.ArrayDeque<>();
        st.push(new int[]{0, count - 1});
        while (!st.isEmpty()) {
            int[] s = st.pop();
            int a = s[0], b = s[1];
            float ax = p[a * 2], ay = p[a * 2 + 1], bx = p[b * 2], by = p[b * 2 + 1];
            float dx = bx - ax, dy = by - ay, len = (float) Math.hypot(dx, dy);
            float far = -1;
            int idx = -1;
            for (int i = a + 1; i < b; i++) {
                float x = p[i * 2], y = p[i * 2 + 1];
                float d = len == 0 ? (float) Math.hypot(x - ax, y - ay) : Math.abs(dy * x - dx * y + bx * ay - by * ax) / len;
                if (d > far) {
                    far = d;
                    idx = i;
                }
            }
            if (idx >= 0 && far > tol) {
                keep[idx] = true;
                st.push(new int[]{a, idx});
                st.push(new int[]{idx, b});
            }
        }
        float[] out = new float[n];
        int m = 0;
        for (int i = 0; i < count; i++) {
            if (keep[i]) {
                out[m++] = p[i * 2];
                out[m++] = p[i * 2 + 1];
            }
        }
        return java.util.Arrays.copyOf(out, m);
    }

    /**
     * Where run a's end meets run b's end (a flows in, b flows out) at 90 or 45 degrees:
     * both are trimmed back and an elbow bend joins them.
     */
    private void addElbow(Marks.Run a, boolean aLast, Marks.Run b, boolean bLast) {
        if (a.points() < 2 || b.points() < 2) return;
        if (a.flex || b.flex) return; // a flexible duct just bends, no fitting
        int ai = aLast ? a.n - 2 : 0, ap = aLast ? a.n - 4 : 2;
        int bi = bLast ? b.n - 2 : 0, bp = bLast ? b.n - 4 : 2;
        float jx = a.pts[ai], jy = a.pts[ai + 1];
        float l1 = (float) Math.hypot(jx - a.pts[ap], jy - a.pts[ap + 1]);
        float l2 = (float) Math.hypot(b.pts[bp] - jx, b.pts[bp + 1] - jy);
        if (l1 <= 0 || l2 <= 0) return;
        float u1x = (jx - a.pts[ap]) / l1, u1y = (jy - a.pts[ap + 1]) / l1;
        float u2x = (b.pts[bp] - jx) / l2, u2y = (b.pts[bp + 1] - jy) / l2;
        double turn = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, u1x * u2x + u1y * u2y))));
        // Any angle gets an elbow; within a couple of degrees of 90 / 45 it counts as exactly that.
        if (turn < 3 || turn > 165) return; // straight on, or doubling back
        int deg;
        if (Math.abs(turn - 90) < 2.5) deg = 90;
        else if (Math.abs(turn - 45) < 2.5) deg = 45;
        else deg = (int) Math.round(turn);
        float w = Math.max(a.w, b.w);
        float r = a.kind == Marks.Run.DUCT ? w : w * 3f;
        float tan = (float) Math.tan(Math.toRadians(turn) / 2);
        float t = r * tan;
        float tMax = Math.min(l1, l2) / 1.3f;
        if (t > tMax) {
            // short legs or a sharp turn: a tighter bend, as long as it still looks like one
            float rMin = a.kind == Marks.Run.DUCT ? w * 0.5f : w * 1.2f;
            r = tMax / tan;
            if (r < rMin) return; // too short to bend
            t = r * tan;
        }
        float t1x = jx - u1x * t, t1y = jy - u1y * t, t2x = jx + u2x * t, t2y = jy + u2y * t;
        float sg = (u1x * u2y - u1y * u2x) >= 0 ? 1 : -1;
        float cx = t1x - u1y * sg * r, cy = t1y + u1x * sg * r;
        float a1 = (float) Math.toDegrees(Math.atan2(t1y - cy, t1x - cx));
        float a2 = (float) Math.toDegrees(Math.atan2(t2y - cy, t2x - cx));
        float sw = a2 - a1;
        while (sw > 180) sw -= 360;
        while (sw <= -180) sw += 360;
        a.pts[ai] = t1x;
        a.pts[ai + 1] = t1y;
        b.pts[bi] = t2x;
        b.pts[bi + 1] = t2y;
        Marks.Fit f = new Marks.Fit();
        f.kind = a.kind;
        f.sys = b.sys;
        f.size = !b.size.isEmpty() ? b.size : a.size;
        f.deg = deg;
        f.w = w;
        f.th = Math.max(a.th, b.th);
        f.cx = cx;
        f.cy = cy;
        f.r = r;
        f.a1 = a1;
        f.sw = sw;
        marks.add(pageIndex, f);
    }

    /**
     * If the new run's start (or end) sits on the side of another run of the same kind,
     * adds the branch fitting there: a tee or lateral for pipes, a take-off shoe for ducts.
     */
    private void addBranchFit(Marks.Run br, boolean atStart) {
        if (items == null || br.points() < 2) return;
        if (teeToCross(br, atStart)) return;
        int ji = atStart ? 0 : br.n - 2, ni = atStart ? 2 : br.n - 4;
        float jx = br.pts[ji], jy = br.pts[ji + 1];
        float grab = Ui.dp(getContext(), 6) / scale;
        // the nearest main of the same kind whose body (not its end) the branch starts on
        Marks.Run m = null;
        float bestD = Float.MAX_VALUE, qx = 0, qy = 0, mx = 0, my = 0;
        for (int k = items.size() - 1; k >= 0; k--) {
            Marks.Item it = items.get(k);
            if (!(it instanceof Marks.Run) || it == br) continue;
            Marks.Run r = (Marks.Run) it;
            if (r.kind != br.kind || r.sys != br.sys) continue;
            for (int i = 2; i + 1 < r.n; i += 2) {
                float ax = r.pts[i - 2], ay = r.pts[i - 1], dx = r.pts[i] - ax, dy = r.pts[i + 1] - ay;
                float len2 = dx * dx + dy * dy;
                if (len2 == 0) continue;
                float len = (float) Math.sqrt(len2);
                float t = ((jx - ax) * dx + (jy - ay) * dy) / len2;
                // keep clear of the main's ends (that's an elbow, not a branch)
                float endClear = Math.max(r.w, br.w) * 0.5f / len;
                if (t <= endClear || t >= 1 - endClear) continue;
                float px = ax + t * dx, py = ay + t * dy;
                float d = (float) Math.hypot(px - jx, py - jy);
                if (d > r.w / 2 + grab || d >= bestD) continue;
                bestD = d;
                m = r;
                qx = px;
                qy = py;
                mx = dx / len;
                my = dy / len;
            }
        }
        if (m == null) return;
        // the branch's direction, measured from the main's centre line
        float bl = (float) Math.hypot(br.pts[ni] - qx, br.pts[ni + 1] - qy);
        if (bl <= 0) return;
        float ux = (br.pts[ni] - qx) / bl, uy = (br.pts[ni + 1] - qy) / bl;
        double ang = Math.toDegrees(Math.acos(Math.min(1, Math.abs(ux * mx + uy * my))));
        if (ang < 10) return; // running along the main, not off it
        int deg;
        if (Math.abs(ang - 90) < 2.5) deg = 90;
        else if (Math.abs(ang - 45) < 2.5) deg = 45;
        else deg = (int) Math.round(ang);
        Marks.Fit f = new Marks.Fit();
        f.type = br.kind == Marks.Run.DUCT ? Marks.Fit.TAKEOFF : Marks.Fit.TEE;
        f.kind = br.kind;
        f.sys = m.sys;
        f.deg = deg;
        String ms = m.size.trim(), bs = br.size.trim();
        f.size = ms.isEmpty() ? bs : bs.isEmpty() || bs.equals(ms) ? ms : ms + "\u00D7" + bs;
        f.w = br.w;
        f.mw = m.w;
        f.th = Math.max(m.th, br.th);
        f.cx = qx;
        f.cy = qy;
        f.r = Math.max(m.w, br.w) * 1.3f;
        f.a1 = (float) Math.toDegrees(Math.atan2(uy, ux));
        f.sw = (float) Math.toDegrees(Math.atan2(my, mx));
        if (f.type == Marks.Fit.TAKEOFF) {
            // The branch duct starts where the shoe ends, so the two meet cleanly.
            float reach = Mep.shoeReach(f);
            if (bl <= reach * 1.2f) return; // too short for a shoe
            br.pts[ji] = qx + ux * reach;
            br.pts[ji + 1] = qy + uy * reach;
        } else {
            // the branch pipe starts at the main's wall, inside the tee
            float sin = (float) Math.max(0.2, Math.sin(Math.toRadians(ang)));
            float wall = m.w / 2 / sin;
            if (bl > wall * 1.5f) {
                br.pts[ji] = qx + ux * wall;
                br.pts[ji + 1] = qy + uy * wall;
            } else {
                br.pts[ji] = qx;
                br.pts[ji + 1] = qy;
            }
        }
        marks.add(pageIndex, f);
    }

    /**
     * Puts reducers where this pipe / duct joins another straight on with a different size
     * (and takes away ones no longer needed). sizeChanged: its size was just edited, so a
     * duct's drawn width follows the new size compared with its neighbour.
     */
    void updateReducers(Marks.Run r, boolean sizeChanged) {
        if (items == null || r.points() < 2 || r.flex) return;
        boolean any = false;
        for (int e = 0; e < 2; e++) {
            boolean last = e == 1;
            int ri = last ? r.n - 2 : 0, rp = last ? r.n - 4 : 2;
            float tol = Math.max(r.w * 0.3f, Ui.dp(getContext(), 2) / scale);
            // 1. an existing reducer on this end: undo its trimming and remove it
            for (int k = items.size() - 1; k >= 0; k--) {
                Marks.Item it = items.get(k);
                if (!(it instanceof Marks.Fit) || ((Marks.Fit) it).type != Marks.Fit.REDUCER) continue;
                Marks.Fit f = (Marks.Fit) it;
                if (f.kind != r.kind || f.sys != r.sys) continue;
                double a = Math.toRadians(f.a1);
                float dx = (float) Math.cos(a) * f.r / 2, dy = (float) Math.sin(a) * f.r / 2;
                float[][] ends = {{f.cx - dx, f.cy - dy}, {f.cx + dx, f.cy + dy}};
                int mine = -1;
                for (int q = 0; q < 2; q++) {
                    if (Math.hypot(r.pts[ri] - ends[q][0], r.pts[ri + 1] - ends[q][1]) < tol) mine = q;
                }
                if (mine < 0) continue;
                float[] other = ends[1 - mine];
                for (Marks.Item ot : items) {
                    if (!(ot instanceof Marks.Run) || ot == r) continue;
                    Marks.Run o = (Marks.Run) ot;
                    if (o.points() < 2) continue;
                    for (int oe = 0; oe < 2; oe++) {
                        int oi = oe == 0 ? 0 : o.n - 2;
                        if (Math.hypot(o.pts[oi] - other[0], o.pts[oi + 1] - other[1]) < tol) {
                            o.pts[oi] = f.cx;
                            o.pts[oi + 1] = f.cy;
                        }
                    }
                }
                r.pts[ri] = f.cx;
                r.pts[ri + 1] = f.cy;
                marks.remove(pageIndex, f);
                any = true;
                break;
            }
            // 2. what this end joins now
            float jx = r.pts[ri], jy = r.pts[ri + 1];
            Marks.Run o = null;
            int oi = 0, op = 0;
            for (Marks.Item ot : items) {
                if (!(ot instanceof Marks.Run) || ot == r) continue;
                Marks.Run c = (Marks.Run) ot;
                if (c.kind != r.kind || c.sys != r.sys || c.points() < 2) continue;
                for (int oe = 0; oe < 2; oe++) {
                    int ci = oe == 0 ? 0 : c.n - 2;
                    if (Math.hypot(c.pts[ci] - jx, c.pts[ci + 1] - jy) < tol) {
                        o = c;
                        oi = ci;
                        op = oe == 0 ? 2 : c.n - 4;
                    }
                }
                if (o != null) break;
            }
            if (o == null) continue;
            float l1 = (float) Math.hypot(jx - r.pts[rp], jy - r.pts[rp + 1]);
            float l2 = (float) Math.hypot(o.pts[op] - jx, o.pts[op + 1] - jy);
            if (l1 <= 0 || l2 <= 0) continue;
            // straight on? (a turn gets an elbow instead)
            float ux = (jx - r.pts[rp]) / l1, uy = (jy - r.pts[rp + 1]) / l1;
            float vx = (o.pts[op] - jx) / l2, vy = (o.pts[op + 1] - jy) / l2;
            if (ux * vx + uy * vy < 0.998f) continue;
            String rs = r.size.trim(), os = o.size.trim();
            if (rs.isEmpty() || os.isEmpty() || rs.equalsIgnoreCase(os)) continue;
            float rm = Mep.sizeMm(rs), om = Mep.sizeMm(os);
            if (sizeChanged && rm > 0 && om > 0) r.w = widthForSize(r.kind, rs, o, r.w);
            boolean rBig = rm > 0 && om > 0 ? rm > om : r.w > o.w;
            Marks.Run big = rBig ? r : o, small = rBig ? o : r;
            Marks.Fit f = new Marks.Fit();
            f.type = Marks.Fit.REDUCER;
            f.kind = r.kind;
            f.sys = big.sys;
            f.size = big.size.trim() + "\u00D7" + small.size.trim();
            f.th = Math.max(r.th, o.th);
            boolean duct = r.kind == Marks.Run.DUCT;
            f.w = duct ? big.w : Math.max(big.w, small.w) * 2.8f;
            f.mw = duct ? Math.min(small.w, big.w * 0.98f) : Math.max(big.w, small.w) * 1.7f;
            f.r = duct ? Math.max(big.w * 0.6f, (big.w - f.mw) * 1.5f) : f.w * 1.6f;
            if (l1 < f.r * 0.8f || l2 < f.r * 0.8f) continue; // too short for it
            // pointing from the big end to the small end
            float dx = big == r ? vx : -vx, dy = big == r ? vy : -vy;
            f.a1 = (float) Math.toDegrees(Math.atan2(dy, dx));
            f.cx = jx;
            f.cy = jy;
            // each pipe now stops at its end of the reducer
            r.pts[ri] = jx - ux * f.r / 2;
            r.pts[ri + 1] = jy - uy * f.r / 2;
            o.pts[oi] = jx + vx * f.r / 2;
            o.pts[oi + 1] = jy + vy * f.r / 2;
            marks.add(pageIndex, f);
            any = true;
        }
        if (any) {
            invalidate();
            if (host != null) host.onMarksChanged();
        }
    }

    /** How far a new dimension of a pipe sits off it. */
    private float dimShift(Marks.Run r) {
        return (r != null ? r.w / 2 : 0) + Ui.dp(getContext(), 22) / scale;
    }

    /** Adds a dimension along a pipe (its longest straight part), shifted off to one side. */
    /** Ortho: pipes, ducts and dimensions only horizontal or vertical. */
    boolean ortho;
    /** With ortho: 45-degree steps too (0, 45, 90 ...), not just across / up-down. */
    boolean ortho45;

    /** Is this a width dimension across some pipe / duct? */
    private boolean isWidthDim(Marks.Dim d) {
        if (d.lead != 0) return true;
        if (items == null) return false;
        for (Marks.Item it : items) {
            if (it instanceof Marks.Run && widthDimsOf((Marks.Run) it).contains(d)) return true;
        }
        return false;
    }

    /** Dimension tool: measure a pipe / duct's width (across it) instead of a length. */
    boolean dimWidth;
    private Marks.Run widthRun;

    /** Puts the width dimension across widthRun at the point nearest the finger. */
    private void widthPlace(float x, float y) {
        Marks.Run r = widthRun;
        float px = (x - offX) / scale, py = (y - offY) / scale;
        float best = Float.MAX_VALUE;
        for (int i = 2; i + 1 < r.n; i += 2) {
            float ax = r.pts[i - 2], ay = r.pts[i - 1], dx = r.pts[i] - ax, dy = r.pts[i + 1] - ay;
            float l2 = dx * dx + dy * dy;
            if (l2 == 0) continue;
            float t = Math.max(0.02f, Math.min(0.98f, ((px - ax) * dx + (py - ay) * dy) / l2));
            float qx = ax + t * dx, qy = ay + t * dy, d = (float) Math.hypot(px - qx, py - qy);
            if (d < best) {
                best = d;
                float l = (float) Math.sqrt(l2), nx = -dy / l, ny = dx / l, h = r.w / 2;
                lsx = qx - nx * h;
                lsy = qy - ny * h;
                lex = qx + nx * h;
                ley = qy + ny * h;
                // pulled out past a wall: the line carries on out there, with the text at its end
                float side = (px - qx) * nx + (py - qy) * ny;
                float edge = h + Ui.dp(getContext(), 6) / scale;
                widthLead = side > edge ? side - h : side < -edge ? side + h : 0;
            }
        }
    }

    private float widthLead;

    /** Ortho from (lx, ly) towards (px, py): across / up-down, or with ortho45 the nearest 45 degrees. */
    private float[] orthoPt(float lx, float ly, float px, float py) {
        if (ortho45) {
            float dx = px - lx, dy = py - ly, len = (float) Math.hypot(dx, dy);
            if (len == 0) return new float[]{px, py};
            double a = Math.atan2(dy, dx), sa = Math.round(a / (Math.PI / 4)) * (Math.PI / 4);
            return new float[]{lx + (float) (Math.cos(sa) * len), ly + (float) (Math.sin(sa) * len)};
        }
        if (Math.abs(px - lx) >= Math.abs(py - ly)) return new float[]{px, ly};
        return new float[]{lx, py};
    }

    /** Draw a dimension with every new pipe/duct (switch in the pipe bar). */
    boolean autoDim;

    Marks.Dim addDimFor(Marks.Run r) {
        return addDimFor(r, true);
    }

    Marks.Dim addDimFor(Marks.Run r, boolean select) {
        if (r == null || r.points() < 2) return null;
        int best = 1;
        float bestL = -1;
        for (int i = 1; i < r.points(); i++) {
            float l = (float) Math.hypot(r.pts[2 * i] - r.pts[2 * i - 2], r.pts[2 * i + 1] - r.pts[2 * i - 1]);
            if (l > bestL) {
                bestL = l;
                best = i;
            }
        }
        Marks.Dim d = new Marks.Dim();
        d.x1 = r.pts[2 * best - 2];
        d.y1 = r.pts[2 * best - 1];
        d.x2 = r.pts[2 * best];
        d.y2 = r.pts[2 * best + 1];
        d.th = Ui.dp(getContext(), 11) / scale;
        d.head = dimHead;
        d.color = dimColor;
        // The pipe's own label sits on its "upper" side, so the dimension goes the other way.
        d.off = -dimShift(r) * labelSide(d);
        marks.add(pageIndex, d);
        if (select) {
            selected = null;
            selRun = null;
            selDim = d;
            if (host != null) host.onMarksChanged();
        }
        invalidate();
        return d;
    }

    /** +1 if a dimension's +off side is where a pipe label would sit (above the line), else -1. */
    private static float labelSide(Marks.Dim d) {
        float ang = (float) Math.atan2(d.y2 - d.y1, d.x2 - d.x1);
        if (ang > Math.PI / 2 + 0.01) ang -= (float) Math.PI;
        else if (ang < -Math.PI / 2 - 0.01) ang += (float) Math.PI;
        float lx = (float) Math.sin(ang), ly = (float) -Math.cos(ang);
        float[] n = d.normal();
        return n[0] * lx + n[1] * ly >= 0 ? 1 : -1;
    }

    /** A pipe that has both of these points as corners/ends, or null. */
    private Marks.Run runWithPoints(float ax, float ay, float bx, float by) {
        if (items == null) return null;
        float eps = 0.01f;
        for (Marks.Item it : items) {
            if (!(it instanceof Marks.Run)) continue;
            Marks.Run r = (Marks.Run) it;
            boolean fa = false, fb = false;
            for (int i = 0; i + 1 < r.n; i += 2) {
                if (Math.abs(r.pts[i] - ax) < eps && Math.abs(r.pts[i + 1] - ay) < eps) fa = true;
                if (Math.abs(r.pts[i] - bx) < eps && Math.abs(r.pts[i + 1] - by) < eps) fb = true;
            }
            if (fa && fb) return r;
        }
        return null;
    }

    private Marks.Fit fitAt(float x, float y) {
        if (items == null) return null;
        float px = (x - offX) / scale, py = (y - offY) / scale;
        float tol = Ui.dp(getContext(), 16) / scale;
        for (int i = items.size() - 1; i >= 0; i--) {
            Marks.Item it = items.get(i);
            if (it instanceof Marks.Fit && ((Marks.Fit) it).near(px, py, tol)) return (Marks.Fit) it;
        }
        return null;
    }

    /** A dimension right under the touch (its line or its text), tighter than dimAt. */
    private Marks.Dim dimOnLine(float x, float y) {
        if (items == null) return null;
        float px = (x - offX) / scale, py = (y - offY) / scale;
        float tol = Ui.dp(getContext(), 10) / scale;
        for (int i = items.size() - 1; i >= 0; i--) {
            Marks.Item it = items.get(i);
            if (it instanceof Marks.Dim && ((Marks.Dim) it).near(px, py, tol)) return (Marks.Dim) it;
        }
        return null;
    }

    private Marks.Dim dimAt(float x, float y) {
        if (items == null) return null;
        float px = (x - offX) / scale, py = (y - offY) / scale;
        float tol = Ui.dp(getContext(), 16) / scale;
        for (int i = items.size() - 1; i >= 0; i--) {
            Marks.Item it = items.get(i);
            if (it instanceof Marks.Dim && ((Marks.Dim) it).near(px, py, tol)) return (Marks.Dim) it;
        }
        return null;
    }

    private float[] rotHandle(Marks.Stamp s) {
        RectF f = handleFrame(s);
        return stampPt(s, f.centerX(), f.top - Ui.dp(getContext(), 30) / scale);
    }

    /**
     * The selected item's frame for its handles (page units, unturned): its own box, but never
     * smaller on screen than a good finger target, so tiny fixtures keep their delete / resize
     * handles well clear of the item and of each other.
     */
    private RectF handleFrame(Marks.Stamp s) {
        float min = hitR * 3.4f / scale;
        RectF f = new RectF(s.rect);
        if (f.width() < min) f.inset(-(min - f.width()) / 2, 0);
        if (f.height() < min) f.inset(0, -(min - f.height()) / 2);
        return f;
    }

    private RectF screenRect(Marks.Stamp s) {
        tmpR.set(offX + s.rect.left * scale, offY + s.rect.top * scale,
                offX + s.rect.right * scale, offY + s.rect.bottom * scale);
        return tmpR;
    }

    private Marks.Stamp stampAt(float x, float y) {
        if (items == null) return null;
        float px = (x - offX) / scale, py = (y - offY) / scale;
        float slack = Ui.dp(getContext(), 6) / scale;
        Marks.Stamp room = null;
        for (int i = items.size() - 1; i >= 0; i--) {
            Marks.Item it = items.get(i);
            if (it instanceof Marks.Stamp && ((Marks.Stamp) it).kind == Marks.Stamp.ROOM) {
                Marks.Stamp st = (Marks.Stamp) it;
                if (room == null && Design.grab(st, px, py, Ui.dp(getContext(), 12) / scale, false)) room = st;
                continue;
            }
            if (it instanceof Marks.Stamp) {
                Marks.Stamp st = (Marks.Stamp) it;
                RectF r = st.rect;
                float qx = px, qy = py;
                if (st.rot != 0) {
                    float[] l = toLocal(st, x, y);
                    qx = l[0];
                    qy = l[1];
                }
                // tiny items still get a finger-sized target
                float minHalf = Ui.dp(getContext(), 22) / scale;
                float sx = Math.max(slack, minHalf - r.width() / 2), sy = Math.max(slack, minHalf - r.height() / 2);
                if (qx >= r.left - sx && qx <= r.right + sx
                        && qy >= r.top - sy && qy <= r.bottom + sy) {
                    return st;
                }
            }
        }
        return room;
    }

    private Marks.Run runAt(float x, float y) {
        if (items == null) return null;
        float px = (x - offX) / scale, py = (y - offY) / scale;
        float tol = Ui.dp(getContext(), 18) / scale;
        for (int i = items.size() - 1; i >= 0; i--) {
            Marks.Item it = items.get(i);
            if (it instanceof Marks.Run && ((Marks.Run) it).near(px, py, tol)) return (Marks.Run) it;
        }
        return null;
    }

    /** The current zoom: screen pixels per page unit. */
    float viewScale() {
        return scale;
    }

    // ---- drawing a pipe or duct route, point by point ----

    /** Size given to every new pipe/duct (chosen once in the bar), e.g. "\u00D850". */
    private String runSize = "";

    void setRunSize(String s) {
        runSize = s == null ? "" : s;
        if (draft != null) {
            draft.size = runSize;
            invalidate();
        }
    }

    private Marks.Run newDraft(int kind, int sys) {
        Marks.Run d = new Marks.Run();
        d.kind = kind;
        d.sys = sys;
        d.size = runSize;
        d.lk = routeLk;
        d.load = routeLoad;
        d.flex = runFlex && kind == Marks.Run.DUCT;
        // the thickness last chosen for this kind (page units), else a normal look at this zoom
        d.w = widthForSize(kind, d.size, null, newRunW(kind));
        d.th = Ui.dp(getContext(), 11) / scale;
        return d;
    }

    /** The thickness last set from a menu, per kind (pipe / duct), page units; 0 = none yet. */
    private final float[] lastW = new float[2];

    /** The thickness a new pipe / duct of this kind gets. */
    float newRunW(int kind) {
        int k = kind == Marks.Run.DUCT ? 1 : 0;
        // the first one fixes it, so every later pipe / duct is as thick, whatever the zoom
        if (lastW[k] <= 0) lastW[k] = normalW(kind);
        return lastW[k];
    }

    /** A normal-looking thickness at the current zoom. */
    float normalW(int kind) {
        // same mm-to-drawing as ducts: a 400 mm duct is 16 dp, so a Ø50 pipe is 2 dp
        return Ui.dp(getContext(), kind == Marks.Run.DUCT ? 16 : 2f) / scale;
    }

    /**
     * Changes pipe / duct thicknesses: k > 0 multiplies them, k == 0 sets the normal look for
     * the current zoom. Fittings on their ends follow; new pipes of that kind use it too.
     */
    void setRunWidths(java.util.List<Marks.Run> runs, float k) {
        for (Marks.Run r : runs) {
            float old = r.w;
            float nw = k > 0 ? r.w * k : normalW(r.kind) * sizeRatio(r.kind, r.size);
            nw = Math.max(0.05f, nw);
            r.w = nw;
            lastW[r.kind == Marks.Run.DUCT ? 1 : 0] = nw / sizeRatio(r.kind, r.size);
            refitFittings(r, old);
        }
        invalidate();
        if (host != null) host.onMarksChanged();
    }

    /**
     * After a pipe / duct's width changed (from old): the fittings on it follow — elbows, tees,
     * crosses, and take-off shoes (as wide as the branch, sized to the main), with a branch
     * duct's start moved to the shoe's new end.
     */
    void refitFittings(Marks.Run r, float old) {
        if (items == null || r.points() < 2) return;
        float nw = r.w;
        float tol = Math.max(old, nw) * 0.6f + Ui.dp(getContext(), 2) / scale;
        for (Marks.Item it : items) {
            if (!(it instanceof Marks.Fit)) continue;
            Marks.Fit f = (Marks.Fit) it;
            if (f.kind != r.kind) continue;
            if (f.type == Marks.Fit.ELBOW) {
                double a1 = Math.toRadians(f.a1), a2 = Math.toRadians(f.a1 + f.sw);
                float p1x = f.cx + f.r * (float) Math.cos(a1), p1y = f.cy + f.r * (float) Math.sin(a1);
                float p2x = f.cx + f.r * (float) Math.cos(a2), p2y = f.cy + f.r * (float) Math.sin(a2);
                if (r.near(p1x, p1y, tol) || r.near(p2x, p2y, tol)) f.w = nw;
            } else if (f.type == Marks.Fit.TAKEOFF) {
                double a = Math.toRadians(f.a1);
                float bx = (float) Math.cos(a), by = (float) Math.sin(a);
                float reach0 = Mep.shoeReach(f);
                float ex = f.cx + bx * reach0, ey = f.cy + by * reach0;
                // which end of r is at the shoe's outer end (r is the branch), if any
                int bi = Math.hypot(r.pts[0] - ex, r.pts[1] - ey) < tol ? 0
                        : Math.hypot(r.pts[r.n - 2] - ex, r.pts[r.n - 1] - ey) < tol ? r.n - 2 : -1;
                Marks.Run branch = null;
                int brI = -1;
                if (bi >= 0) {
                    f.w = nw;
                    branch = r;
                    brI = bi;
                } else if (r.near(f.cx, f.cy, tol)) {
                    f.mw = nw; // r is the main
                    for (Marks.Item o : items) {
                        if (!(o instanceof Marks.Run) || o == r || ((Marks.Run) o).kind != r.kind) continue;
                        Marks.Run q = (Marks.Run) o;
                        if (q.points() < 2) continue;
                        float qt = q.w * 0.6f + Ui.dp(getContext(), 2) / scale;
                        if (Math.hypot(q.pts[0] - ex, q.pts[1] - ey) < qt) { branch = q; brI = 0; break; }
                        if (Math.hypot(q.pts[q.n - 2] - ex, q.pts[q.n - 1] - ey) < qt) { branch = q; brI = q.n - 2; break; }
                    }
                } else continue;
                // the branch now starts where the resized shoe ends
                if (branch != null) {
                    float reach1 = Mep.shoeReach(f);
                    branch.pts[brI] = f.cx + bx * reach1;
                    branch.pts[brI + 1] = f.cy + by * reach1;
                }
            } else if (r.near(f.cx, f.cy, tol + f.mw / 2)) {
                // tee / cross: the main runs through its centre, a branch starts at its wall
                boolean branch = false;
                double a = Math.toRadians(f.a1);
                float bx = (float) Math.cos(a), by = (float) Math.sin(a);
                for (int e = 0; e < 2; e++) {
                    int i = e == 0 ? 0 : r.n - 2;
                    float dx = r.pts[i] - f.cx, dy = r.pts[i + 1] - f.cy;
                    float d = (float) Math.hypot(dx, dy);
                    if (d < f.mw + tol && d > 1e-4f && Math.abs((dx * bx + dy * by) / d) > 0.7f) branch = true;
                }
                if (branch) f.w = nw;
                else f.mw = nw;
                if (f.type == Marks.Fit.TEE || f.type == Marks.Fit.CROSS) f.r = Math.max(f.w, f.mw) * 1.3f;
            }
        }
    }

    /** New ducts are flexible (set when a flexible duct is picked in the MEP panel). */
    boolean runFlex;

    /** The size was picked from the run bar while drawing: new pieces use it (a reducer goes where it changes). */
    private boolean sizePicked;

    void pickRunSize(String s) {
        setRunSize(s);
        sizePicked = true;
        if (draft != null) draft.w = widthForSize(draft.kind, runSize, null, draft.w);
    }

    /**
     * How wide a pipe / duct of this size is drawn: true size when the page has a scale (a
     * pipe's outside diameter, a duct's width); otherwise in proportion to a neighbour of
     * another size (ref), else fallback.
     */
    float widthForSize(int kind, String size, Marks.Run ref, float fallback) {
        float mm = Mep.sizeMm(size);
        if (mm <= 0) return fallback;
        float k = marks.scaleOf(pageIndex);
        if (k > 0) {
            float w = mm / k;
            // a hairline pipe would vanish: keep it visible
            return kind == Marks.Run.PIPE ? Math.max(w, Ui.dp(getContext(), 1.2f) / scale) : w;
        }
        // No scale: in proportion to its size, the standard thickness standing for a
        // 400 mm wide duct / a 50 mm pipe.
        return newRunW(kind) * sizeRatio(kind, size);
    }

    /** A size against the standard one (400 mm duct width, 50 mm pipe), kept in a sensible range; 1 if unknown. */
    static float sizeRatio(int kind, String size) {
        float mm = Mep.sizeMm(size);
        if (mm <= 0) return 1f;
        return kind == Marks.Run.DUCT ? Math.max(0.25f, Math.min(4f, mm / 400f))
                : Math.max(0.3f, Math.min(6f, mm / 50f));
    }

    /** After its size changed: draw it to that size (when there's a scale or a sized neighbour). */
    void sizeToWidth(Marks.Run r) {
        if (r.flex && r.kind != Marks.Run.DUCT) return;
        Marks.Run ref = null;
        if (items != null && r.points() >= 2) {
            for (Marks.Item it : items) {
                if (!(it instanceof Marks.Run) || it == r || ((Marks.Run) it).kind != r.kind) continue;
                Marks.Run o = (Marks.Run) it;
                if (o.points() < 2 || Mep.sizeMm(o.size) <= 0) continue;
                if (o.near(r.pts[0], r.pts[1], r.w) || o.near(r.pts[r.n - 2], r.pts[r.n - 1], r.w)) {
                    ref = o;
                    break;
                }
            }
        }
        ArrayList<Marks.Dim> wd = widthDimsOf(r);
        float oldW = r.w;
        r.w = widthForSize(r.kind, r.size, ref, r.w);
        refitFittings(r, oldW); // shoes, tees, elbows on it follow the new size
        if (r.kind == Marks.Run.PIPE && r.w != oldW) {
            for (Marks.Item it : ridersOf(r)) {
                if (!(it instanceof Marks.Stamp) || Mep.valveStyle(((Marks.Stamp) it).sym) < 0) continue;
                Marks.Stamp v = (Marks.Stamp) it;
                float[] vz = Mep.valveSize(v.sym, r.w);
                float vx = v.rect.centerX(), vy = v.rect.centerY();
                v.rect.set(vx - vz[0] / 2, vy - vz[1] / 2, vx + vz[0] / 2, vy + vz[1] / 2);
                v.size = r.size.trim(); // a valve is the size of its pipe
            }
        }
        for (Marks.Dim d : wd) {
            float mx = (d.x1 + d.x2) / 2, my = (d.y1 + d.y2) / 2;
            float dx = d.x2 - d.x1, dy = d.y2 - d.y1, l = (float) Math.hypot(dx, dy);
            if (l == 0) continue;
            d.x1 = mx - dx / l * r.w / 2;
            d.y1 = my - dy / l * r.w / 2;
            d.x2 = mx + dx / l * r.w / 2;
            d.y2 = my + dy / l * r.w / 2;
            d.text = r.size.trim();
        }
        invalidate();
    }

    void startRun(int kind, int sys) {
        sizePicked = false;
        draft = newDraft(kind, sys);
        rubber = false;
        rubAddedStart = false;
        tool = RUN;
        selected = null;
        selRun = null;
        invalidate();
    }

    boolean drawingRun() {
        return tool == RUN && draft != null;
    }

    int draftPoints() {
        return draft == null ? 0 : draft.points();
    }

    void undoDraftPoint() {
        if (draft == null) return;
        draft.removeLast();
        invalidate();
        if (host != null) host.onDraftChanged(draft.points());
    }

    /** Ends the route; returns it if it has at least two points (it is then on the page). */
    Marks.Run finishRun() {
        Marks.Run r = draft;
        draft = null;
        tool = HAND;
        if (r != null && r.points() >= 2) {
            marks.add(pageIndex, r);
            selRun = r;
            invalidate();
            if (host != null) host.onMarksChanged();
            return r;
        }
        invalidate();
        return null;
    }

    void cancelRun() {
        draft = null;
        rubber = false;
        rubAddedStart = false;
        if (tool == RUN) tool = HAND;
        invalidate();
    }

    /** Adds a tapped point, snapping to existing pipe/duct points and to straight or 45 degree lines. */
    private void addRunPoint(float x, float y) {
        if (draft == null) return;
        float[] s = snapRun(x, y);
        commitRunPoint(s[0], s[1]);
    }

    private void commitRunPoint(float px, float py) {
        if (draft == null) return;
        if (draft.points() >= 1) {
            float lx = draft.pts[draft.n - 2], ly = draft.pts[draft.n - 1];
            if (Math.hypot(px - lx, py - ly) < Ui.dp(getContext(), 4) / scale) return;
        }
        draft.add(px, py);
        invalidate();
        if (host != null) host.onDraftChanged(draft.points());
    }

    private void cancelRubber() {
        if (rubber || rubAddedStart) {
            if (rubAddedStart && draft != null) {
                draft.removeLast();
                if (host != null) host.onDraftChanged(draft.points());
            }
            rubber = false;
            rubAddedStart = false;
            invalidate();
        }
    }

    /** A screen point turned into a page point, snapped to pipe ends and to straight/45 degree lines. */
    private float[] snapRun(float x, float y) {
        float px = Math.max(0, Math.min(pageW, (x - offX) / scale));
        float py = Math.max(0, Math.min(pageH, (y - offY) / scale));
        float snapR = Ui.dp(getContext(), 18) / scale;
        boolean snapped = false, endSnap = false;
        float best = snapR;
        if (items != null) {
            for (Marks.Item it : items) {
                if (!(it instanceof Marks.Run)) continue;
                Marks.Run r = (Marks.Run) it;
                for (int i = 0; i + 1 < r.n; i += 2) {
                    float d = (float) Math.hypot(r.pts[i] - px, r.pts[i + 1] - py);
                    if (d < best) {
                        best = d;
                        px = r.pts[i];
                        py = r.pts[i + 1];
                        snapped = true;
                        endSnap = true;
                    }
                }
            }
        }
        if (!snapped && items != null && draft != null && draft.flex && draft.points() >= 1) {
            for (Marks.Item it : items) {
                if (!(it instanceof Marks.Stamp) || ((Marks.Stamp) it).kind != Marks.Stamp.SYM) continue;
                Marks.Stamp st = (Marks.Stamp) it;
                if (Mep.flowOf(st.sym) == 0) continue;
                float sx = st.rect.centerX(), sy = st.rect.centerY();
                float rr = Math.max(snapR, Math.min(st.rect.width(), st.rect.height()) / 2);
                if (Math.hypot(sx - px, sy - py) < rr) {
                    px = sx;
                    py = sy;
                    snapped = true;
                    endSnap = true;
                    break;
                }
            }
        }
        if (!snapped && items != null) {
            float bestS = snapR * 0.8f;
            for (Marks.Item it : items) {
                if (!(it instanceof Marks.Run)) continue;
                Marks.Run r = (Marks.Run) it;
                for (int i = 2; i + 1 < r.n; i += 2) {
                    float ax = r.pts[i - 2], ay = r.pts[i - 1], bx = r.pts[i], by = r.pts[i + 1];
                    float dx = bx - ax, dy = by - ay, len2 = dx * dx + dy * dy;
                    if (len2 == 0) continue;
                    float t = Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy) / len2));
                    float qx = ax + t * dx, qy = ay + t * dy;
                    float d = (float) Math.hypot(qx - px, qy - py);
                    if (d < bestS) {
                        bestS = d;
                        px = qx;
                        py = qy;
                        snapped = true;
                    }
                }
            }
        }
        if (!snapped && draft.points() >= 1) {
            float lx = draft.pts[draft.n - 2], ly = draft.pts[draft.n - 1];
            float dx = px - lx, dy = py - ly, len = (float) Math.hypot(dx, dy);
            if (len > 0) {
                double a = Math.atan2(dy, dx), step = Math.PI / 4;
                double sa = Math.round(a / step) * step;
                if (Math.abs(a - sa) < Math.toRadians(8)) {
                    px = lx + (float) (Math.cos(sa) * len);
                    py = ly + (float) (Math.sin(sa) * len);
                }
            }
        }
        if (ortho && !endSnap && draft != null && draft.points() >= 1) {
            // Ortho: only straight across or straight up/down from the start
            // (but landing on another pipe's end always wins; the start lines up on lift).
            float lx = draft.pts[draft.n - 2], ly = draft.pts[draft.n - 1];
            float[] o = orthoPt(lx, ly, px, py);
            px = o[0];
            py = o[1];
        }
        return new float[]{px, py};
    }

    // ---- placing fixtures/equipment like a stamp: every tap puts one down ----

    void symbolMode() {
        placing = null;
        draft = null;
        rubber = false;
        tool = SYMBOL;
        selRun = null;
        invalidate();
    }

    private void symbolTap(float x, float y) {
        if (placing != null) {
            placeAt(x, y);
            return;
        }
        Marks.Stamp hit = stampAt(x, y);
        if (hit != null) {
            selected = hit;
            selRun = null;
            invalidate();
            if (host != null) host.onTapItem(hit);
            return;
        }
        // On a pipe or duct the item is put there (and snaps onto it), not the pipe opened.
        selRun = null;
        Marks.Stamp st = host != null ? host.makeSymbol() : null;
        if (st == null) return;
        float aspect = Mep.SYM_ASPECT[Math.max(0, Math.min(Mep.SYM_ASPECT.length - 1, st.sym))];
        float[] sz = symSizes.get(st.sym);
        float w, h;
        if (sz != null) {
            w = sz[0];
            h = sz[1];
        } else {
            float visW = Math.min(getWidth(), pageW * scale) / scale;
            w = visW * 0.12f * Math.max(1f, aspect * 0.65f);
            h = w / aspect;
        }
        float cx = (x - offX) / scale, cy = (y - offY) / scale;
        if (w < pageW) cx = Math.max(w / 2f, Math.min(pageW - w / 2f, cx));
        if (h < pageH) cy = Math.max(h / 2f, Math.min(pageH - h / 2f, cy));
        st.rect.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f);
        Float rot = symRots.get(st.sym);
        if (rot != null) st.rot = rot;
        attachSym(st);
        marks.add(pageIndex, st);
        selected = st; // ready to resize straight away
        selRun = null;
        invalidate();
        if (host != null) host.onMarksChanged();
    }

    /** A screen point measured from the resize anchor along the item's turned edges. */
    private float[] cornerLocal(float x, float y, float rotDeg) {
        float fx = (x - offX) / scale - anchorX, fy = (y - offY) / scale - anchorY;
        double a = Math.toRadians(rotDeg);
        float c = (float) Math.cos(a), n = (float) Math.sin(a);
        return new float[]{fx * c + fy * n, -fx * n + fy * c};
    }

    /** The page's shorter side, in page units (used to size shape lines). */
    float pageMin() {
        return Math.min(pageW, pageH);
    }

    // ---- stamps ----

    /**
     * Puts a stamp in the middle of what is on screen, selected and ready to drag.
     * aspect is width / height; the fractions are of the visible part of the page.
     */
    // ---- something picked from a menu (tick, signature, date, text, stamp) waits for a tap ----
    private final Marks.Stamp notePreview = new Marks.Stamp();
    private Marks.Fit flipTarget;
    private java.util.function.Supplier<Marks.Stamp> placing;
    private float placeAspect, placeFracW, placeMaxH;
    private boolean placeRepeat;

    /** Arm it: the next tap (pen or finger) puts it there. */
    void place(Marks.Stamp st, float aspect, float fracW, float maxFracH) {
        final Marks.Stamp one = st;
        place(() -> one, aspect, fracW, maxFracH, false);
    }

    /** Arm it; with repeat every tap puts another down until another tool is chosen. */
    void place(java.util.function.Supplier<Marks.Stamp> make, float aspect, float fracW, float maxFracH, boolean repeat) {
        if (!hasPage) return;
        placing = make;
        placeAspect = aspect;
        placeFracW = fracW;
        placeMaxH = maxFracH;
        placeRepeat = repeat;
        selected = null;
        selRun = null;
        selDim = null;
        tool = SYMBOL;
        invalidate();
        Ui.toast(getContext(), repeat ? "Tap where to put each one" : "Tap where to put it");
    }

    private Marks.Stamp lastPlaced;

    /** Select again what was just put down (after the tool bar was reset). */
    void reselect() {
        if (lastPlaced != null) selected = lastPlaced;
        invalidate();
    }

    boolean placing() {
        return placing != null;
    }

    void cancelPlace() {
        placing = null;
    }

    private void placeAt(float x, float y) {
        Marks.Stamp st = placing.get();
        if (!placeRepeat) placing = null;
        float aspect = placeAspect, fracW = placeFracW, maxFracH = placeMaxH;
        float visW = Math.min(getWidth(), pageW * scale) / scale;
        float visH = Math.min(getHeight(), pageH * scale) / scale;
        float w = visW * fracW, h = w / aspect;
        if (h > visH * maxFracH) {
            h = visH * maxFracH;
            w = h * aspect;
        }
        float cx = (x - offX) / scale, cy = (y - offY) / scale;
        if (w < pageW) cx = Math.max(w / 2f, Math.min(pageW - w / 2f, cx));
        if (h < pageH) cy = Math.max(h / 2f, Math.min(pageH - h / 2f, cy));
        st.rect.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f);
        marks.add(pageIndex, st);
        selected = st;
        lastPlaced = st;
        if (placing == null) tool = HAND;
        invalidate();
        if (host != null) {
            host.onMarksChanged();
            if (placing == null) host.onPlaced();
        }
    }

    void placeCentre(Marks.Stamp st, float aspect, float fracW, float maxFracH) {
        if (!hasPage) return;
        float visW = Math.min(getWidth(), pageW * scale) / scale;
        float visH = Math.min(getHeight(), pageH * scale) / scale;
        float w = visW * fracW, h = w / aspect;
        if (h > visH * maxFracH) {
            h = visH * maxFracH;
            w = h * aspect;
        }
        float cx = (getWidth() / 2f - offX) / scale, cy = (getHeight() / 2f - offY) / scale;
        if (w < pageW) cx = Math.max(w / 2f, Math.min(pageW - w / 2f, cx));
        if (h < pageH) cy = Math.max(h / 2f, Math.min(pageH - h / 2f, cy));
        st.rect.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f);
        marks.add(pageIndex, st);
        selected = st;
        tool = HAND;
        invalidate();
        if (host != null) host.onMarksChanged();
    }

    boolean hasSelection() {
        return selected != null || selRun != null || selDim != null;
    }

    void deselect() {
        if (selected != null || selRun != null || selDim != null) {
            selected = null;
            selRun = null;
            selDim = null;
            invalidate();
        }
    }

    /** A stamp's text or look changed: keep its height, fit its width to the new shape. */
    void stampReshaped(Marks.Stamp s) {
        float[] nat = Marks.StampArt.natural(s);
        float h = s.rect.height();
        float w = h * nat[0] / nat[1];
        s.rect.right = s.rect.left + w;
        if (s.rect.right > pageW) s.rect.offset(pageW - s.rect.right, 0);
        if (s.rect.left < 0) s.rect.offset(-s.rect.left, 0);
        invalidate();
        if (host != null) host.onMarksChanged();
    }

    /** Call after undo/redo or any change made from outside. */
    void refresh() {
        if (items == null) picked.clear();
        else picked.retainAll(items);
        if (selected != null && (items == null || !items.contains(selected))) selected = null;
        if (selRun != null && (items == null || !items.contains(selRun))) selRun = null;
        if (selDim != null && (items == null || !items.contains(selDim))) selDim = null;
        invalidate();
    }

    /** Empties the Select tool's pick. */
    void clearPicked() {
        if (picked.isEmpty()) return;
        picked.clear();
        invalidate();
        if (host != null) host.onPicked();
    }

    /** Replaces the pick with these items. */
    void setPicked(java.util.List<Marks.Item> its) {
        picked.clear();
        picked.addAll(its);
        invalidate();
        if (host != null) host.onPicked();
    }

    /** All items on this page. */
    java.util.List<Marks.Item> pageItems() {
        return items == null ? new ArrayList<Marks.Item>() : items;
    }

    /** The topmost item under a screen point, for the Select tool. */
    private Marks.Item itemAt(float x, float y) {
        if (items == null) return null;
        float px = (x - offX) / scale, py = (y - offY) / scale;
        float r = Ui.dp(getContext(), 10) / scale;
        Marks.Item room = null;
        for (int i = items.size() - 1; i >= 0; i--) {
            Marks.Item it = items.get(i);
            boolean hit;
            if (it instanceof Marks.Stamp && ((Marks.Stamp) it).kind == Marks.Stamp.ROOM) {
                if (room == null && Design.grab((Marks.Stamp) it, px, py, r, false)) room = it;
                continue;
            }
            if (it instanceof Marks.Stroke) hit = ((Marks.Stroke) it).near(px, py, r);
            else if (it instanceof Marks.Run) hit = ((Marks.Run) it).near(px, py, r);
            else if (it instanceof Marks.Fit) hit = ((Marks.Fit) it).near(px, py, r);
            else if (it instanceof Marks.Dim) hit = ((Marks.Dim) it).near(px, py, r);
            else {
                RectF b = Marks.bounds(it);
                b.inset(-r, -r);
                hit = b.contains(px, py);
            }
            if (hit) return it;
        }
        return room;
    }

    /** The topmost pen line (not marker) under a screen point. */
    private Marks.Stroke strokeAt(float x, float y) {
        if (items == null) return null;
        float px = (x - offX) / scale, py = (y - offY) / scale, r = Ui.dp(getContext(), 10) / scale;
        for (int i = items.size() - 1; i >= 0; i--) {
            Marks.Item it = items.get(i);
            if (it instanceof Marks.Stroke && !((Marks.Stroke) it).hi && ((Marks.Stroke) it).near(px, py, r)) {
                return (Marks.Stroke) it;
            }
        }
        return null;
    }

    /** Is a screen point on one of the picked items (so a drag moves them all)? */
    private boolean onPicked(float x, float y) {
        if (picked.isEmpty()) return false;
        Marks.Item it = itemAt(x, y);
        if (it != null && picked.contains(it)) return true;
        float px = (x - offX) / scale, py = (y - offY) / scale;
        float r = Ui.dp(getContext(), 6) / scale;
        for (Marks.Item p : picked) {
            if (p instanceof Marks.Stamp || p instanceof Marks.Fit) {
                RectF b = Marks.bounds(p);
                b.inset(-r, -r);
                if (b.contains(px, py)) return true;
            }
        }
        return false;
    }

    /** Move tool: the item under the finger, dragged straight away without selecting it first. */
    private Marks.Item dragItem;

    /** Flexible ducts whose end is plugged into the item being moved: that end follows it. */
    private final ArrayList<Marks.Run> flexFollow = new ArrayList<>();
    private final ArrayList<Integer> flexFollowI = new ArrayList<>();

    private void grabFlexFollowers(Marks.Stamp s) {
        flexFollow.clear();
        flexFollowI.clear();
        if (items == null || s.kind != Marks.Stamp.SYM) return;
        float cx = s.rect.centerX(), cy = s.rect.centerY();
        for (Marks.Item it : items) {
            if (!(it instanceof Marks.Run) || !((Marks.Run) it).flex) continue;
            Marks.Run r = (Marks.Run) it;
            if (r.points() < 2) continue;
            float tol = Math.max(Math.min(s.rect.width(), s.rect.height()) / 2, r.w);
            for (int e = 0; e < 2; e++) {
                int i = e == 0 ? 0 : r.n - 2;
                if (Math.hypot(r.pts[i] - cx, r.pts[i + 1] - cy) <= tol) {
                    flexFollow.add(r);
                    flexFollowI.add(i);
                }
            }
        }
    }

    private void moveFlexFollowers(float dx, float dy) {
        for (int k = 0; k < flexFollow.size(); k++) {
            Marks.Run r = flexFollow.get(k);
            int i = flexFollowI.get(k);
            r.pts[i] += dx;
            r.pts[i + 1] += dy;
        }
    }

    /** After the drop (and any snapping): the flexibles end right in the item's centre. */
    private void syncFlexFollowers(Marks.Stamp s) {
        for (int k = 0; k < flexFollow.size(); k++) {
            Marks.Run r = flexFollow.get(k);
            int i = flexFollowI.get(k);
            r.pts[i] = s.rect.centerX();
            r.pts[i + 1] = s.rect.centerY();
        }
        flexFollow.clear();
        flexFollowI.clear();
    }

    /** A dragged item was put down: snap fixtures onto pipes, one undo step for the move. */
    // ---- pipes and ducts joined to the one being moved stretch to stay joined ----

    private static final class Link {
        Marks.Run r;
        int e;              // index (x) of the end that touches the moved run
        float[] orig;       // its points before the drag
        boolean freeFar;    // its other end is joined to nothing (a single-leg run may slide whole)
        final ArrayList<Marks.Item> corner = new ArrayList<>(); // fittings at the corner next to that end
        float cx, cy;       // how far those have been moved so far
        final ArrayList<Marks.Dim> dims = new ArrayList<>(); // its length dimensions
        final ArrayList<float[]> dimsOrig = new ArrayList<>();
    }

    private final ArrayList<Link> links = new ArrayList<>();

    /** Dimensions measuring an item (both ends on it or at its edges). */
    private ArrayList<Marks.Dim> dimsOnStamp(Marks.Stamp s) {
        ArrayList<Marks.Dim> out = new ArrayList<>();
        if (items == null) return out;
        RectF b = new RectF(s.rect);
        float tol = Math.max(Ui.dp(getContext(), 6) / scale, Math.max(b.width(), b.height()) * 0.08f);
        b.inset(-tol, -tol);
        for (Marks.Item it : items) {
            if (!(it instanceof Marks.Dim)) continue;
            Marks.Dim d = (Marks.Dim) it;
            if (b.contains(d.x1, d.y1) && b.contains(d.x2, d.y2)) out.add(d);
        }
        return out;
    }

    private boolean endJoined(Marks.Run r, float px, float py, Marks.Run not1, Marks.Run not2, float tol) {
        for (Marks.Item it : items) {
            if (!(it instanceof Marks.Run) || it == r || it == not1 || it == not2) continue;
            Marks.Run o = (Marks.Run) it;
            if (o.kind == r.kind && o.sys == r.sys && o.near(px, py, tol + o.w / 2)) return true;
        }
        for (Marks.Item it : items) {
            if (it instanceof Marks.Stamp && ((Marks.Stamp) it).kind == Marks.Stamp.SYM) {
                RectF b = new RectF(((Marks.Stamp) it).rect);
                b.inset(-tol, -tol);
                if (b.contains(px, py)) return true;
            }
        }
        return false;
    }

    private void grabLinks(Marks.Run m) {
        links.clear();
        if (items == null) return;
        float tol = Math.max(m.w * 0.6f, Ui.dp(getContext(), 4) / scale);
        for (Marks.Item it : items) {
            if (!(it instanceof Marks.Run) || it == m) continue;
            Marks.Run r = (Marks.Run) it;
            if (r.kind != m.kind || r.sys != m.sys || r.points() < 2) continue;
            for (int e = 0; e < 2; e++) {
                int i = e == 0 ? 0 : r.n - 2;
                if (!m.near(r.pts[i], r.pts[i + 1], tol + m.w / 2)) continue;
                Link l = new Link();
                l.r = r;
                l.e = i;
                l.orig = java.util.Arrays.copyOf(r.pts, r.n);
                int far = i == 0 ? r.n - 2 : 0;
                l.freeFar = r.points() == 2 && !endJoined(r, r.pts[far], r.pts[far + 1], m, null, tol);
                if (r.points() >= 3) {
                    int j = i == 0 ? 2 : i - 2;
                    float jx = r.pts[j], jy = r.pts[j + 1];
                    for (Marks.Item f : fitsOf(r)) {
                        if (f instanceof Marks.Fit && Math.hypot(((Marks.Fit) f).cx - jx, ((Marks.Fit) f).cy - jy) < r.w * 3 + tol) l.corner.add(f);
                    }
                }
                for (Marks.Dim d : dimsOf(r)) {
                    l.dims.add(d);
                    l.dimsOrig.add(new float[]{d.x1, d.y1, d.x2, d.y2});
                }
                links.add(l);
                break;
            }
        }
    }

    private void stretchLinks(float dx, float dy) {
        float eps = 1e-3f;
        for (Link l : links) {
            Marks.Run r = l.r;
            System.arraycopy(l.orig, 0, r.pts, 0, l.orig.length);
            int e = l.e;
            r.pts[e] += dx;
            r.pts[e + 1] += dy;
            int j = r.points() >= 3 ? (e == 0 ? 2 : e - 2) : (e == 0 ? r.n - 2 : 0);
            boolean vert = Math.abs(l.orig[e] - l.orig[j]) < eps, horiz = Math.abs(l.orig[e + 1] - l.orig[j + 1]) < eps;
            // its dimensions: the end that moved takes the dimension's nearer end along
            for (int q = 0; q < l.dims.size(); q++) {
                Marks.Dim d = l.dims.get(q);
                float[] o = l.dimsOrig.get(q);
                d.x1 = o[0];
                d.y1 = o[1];
                d.x2 = o[2];
                d.y2 = o[3];
                boolean first = Math.hypot(o[0] - l.orig[e], o[1] - l.orig[e + 1]) <= Math.hypot(o[2] - l.orig[e], o[3] - l.orig[e + 1]);
                if (first) {
                    d.x1 += dx;
                    d.y1 += dy;
                } else {
                    d.x2 += dx;
                    d.y2 += dy;
                }
            }
            if (r.points() >= 3 || l.freeFar) {
                // keep that leg square: the corner next to it slides the same way across
                float mx = vert ? dx : 0, my = horiz ? dy : 0;
                r.pts[j] += mx;
                r.pts[j + 1] += my;
                if (r.points() >= 3) {
                    for (Marks.Item f : l.corner) Marks.offset(f, mx - l.cx, my - l.cy);
                    l.cx = mx;
                    l.cy = my;
                }
            }
        }
    }

    private void finishLinks() {
        for (Link l : links) {
            marks.reshaped(pageIndex, l.r, l.orig);
            for (int q = 0; q < l.dims.size(); q++) marks.dimChanged(pageIndex, l.dims.get(q), l.dimsOrig.get(q));
            if (!l.corner.isEmpty() && (l.cx != 0 || l.cy != 0)) marks.moved(pageIndex, l.corner, l.cx, l.cy);
        }
        links.clear();
    }

    private void finishItemDrag() {
        if (dragItem == null) return;
        ArrayList<Marks.Item> all = new ArrayList<>();
        all.add(dragItem);
        all.addAll(riders);
        int mark = marks.undoMark();
        marks.moved(pageIndex, all, groupDx, groupDy);
        finishLinks();
        marks.squash(mark);
        if (dragItem instanceof Marks.Stamp) {
            attachSym((Marks.Stamp) dragItem);
            syncFlexFollowers((Marks.Stamp) dragItem);
        }
        dragItem = null;
        riders.clear();
        moved = false;
        invalidate();
        if (host != null) host.onMarksChanged();
    }

    /**
     * Runs a flexible duct from the nearest duct (same system if there is one) to this air
     * terminal's neck. It leaves the duct's side with a take-off, or carries on from its end.
     */
    boolean connectFlex(Marks.Stamp s) {
        if (items == null) return false;
        int want = Mep.connectOf(s.sym) - 100;
        float cx = s.rect.centerX(), cy = s.rect.centerY();
        Marks.Run best = null;
        float bestD = Float.MAX_VALUE, fx = 0, fy = 0;
        for (int pass = 0; pass < 2 && best == null; pass++) {
            for (Marks.Item it : items) {
                if (!(it instanceof Marks.Run)) continue;
                Marks.Run r = (Marks.Run) it;
                if (r.kind != Marks.Run.DUCT || r.points() < 2 || r.flex) continue;
                if (pass == 0 && r.clampSys() != want) continue; // first try its own system
                for (int i = 2; i + 1 < r.n; i += 2) {
                    float ax = r.pts[i - 2], ay = r.pts[i - 1], dx = r.pts[i] - ax, dy = r.pts[i + 1] - ay;
                    float l2 = dx * dx + dy * dy;
                    if (l2 == 0) continue;
                    float t = Math.max(0, Math.min(1, ((cx - ax) * dx + (cy - ay) * dy) / l2));
                    float qx = ax + t * dx, qy = ay + t * dy;
                    float d = (float) Math.hypot(cx - qx, cy - qy);
                    if (d < bestD) {
                        bestD = d;
                        best = r;
                        fx = qx;
                        fy = qy;
                    }
                }
            }
        }
        if (best == null || bestD < Math.max(s.rect.width(), s.rect.height()) * 0.5f) return false;
        boolean keep = runFlex;
        runFlex = true;
        Marks.Run f = newDraft(Marks.Run.DUCT, best.sys);
        runFlex = keep;
        f.size = "";
        f.w = Math.max(best.w * 0.55f, Math.min(s.rect.width(), s.rect.height()) * 0.45f);
        f.th = best.th;
        f.add(fx, fy);
        f.add(cx, cy);
        commitRun(f, false);
        return true;
    }

    /** The connection picked on an item's + (code, see Mep.connectionsOf), and which item; -1 = its first. */
    int plusCode = -1;
    Marks.Stamp plusFor;

    /** The + at each end of the selected pipe / duct: a little way out from its end. */
    private float[] runPlus(Marks.Run r, int end) {
        if (r.points() < 2) return null;
        int i = end == 0 ? 0 : r.n - 2, j = end == 0 ? 2 : r.n - 4;
        float dx = r.pts[i] - r.pts[j], dy = r.pts[i + 1] - r.pts[j + 1], l = (float) Math.hypot(dx, dy);
        if (l == 0) return null;
        float out = r.w / 2 * scale + Ui.dp(getContext(), 26);
        return new float[]{offX + r.pts[i] * scale + dx / l * out, offY + r.pts[i + 1] * scale + dy / l * out};
    }

    /** A branch being dragged out of a joint: where it starts and what it is like. */
    private Marks.Fit branchFit;
    private float branchX, branchY;

    /**
     * An elbow or tee under a screen point (its bend, corner, centre, or a pipe end that meets
     * it): sets branchFit / branchX, branchY to where a branch would start; null if none.
     */
    private float[] jointAt(float x, float y) {
        if (items == null) return null;
        float px = (x - offX) / scale, py = (y - offY) / scale;
        float grab = Ui.dp(getContext(), 18) / scale;
        for (int k = items.size() - 1; k >= 0; k--) {
            Marks.Item it = items.get(k);
            if (!(it instanceof Marks.Fit)) continue;
            Marks.Fit f = (Marks.Fit) it;
            if (f.type == Marks.Fit.ELBOW) {
                double a1 = Math.toRadians(f.a1), sw = Math.toRadians(f.sw), mid = a1 + sw / 2;
                float ch = (float) Math.cos(sw / 2);
                if (Math.abs(ch) < 0.05f) continue;
                float d = f.r / ch;
                float kx = f.cx + d * (float) Math.cos(mid), ky = f.cy + d * (float) Math.sin(mid);
                float tol = Math.max(f.w * 0.6f, grab);
                boolean hit = Math.hypot(px - kx, py - ky) <= tol || f.near(px, py, grab);
                for (int e = 0; e < 2 && !hit; e++) {
                    double an = e == 0 ? a1 : a1 + sw;
                    float ex = f.cx + f.r * (float) Math.cos(an), ey = f.cy + f.r * (float) Math.sin(an);
                    hit = Math.hypot(px - ex, py - ey) <= Math.max(f.w * 0.5f, grab * 0.8f);
                }
                if (hit) {
                    branchFit = f;
                    branchX = kx;
                    branchY = ky;
                    return new float[]{kx, ky};
                }
            } else if (f.type == Marks.Fit.TEE) {
                float tol = Math.max(f.mw, f.w) * 0.7f + grab * 0.5f;
                if (Math.hypot(px - f.cx, py - f.cy) <= tol) {
                    branchFit = f;
                    branchX = f.cx;
                    branchY = f.cy;
                    return new float[]{f.cx, f.cy};
                }
            }
        }
        return null;
    }

    /** Which end's + the current drag started from. */
    private int runPlusEnd;

    /**
     * A pipe / duct of this kind already joined to the item (its edge or through it), best one of
     * the same system: a new one drawn from the item matches it.
     */
    Marks.Run runTouching(Marks.Stamp s, int kind, int sys) {
        if (items == null) return null;
        RectF b = Marks.bounds(s);
        float tol = Ui.dp(getContext(), 4) / scale;
        b.inset(-tol, -tol);
        Marks.Run any = null;
        for (Marks.Item it : items) {
            if (!(it instanceof Marks.Run) || ((Marks.Run) it).kind != kind) continue;
            Marks.Run r = (Marks.Run) it;
            if (r.points() < 2) continue;
            RectF rb = new RectF(b);
            rb.inset(-r.w / 2, -r.w / 2);
            if (!touches(r, rb)) continue;
            if (r.clampSys() == sys) return r;
            if (any == null) any = r;
        }
        return any;
    }

    /** Fixtures / equipment riding on a pipe or duct (they move with it). */
    private final ArrayList<Marks.Item> riders = new ArrayList<>();

    /** Fittings and equipment that sit on, or touch the end of, this pipe / duct. */
    private ArrayList<Marks.Stamp> ridersOf(Marks.Run run) {
        ArrayList<Marks.Stamp> out = new ArrayList<>();
        if (items == null || run.points() < 2) return out;
        float tol = Ui.dp(getContext(), 3) / scale + run.w / 2;
        for (Marks.Item it : items) {
            if (!(it instanceof Marks.Stamp) || ((Marks.Stamp) it).kind != Marks.Stamp.SYM) continue;
            Marks.Stamp s = (Marks.Stamp) it;
            int c = Mep.connectOf(s.sym);
            if (c < 0 || (c >= 100) != (run.kind == Marks.Run.DUCT)) continue;
            RectF b = Marks.bounds(s);
            b.inset(-tol, -tol);
            if (touches(run, b)) out.add(s);
        }
        return out;
    }

    /** Items that go on the end of a duct, pointing out of it (fresh air outlet). */
    static boolean endSym(int s) {
        return s == 58;
    }

    /** Fittings that sit in the line of a pipe / duct, turned along it (valves, dampers, diffusers...). */
    static boolean inlineSym(int s) {
        switch (s) {
            case 8: case 9: case 12: case 13: case 24: case 31: case 32: case 33: case 34: case 35:
            case 36: case 37: case 38: case 39: case 40: case 47: case 56: case 57:
            case 59: case 60: case 61: case 62: case 63: case 64: case 65: case 66: case 67:
            case 68: case 69: case 70: case 71:
            case 72: case 73: case 74: case 75: case 76: case 77: case 78: case 79: case 81: case 82:
            case 83: case 84: case 85: case 87: case 88: case 89: case 90: case 91: case 92:
            case 94: case 95: case 97: case 98: case 99: case 100:
                return true;
            default:
                return false;
        }
    }

    /**
     * Snaps a just-placed or just-moved fixture / piece of equipment onto a nearby pipe or duct
     * of the kind it connects to: in-line fittings sit on the line, turned along it; equipment
     * moves so its edge touches the pipe's end (or side). Returns whether it moved.
     */
    private boolean attachSym(Marks.Stamp s) {
        if (items == null || s.kind != Marks.Stamp.SYM) return false;
        int c = Mep.connectOf(s.sym);
        if (c < 0) return false;
        int kind = c >= 100 ? Marks.Run.DUCT : Marks.Run.PIPE;
        float cx = s.rect.centerX(), cy = s.rect.centerY();
        float w = s.rect.width(), h = s.rect.height();
        float grab = Ui.dp(getContext(), 22) / scale;
        boolean inline = inlineSym(s.sym);

        // the nearest pipe / duct of that kind
        Marks.Run best = null;
        float bestD = Float.MAX_VALUE, fx = 0, fy = 0, sx = 0, sy = 0;
        for (Marks.Item it : items) {
            if (!(it instanceof Marks.Run)) continue;
            Marks.Run r = (Marks.Run) it;
            if (r.kind != kind || r.points() < 2) continue;
            for (int i = 2; i + 1 < r.n; i += 2) {
                float ax = r.pts[i - 2], ay = r.pts[i - 1], dx = r.pts[i] - ax, dy = r.pts[i + 1] - ay;
                float l2 = dx * dx + dy * dy;
                if (l2 == 0) continue;
                float t = Math.max(0, Math.min(1, ((cx - ax) * dx + (cy - ay) * dy) / l2));
                float qx = ax + t * dx, qy = ay + t * dy;
                float d = (float) Math.hypot(cx - qx, cy - qy);
                if (d < bestD) {
                    bestD = d;
                    best = r;
                    fx = qx;
                    fy = qy;
                    float l = (float) Math.sqrt(l2);
                    sx = dx / l;
                    sy = dy / l;
                }
            }
        }
        if (best == null) return false;

        if (inline) {
            if (bestD > Math.max(w, h) / 2 + best.w / 2 + grab) return false;
            if (kind == Marks.Run.DUCT && Mep.flowOf(s.sym) != 0) {
                // An air terminal near a duct's end (a flexible's especially) sits centred on that end,
                // the duct dropping into its neck; it keeps its own turn.
                float endR = Math.max(w, h) / 2 + grab;
                for (Marks.Item it : items) {
                    if (!(it instanceof Marks.Run) || ((Marks.Run) it).kind != kind) continue;
                    Marks.Run r = (Marks.Run) it;
                    if (r.points() < 2) continue;
                    for (int e = 0; e < 2; e++) {
                        int i = e == 0 ? 0 : r.n - 2;
                        if (Math.hypot(r.pts[i] - cx, r.pts[i + 1] - cy) < endR) {
                            s.rect.offsetTo(r.pts[i] - w / 2, r.pts[i + 1] - h / 2);
                            return true;
                        }
                    }
                }
                if (best.flex) return false; // never sit along a flexible's curve
            }
            if ((s.sym == 36 || s.sym == 37) && kind == Marks.Run.DUCT) {
                // a damper fills the duct across, thin along it (handle sticks out a little)
                h = best.w * 1.12f;
                w = h * (s.sym == 36 ? 0.42f : 0.6f);
            } else if (kind == Marks.Run.PIPE && Mep.valveStyle(s.sym) >= 0) {
                // a valve to the pipe's own scale: about 3.4 diameters long, its top 2.6 across
                float d = best.w;
                if (marks.scaleOf(pageIndex) <= 0) d = Math.max(d, Ui.dp(getContext(), 4) / scale);
                float[] vz = Mep.valveSize(s.sym, d);
                w = vz[0];
                h = vz[1];
            }
            float ang = (float) Math.toDegrees(Math.atan2(sy, sx));
            if (ang > 90.5f) ang -= 180;
            else if (ang < -89.5f) ang += 180;
            s.rect.set(fx - w / 2, fy - h / 2, fx + w / 2, fy + h / 2);
            s.rot = Math.round(ang * 10) / 10f;
            if (s.size.trim().isEmpty() && !best.size.trim().isEmpty() && kind == Marks.Run.PIPE) s.size = best.size.trim();
            return true;
        }

        // Equipment: touch a nearby end of the pipe / duct, else its side.
        float reach = Math.max(w, h) / 2 + best.w / 2 + grab;
        float ex = 0, ey = 0, ux = 0, uy = 0, endW = best.w;
        boolean atEnd = false;
        float endD = Float.MAX_VALUE;
        for (Marks.Item it : items) {
            if (!(it instanceof Marks.Run)) continue;
            Marks.Run r = (Marks.Run) it;
            if (r.kind != kind || r.points() < 2) continue;
            for (int e = 0; e < 2; e++) {
                int i = e == 0 ? 0 : r.n - 2, j = e == 0 ? 2 : r.n - 4;
                float px = r.pts[i], py = r.pts[i + 1];
                float d = (float) Math.hypot(cx - px, cy - py);
                float l = (float) Math.hypot(px - r.pts[j], py - r.pts[j + 1]);
                if (l == 0 || d > reach || d >= endD) continue;
                endD = d;
                atEnd = true;
                endW = r.w;
                ex = px;
                ey = py;
                ux = (px - r.pts[j]) / l; // pointing out of the end
                uy = (py - r.pts[j + 1]) / l;
            }
        }
        if (!atEnd) {
            if (bestD > reach || bestD == 0) return false;
            ex = fx;
            ey = fy;
            ux = (cx - fx) / bestD; // from the side of the pipe toward the item
            uy = (cy - fy) / bestD;
            ex += ux * best.w / 2;
            ey += uy * best.w / 2;
        }
        // an outlet on a duct's end turns to point straight out of it, its neck as wide as the duct
        if (atEnd && endSym(s.sym)) {
            s.rot = Math.round((float) Math.toDegrees(Math.atan2(uy, ux)) * 10) / 10f;
            h = endW / 0.69f;
            w = h * 0.95f;
            s.rect.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
        }
        // half the item's size along that direction, in its own (turned) frame
        double a = Math.toRadians(s.rot);
        float co = (float) Math.cos(a), si = (float) Math.sin(a);
        float lx = ux * co + uy * si, ly = -ux * si + uy * co;
        float half = (Math.abs(lx) * w + Math.abs(ly) * h) / 2;
        float ncx = ex + ux * half, ncy = ey + uy * half;
        if (Math.hypot(ncx - cx, ncy - cy) < 1e-3) return false;
        s.rect.offsetTo(ncx - w / 2, ncy - h / 2);
        return true;
    }

    /** Finishes a selection box: left-to-right picks what is fully inside, right-to-left also what it touches. */
    private void finishBox() {
        if (items == null) return;
        float l = (Math.min(boxX0, boxX1) - offX) / scale, t = (Math.min(boxY0, boxY1) - offY) / scale;
        float rr = (Math.max(boxX0, boxX1) - offX) / scale, b = (Math.max(boxY0, boxY1) - offY) / scale;
        RectF box = new RectF(l, t, rr, b);
        boolean crossing = boxX1 < boxX0;
        picked.clear();
        for (Marks.Item it : items) {
            RectF ib = Marks.bounds(it);
            if (ib.isEmpty() && ib.width() == 0 && ib.height() == 0 && !(it instanceof Marks.Stroke)) continue;
            boolean in = crossing ? RectF.intersects(box, ib) && touches(it, box) : box.contains(ib);
            if (in) picked.add(it);
        }
    }

    /** For a crossing box: does a line item really pass through it (not just its bounding box)? */
    private static boolean touches(Marks.Item it, RectF box) {
        float[] p;
        int n;
        if (it instanceof Marks.Run) {
            p = ((Marks.Run) it).pts;
            n = ((Marks.Run) it).n;
        } else if (it instanceof Marks.Stroke) {
            p = ((Marks.Stroke) it).pts;
            n = ((Marks.Stroke) it).n;
        } else if (it instanceof Marks.Dim) {
            p = ((Marks.Dim) it).line();
            n = 4;
        } else {
            return true;
        }
        if (n == 2) return box.contains(p[0], p[1]);
        for (int i = 2; i + 1 < n; i += 2) {
            if (segHitsRect(p[i - 2], p[i - 1], p[i], p[i + 1], box)) return true;
        }
        return false;
    }

    private static boolean segHitsRect(float x1, float y1, float x2, float y2, RectF r) {
        if (r.contains(x1, y1) || r.contains(x2, y2)) return true;
        // clip the segment against the box (Liang–Barsky)
        float t0 = 0, t1 = 1, dx = x2 - x1, dy = y2 - y1;
        float[] pp = {-dx, dx, -dy, dy}, qq = {x1 - r.left, r.right - x1, y1 - r.top, r.bottom - y1};
        for (int i = 0; i < 4; i++) {
            if (pp[i] == 0) {
                if (qq[i] < 0) return false;
            } else {
                float t = qq[i] / pp[i];
                if (pp[i] < 0) t0 = Math.max(t0, t);
                else t1 = Math.min(t1, t);
                if (t0 > t1) return false;
            }
        }
        return true;
    }

    // ---- touch ----

    private int pickGesture(float x, float y) {
        if (tool == SELECT) {
            if (onPicked(x, y)) return G_GROUP_MOVE;
            if (penSeen && !downIsPen) return G_NAV;
            return G_BOX;
        }
        if (selected != null) {
            RectF r = selected.rect;
            RectF hf = handleFrame(selected);
            float[] tl = stampPt(selected, hf.left, hf.top), br = stampPt(selected, hf.right, hf.bottom);
            float[] realTl = stampPt(selected, r.left, r.top);
            float[] rh = rotHandle(selected);
            float[] ph = plusHandle(selected);
            if (!Float.isNaN(selected.lx)
                    && Math.hypot(x - (offX + selected.lx * scale), y - (offY + selected.ly * scale)) <= hitR) {
                return G_TIP;
            }
            if (ph != null && Math.hypot(x - ph[0], y - ph[1]) <= hitR * 1.2f) return G_PLUS;
            if (Math.hypot(x - rh[0], y - rh[1]) <= hitR) return G_ROTATE;
            if (Math.hypot(x - tl[0], y - tl[1]) <= hitR) return G_DELETE;
            if (selected.kind == Marks.Stamp.ROOM) {
                // a room belongs to its walls: it doesn't move or stretch by hand
            } else if (Math.hypot(x - br[0], y - br[1]) <= hitR) {
                // Resize in the item's own (turned) frame, keeping its top-left corner fixed.
                anchorX = (realTl[0] - offX) / scale;
                anchorY = (realTl[1] - offY) / scale;
                float[] lf = cornerLocal(x, y, selected.rot);
                grabDx = r.width() - lf[0];
                grabDy = r.height() - lf[1];
                grabAspect = r.width() / Math.max(0.001f, r.height());
                return G_RESIZE;
            }
            float[] l = toLocal(selected, x, y);
            if (hf.contains(l[0], l[1]) && selected.kind != Marks.Stamp.ROOM) return G_MOVE;
        }
        if (selDim != null) {
            float[] h = dimHandle(selDim);
            // a dimension stays where it belongs: it moves only with the pipe / item it measures
        }
        if (selRun != null && tool != RUN && tool != SYMBOL && tool != DIM && selRun.points() >= 1) {
            float hx = offX + selRun.pts[0] * scale, hy = offY + selRun.pts[1] * scale;
            if (Math.hypot(x - hx, y - hy) <= hitR) return G_RUN_DELETE;
            if (selRun.near((x - offX) / scale, (y - offY) / scale, Ui.dp(getContext(), 12) / scale)) {
                return G_RUN_MOVE;
            }
        }
        // Once a pen has been used, the pen draws and fingers move / zoom / turn pages.
        if (penSeen && !downIsPen && (tool == RUN || tool == DIM || tool == CAL || tool == PEN
                || tool == HI || tool == ERASER || tool == SHAPE || tool == POLY)) {
            return G_NAV;
        }
        if (tool == SHAPE) return G_SHAPE;
        if (tool == POLY) return G_POLY;
        if ((tool == HAND || tool == RUN) && items != null) {
            // a take-off under the touch: a tap turns it to face the other way
            Marks.Fit tf = fitAt(x, y);
            if (tf != null && tf.type == Marks.Fit.TAKEOFF) {
                flipTarget = tf;
                return G_FIT_FLIP;
            }
        }
        if (tool == HAND && items != null) {
            // Drag from an elbow (its bend, corner or where a pipe meets it) or from a tee:
            // a branch out of that joint (elbow -> tee, tee -> cross).
            float[] jp = jointAt(x, y);
            if (jp != null) return G_FIT_BRANCH;
        }
        if (tool == HAND && items != null) {
            // Drag from a pipe / duct's end: draw the next piece on from there.
            float er = Ui.dp(getContext(), 16);
            for (int k = items.size() - 1; k >= 0; k--) {
                Marks.Item it = items.get(k);
                if (!(it instanceof Marks.Run)) continue;
                Marks.Run r = (Marks.Run) it;
                if (r.points() < 2) continue;
                for (int e = 0; e < 2; e++) {
                    int i = e == 0 ? 0 : r.n - 2;
                    float ex = offX + r.pts[i] * scale, ey = offY + r.pts[i + 1] * scale;
                    if (Math.hypot(x - ex, y - ey) <= Math.max(er, r.w * scale * 0.6f)) {
                        selRun = r;
                        runPlusEnd = e;
                        return G_RUN_PLUS;
                    }
                }
            }
        }
        if (tool == HAND && items != null) {
            // Grab a unit by its edge (just outside its outline) and drag: a pipe / duct comes out of it.
            float ring = Ui.dp(getContext(), 16) / scale;
            for (int k = items.size() - 1; k >= 0; k--) {
                Marks.Item it = items.get(k);
                if (!(it instanceof Marks.Stamp)) continue;
                Marks.Stamp st = (Marks.Stamp) it;
                if (st.kind != Marks.Stamp.SYM || Mep.connectionsOf(st.sym).length == 0) continue;
                float[] l = toLocal(st, x, y);
                RectF r = st.rect;
                boolean inside = r.contains(l[0], l[1]);
                RectF outer = new RectF(r);
                outer.inset(-ring, -ring);
                if (!inside && outer.contains(l[0], l[1])) {
                    selected = st;
                    return G_PLUS;
                }
            }
        }
        if (tool == HAND) {
            // touch an item and drag: it moves (a quick tap still opens it)
            Marks.Item it = itemAt(x, y);
            boolean room = it instanceof Marks.Stamp && ((Marks.Stamp) it).kind == Marks.Stamp.ROOM;
            if (it != null && !(it instanceof Marks.Fit) && !room && !(it instanceof Marks.Dim)) {
                dragItem = it;
                return G_ITEM_DRAG;
            }
        }
        if (tool == RUN) {
            // the pen on a dimension: it's for that dimension (which side it sits), not a new pipe
            Marks.Dim d = dimOnLine(x, y);
            if (d != null) {
                selDim = d;
                selRun = null;
                selected = null;
                invalidate();
                return G_DIM_OFF;
            }
            return G_RUN_DRAG;
        }
        if (tool == DIM || tool == CAL) return G_DIM_DRAG;
        if (tool == WALL) return G_WALL;
        if (tool == PEN || tool == HI) return G_DRAW;
        if (tool == ERASER) return G_ERASE;
        return G_NAV;
    }

    private void addPoint(float x, float y, boolean force) {
        float px = Math.max(0, Math.min(pageW, (x - offX) / scale));
        float py = Math.max(0, Math.min(pageH, (y - offY) / scale));
        if (!force && cur.n >= 2) {
            float dx = (px - cur.pts[cur.n - 2]) * scale, dy = (py - cur.pts[cur.n - 1]) * scale;
            if (dx * dx + dy * dy < 2.25f) return;
        }
        cur.add(px, py);
    }

    private void eraseAt(float x, float y) {
        if (items == null) return;
        float px = (x - offX) / scale, py = (y - offY) / scale;
        float r = Ui.dp(getContext(), 12) / scale;
        ArrayList<Marks.Item> hit = new ArrayList<>();
        for (int i = items.size() - 1; i >= 0; i--) {
            Marks.Item it = items.get(i);
            if ((it instanceof Marks.Stroke && ((Marks.Stroke) it).near(px, py, r))
                    || (it instanceof Marks.Run && ((Marks.Run) it).near(px, py, r))
                    || (it instanceof Marks.Fit && ((Marks.Fit) it).near(px, py, r))
                    || (it instanceof Marks.Dim && ((Marks.Dim) it).near(px, py, r))) hit.add(it);
        }
        boolean changed = !hit.isEmpty();
        if (changed) eraseItems(hit);
        if (changed) {
            invalidate();
            if (host != null) host.onMarksChanged();
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!hasPage) return false;
        MotionEvent f = penOnly(e);
        if (f == null) return true; // a resting palm while the pen is in use: ignored
        boolean r = handleTouch(f);
        if (f != e) f.recycle();
        return r;
    }

    // ---- pen (stylus) first: while the pen touches, other touches (a resting palm) are ignored ----

    private int penId = -1;
    private boolean ignoreRest;
    /** A pen has been used on this device: from then on fingers only move the drawing. */
    boolean penSeen;
    /** The touch now starting is the pen. */
    private boolean downIsPen;

    private static boolean isPen(MotionEvent e, int i) {
        int t = e.getToolType(i);
        return t == MotionEvent.TOOL_TYPE_STYLUS || t == MotionEvent.TOOL_TYPE_ERASER;
    }

    /** The event as the drawing should see it, or null to ignore it. */
    private MotionEvent penOnly(MotionEvent e) {
        int a = e.getActionMasked();
        if (ignoreRest) {
            // The pen has lifted but the palm is still down: wait until everything is up.
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) ignoreRest = false;
            return null;
        }
        if (penId == -1) {
            int pi = -1;
            for (int i = 0; i < e.getPointerCount(); i++) if (isPen(e, i)) pi = i;
            if (pi < 0) return e; // fingers only: everything as usual
            if (a == MotionEvent.ACTION_DOWN) {
                penId = e.getPointerId(pi);
                return e;
            }
            if (a == MotionEvent.ACTION_POINTER_DOWN && e.getActionIndex() == pi) {
                // The pen came down while a palm/finger was resting: drop that, follow the pen.
                MotionEvent cancel = MotionEvent.obtain(e);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                handleTouch(cancel);
                cancel.recycle();
                penId = e.getPointerId(pi);
                return single(e, pi, MotionEvent.ACTION_DOWN);
            }
            return e;
        }
        int pi = e.findPointerIndex(penId);
        if (pi < 0) {
            penId = -1;
            return null;
        }
        switch (a) {
            case MotionEvent.ACTION_MOVE:
                return e.getPointerCount() == 1 ? e : single(e, pi, MotionEvent.ACTION_MOVE);
            case MotionEvent.ACTION_POINTER_UP:
                if (e.getActionIndex() != pi) return null; // the palm lifted
                penId = -1;
                ignoreRest = true;
                return single(e, pi, MotionEvent.ACTION_UP);
            case MotionEvent.ACTION_UP:
                penId = -1;
                return e.getPointerCount() == 1 ? e : single(e, pi, MotionEvent.ACTION_UP);
            case MotionEvent.ACTION_CANCEL:
                penId = -1;
                return e.getPointerCount() == 1 ? e : single(e, pi, MotionEvent.ACTION_CANCEL);
            default:
                return null; // another finger/palm going down or up while the pen draws
        }
    }

    /** Just one pointer of an event (with its in-between samples, so lines stay smooth). */
    private static MotionEvent single(MotionEvent e, int idx, int action) {
        MotionEvent.PointerProperties[] pp = {new MotionEvent.PointerProperties()};
        e.getPointerProperties(idx, pp[0]);
        pp[0].id = 0;
        MotionEvent.PointerCoords[] pc = {new MotionEvent.PointerCoords()};
        int hs = action == MotionEvent.ACTION_MOVE ? e.getHistorySize() : 0;
        MotionEvent out;
        if (hs > 0) {
            e.getHistoricalPointerCoords(idx, 0, pc[0]);
            out = MotionEvent.obtain(e.getDownTime(), e.getHistoricalEventTime(0), action, 1, pp, pc,
                    e.getMetaState(), e.getButtonState(), 1f, 1f, e.getDeviceId(), 0, e.getSource(), e.getFlags());
            for (int h = 1; h < hs; h++) {
                e.getHistoricalPointerCoords(idx, h, pc[0]);
                out.addBatch(e.getHistoricalEventTime(h), pc, e.getMetaState());
            }
            e.getPointerCoords(idx, pc[0]);
            out.addBatch(e.getEventTime(), pc, e.getMetaState());
        } else {
            e.getPointerCoords(idx, pc[0]);
            out = MotionEvent.obtain(e.getDownTime(), e.getEventTime(), action, 1, pp, pc,
                    e.getMetaState(), e.getButtonState(), 1f, 1f, e.getDeviceId(), 0, e.getSource(), e.getFlags());
        }
        return out;
    }

    private boolean handleTouch(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            downIsPen = isPen(e, 0);
            if (downIsPen && !penSeen) {
                penSeen = true;
                if (host != null) host.onPenSeen();
            }
        }
        scaleDet.onTouchEvent(e);
        float x = e.getX(), y = e.getY();

        if (a == MotionEvent.ACTION_DOWN) {
            tapDownT = e.getEventTime();
            tapFingers = 1;
            tapScale = scale;
            tapOffX = offX;
            tapOffY = offY;
        } else if (a == MotionEvent.ACTION_POINTER_DOWN) {
            tapFingers = Math.max(tapFingers, e.getPointerCount());
        } else if (a == MotionEvent.ACTION_UP && tapFingers >= 2) {
            // Two / three fingers touched and lifted quickly without moving or zooming: undo / redo.
            boolean still = Math.abs(scale / tapScale - 1) < 0.04f
                    && Math.hypot(offX - tapOffX, offY - tapOffY) < touchSlop * 1.5f;
            if (still && e.getEventTime() - tapDownT < 320 && host != null) {
                int n = Math.min(3, tapFingers);
                tapFingers = 0;
                host.onFingerTap(n);
            }
            tapFingers = 0;
        }
        if (a == MotionEvent.ACTION_DOWN) {
            scroller.forceFinished(true);
            if (anim != null) anim.cancel();
            moved = false;
            gesture = pickGesture(x, y);
            if (gesture == G_DRAW || gesture == G_ERASE) {
                selected = null;
                selRun = null;
                selDim = null;
            }
            lineDrag = false;
            downX = x;
            downY = y;
            downT = e.getEventTime();
            turned = false;
            if (gesture == G_DRAW) {
                cur = new Marks.Stroke();
                boolean hi = tool == HI;
                cur.hi = hi;
                cur.color = hi ? hiColor : penColor;
                cur.width = (hi ? hiWidthPx : penWidthPx) / scale;
                addPoint(x, y, true);
            }
            lastX = x;
            lastY = y;
        }

        if (a == MotionEvent.ACTION_POINTER_DOWN && gesture != G_PINCH) {
            // A second finger always means move and zoom, whatever tool is chosen.
            if (gesture == G_NAV) {
                MotionEvent cancel = MotionEvent.obtain(e);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                det.onTouchEvent(cancel);
                cancel.recycle();
            }
            if (gesture == G_ITEM_DRAG) {
                if (moved) finishItemDrag();
                else {
                    MotionEvent cancel = MotionEvent.obtain(e);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    det.onTouchEvent(cancel);
                    cancel.recycle();
                }
            }
            if ((gesture == G_MOVE || gesture == G_RESIZE || gesture == G_RUN_MOVE || gesture == G_ROTATE) && moved && host != null) {
                host.onMarksChanged();
            }
            if (gesture == G_RUN_DRAG) cancelRubber();
            lineDrag = false;
            cur = null;
            gesture = G_PINCH;
            invalidate();
        }

        switch (gesture) {
            case G_POLY:
                // Like AutoCAD: the first drag draws the first leg; after that every drag (or tap)
                // carries the same polyline on from its end, until Done / Close.
                if (a == MotionEvent.ACTION_DOWN) {
                    if (polyActive()) {
                        polyOn = polyCur;
                        polyAtStart = false;
                        polySX = polyCur.pts[polyCur.n - 2];
                        polySY = polyCur.pts[polyCur.n - 1];
                        float[] s0 = snapPoly(x, y, true);
                        polyOn = polyCur;
                        polyRX = s0[0];
                        polyRY = s0[1];
                        polyRub = true;
                    } else {
                        polyCur = null;
                        float[] s0 = snapPoly(x, y, false);
                        polySX = polyRX = s0[0];
                        polySY = polyRY = s0[1];
                        polyRub = false;
                    }
                    invalidate();
                } else if (a == MotionEvent.ACTION_MOVE) {
                    if (!moved && Math.hypot(x - downX, y - downY) < touchSlop) break;
                    moved = true;
                    polyRub = true;
                    Marks.Stroke keepOn = polyOn;
                    boolean keepStart = polyAtStart;
                    float[] s1 = snapPoly(x, y, true);
                    polyOn = keepOn;
                    polyAtStart = keepStart;
                    polyRX = s1[0];
                    polyRY = s1[1];
                    invalidate();
                } else if (a == MotionEvent.ACTION_UP) {
                    if (!moved && !polyActive()) {
                        // a tap on a polyline (not drawing one): open it to make it a pipe / duct
                        Marks.Stroke st = strokeAt(x, y);
                        if (st != null && host != null) host.onTapItem(st);
                    } else if (moved || polyActive()) {
                        Marks.Stroke keepOn = polyOn;
                        boolean keepStart = polyAtStart;
                        float[] s2 = snapPoly(x, y, true);
                        polyOn = keepOn;
                        polyAtStart = keepStart;
                        polyLeg(polySX, polySY, s2[0], s2[1]);
                    }
                    polyRub = false;
                    moved = false;
                    invalidate();
                } else if (a == MotionEvent.ACTION_CANCEL) {
                    polyRub = false;
                    moved = false;
                    invalidate();
                }
                break;
            case G_ITEM_DRAG:
                if (dragItem == null) break;
                if (a == MotionEvent.ACTION_DOWN) {
                    groupDx = groupDy = 0;
                    riders.clear();
                    det.onTouchEvent(e);
                } else if (a == MotionEvent.ACTION_MOVE) {
                    if (!moved && Math.hypot(x - downX, y - downY) < touchSlop) {
                        det.onTouchEvent(e);
                        break;
                    }
                    if (!moved) {
                        // it's a drag, not a tap: stop the tap detector, pick the item up
                        MotionEvent cancel = MotionEvent.obtain(e);
                        cancel.setAction(MotionEvent.ACTION_CANCEL);
                        det.onTouchEvent(cancel);
                        cancel.recycle();
                        if (dragItem instanceof Marks.Run) {
                            riders.addAll(ridersOf((Marks.Run) dragItem));
                            riders.addAll(dimsOf((Marks.Run) dragItem)); // its dimension stays with it
                            grabLinks((Marks.Run) dragItem);
                        }
                        if (dragItem instanceof Marks.Stamp) {
                            grabFlexFollowers((Marks.Stamp) dragItem);
                            riders.addAll(dimsOnStamp((Marks.Stamp) dragItem));
                        }
                        selected = dragItem instanceof Marks.Stamp ? (Marks.Stamp) dragItem : null;
                        selRun = dragItem instanceof Marks.Run ? (Marks.Run) dragItem : null;
                        selDim = dragItem instanceof Marks.Dim ? (Marks.Dim) dragItem : null;
                        moved = true;
                    }
                    float dx = (x - lastX) / scale, dy = (y - lastY) / scale;
                    if (dragItem instanceof Marks.Stamp && !Float.isNaN(((Marks.Stamp) dragItem).lx)) {
                        ((Marks.Stamp) dragItem).rect.offset(dx, dy); // the arrow stays on its target
                    } else {
                        Marks.offset(dragItem, dx, dy);
                    }
                    for (Marks.Item r : riders) Marks.offset(r, dx, dy);
                    moveFlexFollowers(dx, dy);
                    groupDx += dx;
                    groupDy += dy;
                    stretchLinks(groupDx, groupDy);
                    lastX = x;
                    lastY = y;
                    invalidate();
                } else if (a == MotionEvent.ACTION_UP) {
                    if (moved) finishItemDrag();
                    else det.onTouchEvent(e); // a tap: opens it as usual
                } else if (a == MotionEvent.ACTION_CANCEL) {
                    if (moved) finishItemDrag();
                    else det.onTouchEvent(e);
                }
                break;
            case G_SHAPE:
                if (a == MotionEvent.ACTION_DOWN) {
                    shX0 = shX1 = x;
                    shY0 = shY1 = y;
                } else if (a == MotionEvent.ACTION_MOVE) {
                    if (!moved && Math.hypot(x - downX, y - downY) < touchSlop) break;
                    moved = true;
                    shX1 = x;
                    shY1 = y;
                    invalidate();
                } else if (a == MotionEvent.ACTION_UP) {
                    if (moved && shapeKind == 5) {
                        // a note with an arrow: from where the arrow points to where the note goes
                        Marks.Stamp s = new Marks.Stamp();
                        s.kind = Marks.Stamp.TEXT;
                        s.text = "Note";
                        s.color = noteColor;
                        s.boxed = true;
                        float[] nat = Marks.StampArt.natural(s);
                        float hh = Ui.dp(getContext(), 30) / scale, ww = hh * nat[0] / nat[1];
                        float bx = (x - offX) / scale, by = (y - offY) / scale;
                        s.rect.set(bx - ww / 2, by - hh / 2, bx + ww / 2, by + hh / 2);
                        s.lx = (shX0 - offX) / scale;
                        s.ly = (shY0 - offY) / scale;
                        marks.add(pageIndex, s);
                        selected = s;
                        if (host != null) {
                            host.onMarksChanged();
                            host.onTapItem(s); // type the note straight away
                        }
                    } else if (moved && shapeKind == 6) {
                        shX1 = x;
                        shY1 = y;
                        float[] b = shapeBox();
                        float minPx = Ui.dp(getContext(), 16);
                        if (b[2] - b[0] >= minPx && b[3] - b[1] >= minPx) {
                            Marks.Stamp s = new Marks.Stamp();
                            s.kind = Marks.Stamp.ROOM;
                            s.sym = Design.clampType(roomType);
                            int same = 0;
                            for (Marks.Item it : items) {
                                if (it instanceof Marks.Stamp && ((Marks.Stamp) it).kind == Marks.Stamp.ROOM
                                        && ((Marks.Stamp) it).sym == s.sym) same++;
                            }
                            s.text = Design.typeName(s.sym) + " " + (same + 1);
                            s.color = Design.TYPE_COLOR[s.sym];
                            s.th = Ui.dp(getContext(), 13) / scale;
                            s.rect.set((b[0] - offX) / scale, (b[1] - offY) / scale,
                                    (b[2] - offX) / scale, (b[3] - offY) / scale);
                            marks.add(pageIndex, s);
                            selected = s;
                            if (host != null) {
                                host.onMarksChanged();
                                host.onTapItem(s); // its type, people, results
                            }
                        }
                    } else if (moved) {
                        shX1 = x;
                        shY1 = y;
                        float[] b = shapeBox();
                        float minPx = Ui.dp(getContext(), 6);
                        if (b[2] - b[0] >= minPx && b[3] - b[1] >= minPx) {
                            Marks.Stamp s = new Marks.Stamp();
                            s.kind = shapeKind <= 1 || shapeKind == 4 ? Marks.Stamp.RECT : Marks.Stamp.OVAL;
                            s.cloud = shapeKind == 4;
                            s.color = shapeKind == 4 ? noteColor : penColor;
                            s.lw = shapeLw;
                            s.rect.set((b[0] - offX) / scale, (b[1] - offY) / scale,
                                    (b[2] - offX) / scale, (b[3] - offY) / scale);
                            marks.add(pageIndex, s);
                            if (host != null) host.onMarksChanged();
                        }
                    }
                    moved = false;
                    invalidate();
                } else if (a == MotionEvent.ACTION_CANCEL) {
                    moved = false;
                    invalidate();
                }
                break;
            case G_BOX:
                if (a == MotionEvent.ACTION_DOWN) {
                    boxX0 = boxX1 = x;
                    boxY0 = boxY1 = y;
                } else if (a == MotionEvent.ACTION_MOVE) {
                    if (!moved && Math.hypot(x - downX, y - downY) < touchSlop) break;
                    moved = true;
                    boxX1 = x;
                    boxY1 = y;
                    invalidate();
                } else if (a == MotionEvent.ACTION_UP) {
                    if (moved) {
                        boxX1 = x;
                        boxY1 = y;
                        finishBox();
                    } else {
                        // a tap: add / take off the item under it, or clear on empty paper
                        Marks.Item it = itemAt(x, y);
                        if (it == null) picked.clear();
                        else if (!picked.remove(it)) picked.add(it);
                    }
                    moved = false;
                    invalidate();
                    if (host != null) host.onPicked();
                } else if (a == MotionEvent.ACTION_CANCEL) {
                    moved = false;
                    invalidate();
                }
                break;
            case G_GROUP_MOVE:
                if (a == MotionEvent.ACTION_DOWN) {
                    groupDx = groupDy = 0;
                    // fittings and equipment sitting on a picked pipe / duct come along
                    riders.clear();
                    for (Marks.Item p : picked) {
                        if (!(p instanceof Marks.Run)) continue;
                        for (Marks.Stamp s : ridersOf((Marks.Run) p)) {
                            if (!picked.contains(s) && !riders.contains(s)) riders.add(s);
                        }
                        for (Marks.Dim d : dimsOf((Marks.Run) p)) {
                            if (!picked.contains(d) && !riders.contains(d)) riders.add(d);
                        }
                    }
                } else if (a == MotionEvent.ACTION_MOVE) {
                    if (!moved && Math.hypot(x - downX, y - downY) < touchSlop) break;
                    float dx = (x - lastX) / scale, dy = (y - lastY) / scale;
                    if (!moved) { // the slop distance counts too
                        dx = (x - downX) / scale;
                        dy = (y - downY) / scale;
                    }
                    for (Marks.Item it : picked) Marks.offset(it, dx, dy);
                    for (Marks.Item it : riders) Marks.offset(it, dx, dy);
                    groupDx += dx;
                    groupDy += dy;
                    lastX = x;
                    lastY = y;
                    moved = true;
                    invalidate();
                } else if (a == MotionEvent.ACTION_UP) {
                    if (moved) {
                        ArrayList<Marks.Item> all = new ArrayList<>(picked);
                        all.addAll(riders);
                        marks.moved(pageIndex, all, groupDx, groupDy);
                        if (host != null) host.onMarksChanged();
                    } else {
                        Marks.Item it = itemAt(x, y);
                        if (it != null) {
                            picked.remove(it);
                            invalidate();
                            if (host != null) host.onPicked();
                        }
                    }
                    moved = false;
                }
                break;
            case G_RUN_DRAG:
                if (draft == null) break;
                if (a == MotionEvent.ACTION_MOVE) {
                    if (!rubber && Math.hypot(x - downX, y - downY) < touchSlop) break;
                    if (!rubber) {
                        rubber = true;
                        selected = null;
                        selRun = null;
                        selDim = null;
                        draft = newDraft(draft.kind, draft.sys);
                        if (draft.points() == 0) {
                            // Finger down is where the pipe starts.
                            float[] s = snapRun(downX, downY);
                            draft.add(s[0], s[1]);
                            // Started from another pipe/duct of the same kind: carry on its size.
                            Marks.Run from = runThrough(s[0], s[1], draft.kind);
                            if (from != null) {
                                draft.th = from.th;
                                draft.col = from.col;
                                if (sizePicked && !runSize.isEmpty() && !runSize.equalsIgnoreCase(from.size.trim())) {
                                    // a new size picked while drawing: this piece is that size (a reducer joins them)
                                    draft.size = runSize;
                                    draft.w = widthForSize(draft.kind, runSize, from, from.w);
                                } else {
                                    draft.size = from.size;
                                    draft.w = from.w;
                                }
                            }
                            rubAddedStart = true;
                            if (host != null) host.onDraftChanged(draft.points());
                        }
                    }
                    float[] s = snapRun(x, y);
                    rubX = s[0];
                    rubY = s[1];
                    invalidate();
                } else if (a == MotionEvent.ACTION_UP) {
                    if (rubber) {
                        // Each drag is one pipe, saved as soon as the finger lifts.
                        rubber = false;
                        commitRunPoint(rubX, rubY);
                        Marks.Run done = draft;
                        draft = newDraft(done.kind, done.sys);
                        if (done.points() >= 2) commitRun(done, autoDim);
                        if (host != null) host.onDraftChanged(0);
                    } else {
                        // A tap on something already drawn opens it for editing;
                        // a tap on empty drawing adds a point to the pipe.
                        Marks.Stamp hs = stampAt(x, y);
                        Marks.Run hr = hs == null ? runAt(x, y) : null;
                        Marks.Dim hd = hs == null && hr == null ? dimAt(x, y) : null;
                        selected = hs;
                        selRun = hr;
                        selDim = hd;
                        invalidate();
                        if (host != null) host.onTapItem(hs != null ? hs : hr != null ? hr : hd != null ? hd : fitAt(x, y));
                    }
                    rubAddedStart = false;
                    invalidate();
                } else if (a == MotionEvent.ACTION_CANCEL) {
                    cancelRubber();
                }
                break;
            case G_NAV:
                det.onTouchEvent(e);
                // A slow but clear sideways swipe across the whole page also turns it.
                if (a == MotionEvent.ACTION_UP && !turned && scale <= fitScale * 1.05f
                        && Math.abs(x - downX) > getWidth() * 0.22f
                        && Math.abs(x - downX) > Math.abs(y - downY) * 1.5f) {
                    turned = true;
                    if (host != null) host.onPageFling(x < downX ? 1 : -1);
                }
                if (tool == SYMBOL && a == MotionEvent.ACTION_UP
                        && Math.hypot(x - downX, y - downY) < touchSlop
                        && e.getEventTime() - downT < 500) {
                    symbolTap(x, y);
                }
                // A finger tap while drawing pipes / dimensions: open what's under it.
                if ((tool == RUN || tool == DIM || tool == CAL) && a == MotionEvent.ACTION_UP
                        && Math.hypot(x - downX, y - downY) < touchSlop
                        && e.getEventTime() - downT < 500) {
                    Marks.Stamp hs = stampAt(x, y);
                    Marks.Run hr = hs == null ? runAt(x, y) : null;
                    Marks.Dim hd = hs == null && hr == null ? dimAt(x, y) : null;
                    selected = hs;
                    selRun = hr;
                    selDim = hd;
                    invalidate();
                    if (host != null) host.onTapItem(hs != null ? hs : hr != null ? hr : hd != null ? hd : fitAt(x, y));
                }
                break;
            case G_RUN_MOVE:
                if (a == MotionEvent.ACTION_MOVE && selRun != null) {
                    if (!moved && Math.hypot(x - downX, y - downY) < touchSlop) break;
                    if (!moved) {
                        riders.clear();
                        riders.addAll(ridersOf(selRun));
                        riders.addAll(dimsOf(selRun));
                    }
                    for (Marks.Item r : riders) Marks.offset(r, (x - lastX) / scale, (y - lastY) / scale);
                    selRun.offset((x - lastX) / scale, (y - lastY) / scale);
                    lastX = x;
                    lastY = y;
                    moved = true;
                    invalidate();
                } else if (a == MotionEvent.ACTION_UP) {
                    if (moved && host != null) host.onMarksChanged();
                    else det.onTouchEvent(e);
                }
                if (!moved && a != MotionEvent.ACTION_UP) det.onTouchEvent(e);
                break;
            case G_RUN_DELETE:
                if (a == MotionEvent.ACTION_UP && selRun != null && selRun.points() >= 1) {
                    float hx = offX + selRun.pts[0] * scale, hy = offY + selRun.pts[1] * scale;
                    if (Math.hypot(x - hx, y - hy) <= hitR * 1.5f) {
                        eraseItems(java.util.Collections.singletonList(selRun));
                        invalidate();
                        if (host != null) host.onMarksChanged();
                    }
                }
                break;
            case G_DRAW:
                if (cur == null) break;
                if (a == MotionEvent.ACTION_MOVE) {
                    for (int i = 0, n = e.getHistorySize(); i < n; i++) {
                        addPoint(e.getHistoricalX(i), e.getHistoricalY(i), false);
                    }
                    addPoint(x, y, false);
                    invalidate();
                } else if (a == MotionEvent.ACTION_UP) {
                    addPoint(x, y, cur.n == 2);
                    marks.add(pageIndex, cur);
                    cur = null;
                    invalidate();
                    if (host != null) host.onMarksChanged();
                } else if (a == MotionEvent.ACTION_CANCEL) {
                    cur = null;
                    invalidate();
                }
                break;
            case G_ERASE:
                if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE) {
                    for (int i = 0, n = e.getHistorySize(); i < n; i++) {
                        eraseAt(e.getHistoricalX(i), e.getHistoricalY(i));
                    }
                    eraseAt(x, y);
                }
                break;
            case G_MOVE:
                if (a == MotionEvent.ACTION_MOVE && selected != null) {
                    if (!moved && Math.hypot(x - downX, y - downY) < touchSlop) break;
                    if (!moved) grabFlexFollowers(selected);
                    RectF r = selected.rect;
                    float dx = (x - lastX) / scale, dy = (y - lastY) / scale;
                    if (r.width() < pageW) dx = Math.max(-r.left, Math.min(pageW - r.right, dx));
                    if (r.height() < pageH) dy = Math.max(-r.top, Math.min(pageH - r.bottom, dy));
                    r.offset(dx, dy);
                    moveFlexFollowers(dx, dy);
                    lastX = x;
                    lastY = y;
                    moved = true;
                    invalidate();
                } else if (a == MotionEvent.ACTION_UP && host != null) {
                    if (moved) {
                        if (selected != null && attachSym(selected)) invalidate();
                        if (selected != null) syncFlexFollowers(selected);
                        host.onMarksChanged();
                    } else if (selected != null) host.onTapItem(selected);
                }
                break;
            case G_RESIZE:
                if (a == MotionEvent.ACTION_MOVE && selected != null) {
                    RectF r = selected.rect;
                    float minW = Ui.dp(getContext(), 28) / scale;
                    float[] lf = cornerLocal(x, y, selected.rot);
                    float w = Math.max(minW, lf[0] + grabDx), h;
                    if (selected.kind == Marks.Stamp.RECT || selected.kind == Marks.Stamp.OVAL
                            || selected.kind == Marks.Stamp.ROOM) {
                        // Shapes stretch freely: width and height follow the finger separately.
                        h = Math.max(minW, lf[1] + grabDy);
                    } else {
                        h = w / grabAspect;
                    }
                    // New middle, so the (turned) top-left corner stays where it was.
                    double ang = Math.toRadians(selected.rot);
                    float cc = (float) Math.cos(ang), sn = (float) Math.sin(ang);
                    float mx = anchorX + (w / 2) * cc - (h / 2) * sn;
                    float my = anchorY + (w / 2) * sn + (h / 2) * cc;
                    r.set(mx - w / 2, my - h / 2, mx + w / 2, my + h / 2);
                    moved = true;
                    invalidate();
                } else if (a == MotionEvent.ACTION_UP && moved && host != null) {
                    rememberSym(selected);
                    host.onMarksChanged();
                }
                break;
            case G_DIM_DRAG:
                if (dimWidth && tool == DIM) {
                    // Width dimension: touch a pipe / duct, slide along it to place, lift.
                    if (a == MotionEvent.ACTION_DOWN) {
                        widthRun = runAt(x, y);
                        if (widthRun != null) {
                            widthPlace(x, y);
                            lineDrag = true;
                            invalidate();
                        }
                    } else if (a == MotionEvent.ACTION_MOVE && widthRun != null) {
                        widthPlace(x, y);
                        invalidate();
                    } else if (a == MotionEvent.ACTION_UP) {
                        if (widthRun != null && lineDrag) {
                            Marks.Dim d = new Marks.Dim();
                            d.x1 = lsx;
                            d.y1 = lsy;
                            d.x2 = lex;
                            d.y2 = ley;
                            d.th = Ui.dp(getContext(), 11) / scale;
                            d.head = dimHead;
                            d.color = dimColor;
                            d.text = widthRun.size.trim();
                            d.lead = widthLead;
                            marks.add(pageIndex, d);
                            if (host != null) host.onMarksChanged();
                        } else if (host != null) {
                            Ui.toast(getContext(), "Touch a pipe or duct, then slide along it to place the width");
                        }
                        lineDrag = false;
                        widthRun = null;
                        invalidate();
                    } else if (a == MotionEvent.ACTION_CANCEL) {
                        lineDrag = false;
                        widthRun = null;
                        invalidate();
                    }
                    break;
                }
                if (a == MotionEvent.ACTION_MOVE) {
                    if (!lineDrag && Math.hypot(x - downX, y - downY) < touchSlop) break;
                    if (!lineDrag) {
                        lineDrag = true;
                        float[] s0 = snapLine(downX, downY, false, 0, 0);
                        lsx = s0[0];
                        lsy = s0[1];
                    }
                    float[] s1 = snapLine(x, y, true, lsx, lsy);
                    lex = s1[0];
                    ley = s1[1];
                    invalidate();
                } else if (a == MotionEvent.ACTION_UP) {
                    if (lineDrag) {
                        lineDrag = false;
                        float len = (float) Math.hypot(lex - lsx, ley - lsy);
                        if (len > Ui.dp(getContext(), 6) / scale) {
                            if (tool == CAL) {
                                if (host != null) host.onCalibrate(len);
                            } else {
                                Marks.Dim d = new Marks.Dim();
                                d.x1 = lsx;
                                d.y1 = lsy;
                                d.x2 = lex;
                                d.y2 = ley;
                                d.th = Ui.dp(getContext(), 11) / scale;
                                d.head = dimHead;
                                d.color = dimColor;
                                Marks.Run along = runWithPoints(lsx, lsy, lex, ley);
                                if (along != null) d.off = -dimShift(along) * labelSide(d);
                                marks.add(pageIndex, d);
                                if (host != null) host.onMarksChanged();
                            }
                        }
                        invalidate();
                    } else {
                        // A tap: open what's under the finger.
                        Marks.Stamp hs = stampAt(x, y);
                        Marks.Run hr = hs == null ? runAt(x, y) : null;
                        Marks.Dim hd = hs == null && hr == null ? dimAt(x, y) : null;
                        selected = hs;
                        selRun = hr;
                        selDim = hd;
                        invalidate();
                        if (host != null) host.onTapItem(hs != null ? hs : hr != null ? hr : hd != null ? hd : fitAt(x, y));
                    }
                } else if (a == MotionEvent.ACTION_CANCEL) {
                    lineDrag = false;
                    invalidate();
                }
                break;
            case G_FIT_FLIP:
                if (a == MotionEvent.ACTION_MOVE && Math.hypot(x - downX, y - downY) >= touchSlop) moved = true;
                else if (a == MotionEvent.ACTION_UP && !moved && flipTarget != null) {
                    marks.flipFit(pageIndex, flipTarget);
                    invalidate();
                    if (host != null) host.onMarksChanged();
                }
                if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) flipTarget = null;
                break;
            case G_DIM_OFF:
                if (a == MotionEvent.ACTION_MOVE && selDim != null) {
                    if (!moved && Math.hypot(x - downX, y - downY) < touchSlop) break;
                    // Distance (and side) follow the finger, measured square off the line.
                    if (isWidthDim(selDim)) {
                        // a width dimension: pull its line out past either wall
                        float len = selDim.lengthPage();
                        float ux = (selDim.x2 - selDim.x1) / len, uy = (selDim.y2 - selDim.y1) / len;
                        float mx = (selDim.x1 + selDim.x2) / 2, my = (selDim.y1 + selDim.y2) / 2;
                        float along = ((x - offX) / scale - mx) * ux + ((y - offY) / scale - my) * uy;
                        float h = len / 2;
                        // only which side: it stays as far out as it was
                        float keep = Math.max(Math.abs(selDim.lead), Ui.dp(getContext(), 24) / scale);
                        if (along > h) selDim.lead = keep;
                        else if (along < -h) selDim.lead = -keep;
                        moved = true;
                        invalidate();
                        break;
                    }
                    float[] n = selDim.normal();
                    float px = (x - offX) / scale - selDim.x1, py = (y - offY) / scale - selDim.y1;
                    // only which side of the pipe: the distance stays, it can't be pulled away
                    float sd = px * n[0] + py * n[1];
                    float keep = Math.max(Math.abs(selDim.off), Ui.dp(getContext(), 22) / scale);
                    if (Math.abs(sd) > Ui.dp(getContext(), 4) / scale) selDim.off = Math.signum(sd) * keep;
                    moved = true;
                    invalidate();
                } else if (a == MotionEvent.ACTION_UP && selDim != null) {
                    if (!moved && isWidthDim(selDim)) {
                        // Tap: out to the other wall's side (or out at all)
                        selDim.lead = selDim.lead != 0 ? -selDim.lead : Ui.dp(getContext(), 24) / scale;
                        invalidate();
                    } else if (!moved) {
                        // Tap: to the other side (or off the line if it was on it).
                        selDim.off = selDim.off != 0 ? -selDim.off : Ui.dp(getContext(), 22) / scale;
                        invalidate();
                    }
                    if (host != null) host.onMarksChanged();
                }
                break;
            case G_PLUS:
                if (a == MotionEvent.ACTION_MOVE && selected != null) {
                    if (!lineDrag && Math.hypot(x - downX, y - downY) < touchSlop) break;
                    lineDrag = true;
                    float fx = (x - offX) / scale, fy = (y - offY) / scale;
                    float[] st = edgePoint(selected, fx, fy);
                    lsx = st[0];
                    lsy = st[1];
                    float[] en = snapLine(x, y, true, lsx, lsy);
                    lex = en[0];
                    ley = en[1];
                    invalidate();
                } else if (a == MotionEvent.ACTION_UP && selected != null) {
                    if (lineDrag) {
                        lineDrag = false;
                        Marks.Run r = host != null ? host.newConnectedRun(selected) : null;
                        if (r != null && Math.hypot(lex - lsx, ley - lsy) > Ui.dp(getContext(), 6) / scale) {
                            r.add(lsx, lsy);
                            r.add(lex, ley);
                            if (r.kind == Marks.Run.DUCT && !r.flex && runTouching(selected, r.kind, r.sys) == null) {
                                // a duct out of a unit: as wide as the unit's side it leaves from allows
                                double ra = Math.toRadians(-selected.rot);
                                float dx = lex - lsx, dy = ley - lsy;
                                float lx = (float) (dx * Math.cos(ra) - dy * Math.sin(ra));
                                float ly = (float) (dx * Math.sin(ra) + dy * Math.cos(ra));
                                float side = Math.abs(lx) >= Math.abs(ly) ? selected.rect.height() : selected.rect.width();
                                if (side > 0) r.w = side * 0.75f;
                            }
                            commitRun(r, autoDim);
                            Marks.Dim nd = selDim;
                            selected = null;
                            selRun = items != null && items.contains(r) ? r : null;
                            invalidate();
                            if (selRun != null) host.onTapItem(selRun); // change system or size straight away
                            if (nd != null) selDim = nd; // and flip its dimension if needed
                        }
                        invalidate();
                    } else if (host != null) {
                        host.onTapItem(selected); // a tap by its edge just opens it
                    }
                }
                break;
            case G_TIP:
                if (a == MotionEvent.ACTION_MOVE && selected != null) {
                    selected.lx = (x - offX) / scale;
                    selected.ly = (y - offY) / scale;
                    moved = true;
                    invalidate();
                } else if (a == MotionEvent.ACTION_UP && moved && host != null) {
                    host.onMarksChanged();
                }
                break;
            case G_WALL:
                // a wall: drag from end to end (ends snap to other walls' ends)
                if (a == MotionEvent.ACTION_MOVE) {
                    if (!lineDrag && Math.hypot(x - downX, y - downY) < touchSlop) break;
                    if (!lineDrag) {
                        lineDrag = true;
                        if (wallChain && !Float.isNaN(chainX) && !wallBox) {
                            // keeps drawing: the next wall starts where the last one ended
                            lsx = chainX;
                            lsy = chainY;
                        } else {
                            float[] s0 = snapLine(downX, downY, false, 0, 0);
                            float[] al = alignWall(s0[0], s0[1], false, false);
                            lsx = al[0];
                            lsy = al[1];
                            chainSX = lsx;
                            chainSY = lsy;
                        }
                    }
                    float[] s1 = snapLine(x, y, !wallBox, lsx, lsy);
                    boolean horiz = !wallBox && Math.abs(s1[1] - lsy) < 1e-4f && Math.abs(s1[0] - lsx) > 1e-4f;
                    boolean vert = !wallBox && Math.abs(s1[0] - lsx) < 1e-4f && Math.abs(s1[1] - lsy) > 1e-4f;
                    float[] al = alignWall(s1[0], s1[1], vert, horiz);
                    lex = al[0];
                    ley = al[1];
                    invalidate();
                } else if (a == MotionEvent.ACTION_UP) {
                    float minW = Ui.dp(getContext(), 6) / scale;
                    boolean ok = wallBox ? Math.abs(lex - lsx) > minW && Math.abs(ley - lsy) > minW
                            : Math.hypot(lex - lsx, ley - lsy) > minW;
                    if (lineDrag && ok) {
                        Marks.Stroke w = new Marks.Stroke();
                        w.wall = true;
                        w.straight = true;
                        w.color = wallColor;
                        w.width = Math.max(wallW, Ui.dp(getContext(), 1.5f) / scale);
                        w.add(lsx, lsy);
                        if (wallBox) {
                            // four walls round the box, closed
                            w.add(lex, lsy);
                            w.add(lex, ley);
                            w.add(lsx, ley);
                            w.add(lsx, lsy);
                        } else {
                            w.add(lex, ley);
                        }
                        marks.add(pageIndex, w);
                        if (wallChain && !wallBox) {
                            // closed back on its first corner: the run of walls is done
                            boolean closed = Math.hypot(lex - chainSX, ley - chainSY) < Ui.dp(getContext(), 2) / scale;
                            chainX = closed ? Float.NaN : lex;
                            chainY = closed ? Float.NaN : ley;
                        }
                        if (host != null) host.onMarksChanged();
                    }
                    lineDrag = false;
                    guideX = guideY = Float.NaN;
                    invalidate();
                }
                break;
            case G_FIT_BRANCH:
                // dragged out of an elbow / tee: a branch from the joint (tee / cross made on commit)
                if (branchFit == null) break;
                if (a == MotionEvent.ACTION_MOVE) {
                    if (!lineDrag && Math.hypot(x - downX, y - downY) < touchSlop) break;
                    lineDrag = true;
                    lsx = branchX;
                    lsy = branchY;
                    float[] en = snapLine(x, y, true, lsx, lsy);
                    lex = en[0];
                    ley = en[1];
                    invalidate();
                } else if (a == MotionEvent.ACTION_UP) {
                    if (lineDrag && Math.hypot(lex - lsx, ley - lsy) > Ui.dp(getContext(), 6) / scale) {
                        Marks.Fit f = branchFit;
                        Marks.Run r = newDraft(f.kind, f.sys);
                        r.w = f.type == Marks.Fit.TEE ? f.mw : f.w;
                        r.th = f.th;
                        r.col = f.col;
                        String sz = f.size.trim();
                        int cut = sz.indexOf('\u00D7');
                        r.size = cut > 0 ? sz.substring(0, cut) : sz;
                        r.add(lsx, lsy);
                        r.add(lex, ley);
                        commitRun(r, autoDim);
                    } else if (!lineDrag && host != null) {
                        host.onTapItem(branchFit); // a tap just opens the fitting
                    }
                    lineDrag = false;
                    branchFit = null;
                    invalidate();
                }
                break;
            case G_RUN_PLUS:
                // dragged from a pipe / duct's end: a new piece carries it on from that end
                if (selRun == null) break;
                if (a == MotionEvent.ACTION_MOVE) {
                    if (!lineDrag && Math.hypot(x - downX, y - downY) < touchSlop) break;
                    lineDrag = true;
                    int i = runPlusEnd == 0 ? 0 : selRun.n - 2;
                    lsx = selRun.pts[i];
                    lsy = selRun.pts[i + 1];
                    float[] en = snapLine(x, y, true, lsx, lsy);
                    lex = en[0];
                    ley = en[1];
                    invalidate();
                } else if (a == MotionEvent.ACTION_UP) {
                    if (lineDrag && Math.hypot(lex - lsx, ley - lsy) > Ui.dp(getContext(), 6) / scale) {
                        Marks.Run from = selRun;
                        boolean keepFlex = runFlex;
                        runFlex = from.flex;
                        Marks.Run r = newDraft(from.kind, from.sys);
                        runFlex = keepFlex;
                        r.size = from.size;
                        r.w = from.w;
                        r.th = from.th;
                        r.col = from.col;
                        r.add(lsx, lsy);
                        r.add(lex, ley);
                        commitRun(r, autoDim && !r.flex);
                        // keep going: the new end is selected, its + ready
                        selRun = null;
                        if (items != null) {
                            for (int k = items.size() - 1; k >= 0; k--) {
                                Marks.Item it = items.get(k);
                                if (it instanceof Marks.Run && ((Marks.Run) it).near(lex, ley, 0.05f)) {
                                    selRun = (Marks.Run) it;
                                    break;
                                }
                            }
                        }
                    } else if (!lineDrag && host != null) {
                        host.onTapItem(selRun); // a tap on its end just opens it
                    }
                    lineDrag = false;
                    invalidate();
                }
                break;
            case G_ROTATE:
                if (a == MotionEvent.ACTION_MOVE && selected != null) {
                    float px = (x - offX) / scale, py = (y - offY) / scale;
                    float ang = (float) Math.toDegrees(Math.atan2(py - selected.rect.centerY(),
                            px - selected.rect.centerX())) + 90f;
                    float snap = Math.round(ang / 45f) * 45f;
                    if (Math.abs(ang - snap) < 5f) ang = snap; // clicks into 0, 45, 90...
                    ang = ((ang % 360f) + 360f) % 360f;
                    selected.rot = ang;
                    moved = true;
                    invalidate();
                } else if (a == MotionEvent.ACTION_UP && moved && host != null) {
                    rememberSym(selected);
                    host.onMarksChanged();
                }
                break;
            case G_DELETE:
                if (a == MotionEvent.ACTION_UP && selected != null) {
                    RectF hf = handleFrame(selected);
                    float[] tlh = stampPt(selected, hf.left, hf.top);
                    if (Math.hypot(x - tlh[0], y - tlh[1]) <= hitR * 1.5f) {
                        eraseItems(java.util.Collections.singletonList(selected));
                        invalidate();
                        if (host != null) host.onMarksChanged();
                    }
                }
                break;
            case G_PINCH:
                if (a == MotionEvent.ACTION_POINTER_UP && e.getPointerCount() == 2) {
                    int left = e.getActionIndex() == 0 ? 1 : 0;
                    lastX = e.getX(left);
                    lastY = e.getY(left);
                } else if (a == MotionEvent.ACTION_MOVE && e.getPointerCount() == 1
                        && !scaleDet.isInProgress()) {
                    // One finger stayed down after a pinch: keep dragging the page with it.
                    offX += x - lastX;
                    offY += y - lastY;
                    lastX = x;
                    lastY = y;
                    viewChanged();
                }
                break;
        }

        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) gesture = G_NONE;
        return true;
    }
}
