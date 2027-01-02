package com.sheet.viewer;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.SparseArray;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;

/**
 * Everything drawn on top of the PDF: pen strokes, signatures and stamps, per page.
 * All positions are in page points measured from the top-left corner of the page as shown.
 */
final class Marks {

    static abstract class Item {
    }

    static final class Stroke extends Item {
        int color;
        float width;
        boolean hi;
        /** A polyline: straight lines between its points (not a smoothed freehand curve). */
        boolean straight;
        /** A wall (Design): spaces are found inside walls. */
        boolean wall;
        float[] pts = new float[64];
        int n; // number of floats used in pts
        final RectF box = new RectF();
        private Path path;

        void add(float x, float y) {
            if (n + 2 > pts.length) {
                float[] bigger = new float[pts.length * 2];
                System.arraycopy(pts, 0, bigger, 0, n);
                pts = bigger;
            }
            pts[n++] = x;
            pts[n++] = y;
            if (n == 2) box.set(x, y, x, y);
            else box.union(x, y);
            path = null;
        }

        /** A smooth line through the points. */
        Path path() {
            if (path != null) return path;
            Path p = new Path();
            if (n >= 2) {
                p.moveTo(pts[0], pts[1]);
                if (n == 2) {
                    p.lineTo(pts[0] + 0.01f, pts[1] + 0.01f);
                } else if (straight) {
                    for (int i = 2; i < n; i += 2) p.lineTo(pts[i], pts[i + 1]);
                } else {
                    for (int i = 2; i < n; i += 2) {
                        float mx = (pts[i - 2] + pts[i]) / 2f, my = (pts[i - 1] + pts[i + 1]) / 2f;
                        p.quadTo(pts[i - 2], pts[i - 1], mx, my);
                    }
                    p.lineTo(pts[n - 2], pts[n - 1]);
                }
            }
            path = p;
            return p;
        }

        boolean near(float x, float y, float r) {
            float pad = r + width / 2f;
            if (x < box.left - pad || x > box.right + pad || y < box.top - pad || y > box.bottom + pad) {
                return false;
            }
            if (n == 2) return Math.hypot(x - pts[0], y - pts[1]) <= pad;
            for (int i = 2; i < n; i += 2) {
                if (segDist(x, y, pts[i - 2], pts[i - 1], pts[i], pts[i + 1]) <= pad) return true;
            }
            return false;
        }

        private static float segDist(float px, float py, float ax, float ay, float bx, float by) {
            float dx = bx - ax, dy = by - ay;
            float len2 = dx * dx + dy * dy;
            float t = len2 == 0 ? 0 : ((px - ax) * dx + (py - ay) * dy) / len2;
            t = Math.max(0, Math.min(1, t));
            return (float) Math.hypot(px - (ax + t * dx), py - (ay + t * dy));
        }
    }

    /**
     * A pipe or duct drawn on site, point by point, with its size, tag and note.
     * Points are in page units.
     */
    static final class Run extends Item {
        static final int PIPE = 0, DUCT = 1;
        int kind, sys;
        String size = "", tag = "", note = "";
        /**
         * What a laid route says this run carries (lk: 0 nothing, 1 kW of indoor units, 2 WSFU,
         * 3 DFU, 4 L/s of air, 5 units). For Calculations.
         */
        float load;
        int lk;
        /** Line thickness (pipe) or body width (duct), and label text height, in page units. */
        float w, th;
        /** A flexible duct: drawn as a smooth, corrugated curve through its points. */
        boolean flex;
        /**
         * A flexible's direction (degrees) leaving its start / arriving at its end, when it is
         * joined straight on to a rigid duct there; NaN = free.
         */
        float t0 = Float.NaN, t1 = Float.NaN;
        float[] pts = new float[16];
        int n; // floats used

        int points() {
            return n / 2;
        }

        void add(float x, float y) {
            if (n + 2 > pts.length) pts = java.util.Arrays.copyOf(pts, pts.length * 2);
            pts[n++] = x;
            pts[n++] = y;
        }

        void removeLast() {
            if (n >= 2) n -= 2;
        }

        void offset(float dx, float dy) {
            for (int i = 0; i + 1 < n; i += 2) {
                pts[i] += dx;
                pts[i + 1] += dy;
            }
        }

        float lengthPage() {
            float l = 0;
            for (int i = 2; i + 1 < n; i += 2) l += (float) Math.hypot(pts[i] - pts[i - 2], pts[i + 1] - pts[i - 1]);
            return l;
        }

        /** A colour chosen for just this one (0 = its system's colour). */
        int col;

        int color() {
            if (col != 0) return col;
            return kind == DUCT ? Mep.DUCT_COLOR[clampSys()] : Mep.PIPE_COLOR[clampSys()];
        }

        int clampSys() {
            int max = kind == DUCT ? Mep.DUCT_NAMES.length : Mep.PIPE_NAMES.length;
            return Math.max(0, Math.min(max - 1, sys));
        }

        /** What is written along it, e.g. "P-12  CW \u00D825". */
        String label() {
            String abbr = kind == DUCT ? Mep.DUCT_ABBR[clampSys()] : Mep.PIPE_ABBR[clampSys()];
            StringBuilder sb = new StringBuilder();
            if (!tag.trim().isEmpty()) sb.append(tag.trim()).append("  ");
            sb.append(abbr);
            if (!size.trim().isEmpty()) sb.append(' ').append(size.trim());
            return sb.toString();
        }

        /** How far a flexible duct's curve can swing off the straight line between its points. */
        float flexBow() {
            return w * 1.3f;
        }

        String describe() {
            return kind == DUCT ? Mep.DUCT_NAMES[clampSys()] + (flex ? " flexible duct" : " duct")
                    : Mep.PIPE_NAMES[clampSys()] + " pipe";
        }

        boolean near(float x, float y, float r) {
            float pad = r + w / 2f + (flex ? flexBow() : 0);
            for (int i = 2; i + 1 < n; i += 2) {
                float ax = pts[i - 2], ay = pts[i - 1], bx = pts[i], by = pts[i + 1];
                float dx = bx - ax, dy = by - ay;
                float len2 = dx * dx + dy * dy;
                float t = len2 == 0 ? 0 : ((x - ax) * dx + (y - ay) * dy) / len2;
                t = Math.max(0, Math.min(1, t));
                if (Math.hypot(x - (ax + t * dx), y - (ay + t * dy)) <= pad) return true;
            }
            return false;
        }
    }

    /** A dimension between two points; shows the real length once the page has a scale. */
    static final class Dim extends Item {
        float x1, y1, x2, y2;
        /** Text height, page units. */
        float th;
        int color = 0xFF1565C0;
        /** Typed text instead of the measured length ("" = measured). */
        /** A width dimension's line carried on out of the pipe: > 0 past its 2nd end, < 0 past its 1st (page units). */
        float lead;
        String text = "";
        /** Line ends: 0 slanted ticks, 1 arrows, 2 dots. */
        int head;
        /**
         * How far the dimension line sits off the measured points, sideways (page units);
         * the sign picks the side. 0 = drawn right on the points.
         */
        float off;

        /** Unit vector sideways from the measured line (the +off side). */
        float[] normal() {
            float len = lengthPage();
            if (len == 0) return new float[]{0, -1};
            return new float[]{-(y2 - y1) / len, (x2 - x1) / len};
        }

        /** The dimension line itself: {x1, y1, x2, y2}, shifted by off. */
        float[] line() {
            float[] n = normal();
            return new float[]{x1 + n[0] * off, y1 + n[1] * off, x2 + n[0] * off, y2 + n[1] * off};
        }

        float lengthPage() {
            return (float) Math.hypot(x2 - x1, y2 - y1);
        }

        boolean near(float x, float y, float r) {
            float[] L = line();
            float ax = L[0], ay = L[1], dx = L[2] - ax, dy = L[3] - ay, len2 = dx * dx + dy * dy;
            float t = len2 == 0 ? 0 : Math.max(0, Math.min(1, ((x - ax) * dx + (y - ay) * dy) / len2));
            return Math.hypot(x - (ax + t * dx), y - (ay + t * dy)) <= r + th;
        }

        void offset(float dx, float dy) {
            x1 += dx;
            y1 += dy;
            x2 += dx;
            y2 += dy;
        }
    }

    // ---- drawing scale, per page: real millimetres per page unit (0 = not set) ----

    private final SparseArray<Float> scales = new SparseArray<>();

    float scaleOf(int page) {
        Float v = scales.get(page);
        return v == null ? 0 : v;
    }

    void setScale(int page, float mmPerUnit) {
        if (mmPerUnit > 0) scales.put(page, mmPerUnit);
        else scales.remove(page);
    }

    boolean hasScales() {
        return scales.size() > 0;
    }

    /** "4250" (mm) or "4.25 m". */
    static String fmtLen(float mm, boolean metres) {
        if (metres) {
            return String.format(java.util.Locale.ROOT, mm >= 10000 ? "%.1f m" : "%.2f m", mm / 1000f);
        }
        return String.valueOf(Math.round(mm));
    }

    /**
     * An elbow where two pipes (or ducts) meet at 90 or 45 degrees: a bend of radius r around
     * (cx, cy), starting at angle a1 (degrees) and turning sw degrees.
     */
    static final class Fit extends Item {
        static final int ELBOW = 0, TEE = 1, TAKEOFF = 2, REDUCER = 3, CROSS = 4;
        /** ELBOW (a bend), TEE (pipe branch: tee at 90, lateral/wye at 45) or TAKEOFF (duct branch shoe). */
        int type;
        int kind, sys, deg;
        String size = "", tag = "", note = "";
        /**
         * Elbow: bend of radius r around (cx, cy) from angle a1 turning sw degrees.
         * Tee / take-off: (cx, cy) is the joint, a1 the branch direction, sw the main's direction
         * (degrees); w the branch width and mw the main's width.
         */
        float w, th, cx, cy, r, a1, sw, mw;
        /** Take-off turned to face the other way along the main. */
        boolean flip;

        /** A colour chosen for just this one (0 = its system's colour). */
        int col;

        int color() {
            if (col != 0) return col;
            return kind == Run.DUCT ? Mep.DUCT_COLOR[clampSys()] : Mep.PIPE_COLOR[clampSys()];
        }

        int clampSys() {
            int max = kind == Run.DUCT ? Mep.DUCT_NAMES.length : Mep.PIPE_NAMES.length;
            return Math.max(0, Math.min(max - 1, sys));
        }

        String describe() {
            String sysName = kind == Run.DUCT ? Mep.DUCT_NAMES[clampSys()] + " duct"
                    : Mep.PIPE_NAMES[clampSys()];
            if (type == CROSS) return "Cross \u2013 " + sysName;
            if (type == TEE) return (deg == 90 ? "Tee" : deg + "\u00B0 lateral (wye)") + " \u2013 " + sysName;
            if (type == REDUCER) return "Reducer \u2013 " + sysName;
            if (type == TAKEOFF) return (deg == 90 ? "Take-off (shoe)" : deg + "\u00B0 take-off") + " \u2013 " + sysName;
            return "Elbow " + deg + "\u00B0 \u2013 " + sysName;
        }

        boolean near(float x, float y, float tol) {
            if (type != ELBOW) {
                float reach = type == TAKEOFF ? mw / 2 + w : type == REDUCER ? Math.max(r / 2, w / 2) : r * 1.5f;
                return Math.hypot(x - cx, y - cy) <= tol + reach;
            }
            float d = (float) Math.abs(Math.hypot(x - cx, y - cy) - r);
            if (d > tol + (kind == Run.DUCT ? w / 2 : w)) return false;
            float ang = (float) Math.toDegrees(Math.atan2(y - cy, x - cx));
            float rel = (((ang - a1) % 360f) + 360f) % 360f;
            return sw >= 0 ? rel <= sw + 5 : (360f - rel) <= -sw + 5 || rel < 5;
        }
    }

    /** True for site items (pipes, ducts, fixtures, equipment) that carry a written note. */
    static boolean hasNote(Item it) {
        if (it instanceof Run) return !((Run) it).note.trim().isEmpty();
        if (it instanceof Fit) return !((Fit) it).note.trim().isEmpty();
        if (it instanceof Stamp && ((Stamp) it).kind == Stamp.SYM) return !((Stamp) it).note.trim().isEmpty();
        return false;
    }

    static boolean isSite(Item it) {
        return it instanceof Run || it instanceof Fit
                || (it instanceof Stamp && ((Stamp) it).kind == Stamp.SYM);
    }

    /** How many noted site items come before this page (so note numbers run through the file). */
    int notesBefore(int page) {
        int c = 0;
        for (int i = 0; i < pages.size(); i++) {
            if (pages.keyAt(i) >= page) break;
            for (Item it : pages.valueAt(i)) if (hasNote(it)) c++;
        }
        return c;
    }

    /** Every site item in order: each entry is {page, item, note number or 0}. */
    ArrayList<Object[]> siteItems() {
        ArrayList<Object[]> out = new ArrayList<>();
        int num = 0;
        for (int i = 0; i < pages.size(); i++) {
            for (Item it : pages.valueAt(i)) {
                if (!isSite(it)) continue;
                out.add(new Object[]{pages.keyAt(i), it, hasNote(it) ? ++num : 0});
            }
        }
        return out;
    }

    /** Which page an item is on, or -1. */
    int pageOf(Item it) {
        for (int i = 0; i < pages.size(); i++) if (pages.valueAt(i).contains(it)) return pages.keyAt(i);
        return -1;
    }

    static final class Stamp extends Item {
        static final int SIG = 0, TEXT = 1, TICK = 2, RECT = 3, OVAL = 4, SYM = 5, ROOM = 6;
        /**
         * A room (Design): sym = its type (see Design.TYPES), text = its name. Ceiling height in m,
         * people (-1 = from its type), W/m² (0 = from its type), fixtures (see Design.FIX; null = from its type).
         */
        float rh = 3f;
        int ppl = -1;
        float qo;
        int[] fix;
        /** Room envelope: facing (-1 none, 0..7 = N, NE \u2026 NW), external wall length (m), glass (m\u00B2), roof above. */
        int face = -1;
        float extW, glass;
        boolean roof;
        /**
         * A room of any shape: its outline as x, y pairs from 0 to 1 across its rect (so moving and
         * stretching the rect carries it), and where its label sits (same 0..1). null = the rect itself.
         */
        float[] poly;
        float pcx = Float.NaN, pcy = Float.NaN;
        /** Made by itself when walls closed it, and not edited since (its shape follows the walls). */
        boolean auto;
        /** Its groups: one for AC, one for water supply, one for drainage ("" = none). */
        String gAc = "", gWs = "", gDr = "";
        /** For SYM: which fixture or piece of equipment (see Mep), and what is written on it. */
        int sym;
        String tag = "", size = "", note = "";
        /** For SYM: label text height in page units. */
        float th;
        int kind;
        String text = "";
        int color = 0xFFE53935;
        boolean boxed = true;
        /** 0 sans, 1 serif, 2 typewriter, 3 handwriting. */
        int font;
        /** 0 none, 1 green check, 2 red check, 3 red cross. On TEXT it sits beside the text. */
        int tick;
        /** Rotation in degrees, clockwise, around the middle of rect. */
        float rot;
        /** For a date: which format (see the Date panel) and the day it shows; -1 if not a date. */
        int dfmt = -1;
        long when;
        /** Line thickness of a rectangle or oval, in page units; 0 means the old automatic size. */
        float lw;
        /** Air terminals: 1 = air flows the other way from the symbol's usual (in instead of out). */
        int flow;
        /** A rectangle drawn as a revision cloud. */
        boolean cloud;
        /** A note with an arrow: where the arrow points (page units); NaN = no arrow. */
        float lx = Float.NaN, ly = Float.NaN;

        /** The line thickness a rectangle or oval is drawn with. */
        float shapeWidth() {
            if (lw > 0) return lw;
            return Math.max(1.2f, Math.min(rect.width(), rect.height()) * 0.05f);
        }
        final RectF rect = new RectF();
    }

    /** Draws a text or tick stamp in its own units; the caller scales it to the stamp's box. */
    static final class StampArt {
        private static final float TS = 100f, LH = 118f, BW = 8f, TICKW = 104f, GAP = 26f;
        static final int GREEN = 0xFF2E9E3F, RED = 0xFFE53935;
        private static final Typeface[] FACES = {
                Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD),
                Typeface.create(Typeface.SERIF, Typeface.BOLD),
                Typeface.create(Typeface.MONOSPACE, Typeface.BOLD),
                Typeface.create("cursive", Typeface.NORMAL)};
        private static final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        private static final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);

        static {
            text.setTextSize(TS);
            text.setTextAlign(Paint.Align.CENTER);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeCap(Paint.Cap.ROUND);
            line.setStrokeJoin(Paint.Join.ROUND);
        }

        private StampArt() {}

        private static float pad(Stamp s) {
            return s.boxed ? 36f : 8f;
        }

        static Typeface face(int font) {
            return FACES[Math.max(0, Math.min(FACES.length - 1, font))];
        }

        /** Natural width and height of a stamp. */
        static synchronized float[] natural(Stamp s) {
            if (s.kind == Stamp.TICK) {
                return s.boxed ? new float[]{150f, 150f} : new float[]{120f, 120f};
            }
            text.setTypeface(face(s.font));
            String[] lines = s.text.split("\n", -1);
            float tw = 40f;
            for (String l : lines) tw = Math.max(tw, text.measureText(l));
            float pad = pad(s);
            float w = tw + 2 * pad + (s.boxed ? 20f : 0f) + (s.tick != 0 ? GAP + TICKW : 0f);
            float h = 2 * pad + (lines.length - 1) * LH + TS;
            if (s.tick != 0) h = Math.max(h, 2 * pad + TICKW);
            return new float[]{w, h};
        }

        static synchronized void draw(Canvas c, Stamp s) {
            if (s.kind == Stamp.TICK) {
                if (s.boxed) {
                    line.setColor(s.tick == 1 ? GREEN : RED);
                    line.setStrokeWidth(10f);
                    c.drawRect(5f, 5f, 145f, 145f, line);
                    tick(c, s.tick, 31f, 31f, 88f);
                } else {
                    tick(c, s.tick, 10f, 10f, 100f);
                }
                return;
            }
            float[] nat = natural(s); // also sets the typeface
            float pad = pad(s);
            String[] lines = s.text.split("\n", -1);
            float tickPart = s.tick != 0 ? GAP + TICKW : 0f;
            float textH = (lines.length - 1) * LH + TS;
            float top = (nat[1] - textH) / 2f;
            text.setColor(s.color);
            for (int i = 0; i < lines.length; i++) {
                Mep.crispText(c, lines[i], (nat[0] - tickPart) / 2f, top + TS * 0.84f + i * LH, text);
            }
            if (s.tick != 0) {
                tick(c, s.tick, nat[0] - pad - TICKW, (nat[1] - TICKW) / 2f, TICKW);
            }
            if (s.boxed) {
                line.setColor(s.color);
                line.setStrokeWidth(BW);
                c.drawRoundRect(BW / 2f, BW / 2f, nat[0] - BW / 2f, nat[1] - BW / 2f, 20f, 20f, line);
            }
        }

        private static void tick(Canvas c, int code, float x, float y, float size) {
            line.setColor(code == 1 ? GREEN : RED);
            line.setStrokeWidth(size * 0.15f);
            Path p = new Path();
            if (code == 3) {
                p.moveTo(x + size * 0.16f, y + size * 0.16f);
                p.lineTo(x + size * 0.84f, y + size * 0.84f);
                p.moveTo(x + size * 0.84f, y + size * 0.16f);
                p.lineTo(x + size * 0.16f, y + size * 0.84f);
            } else {
                p.moveTo(x + size * 0.10f, y + size * 0.56f);
                p.lineTo(x + size * 0.38f, y + size * 0.84f);
                p.lineTo(x + size * 0.90f, y + size * 0.18f);
            }
            c.drawPath(p, line);
        }
    }

    private static final class Op {
        final int page;
        final Item item;
        final boolean add;
        /** For a change to several items at once: those items (item is then null). */
        java.util.List<Item> group;
        /** A move of the group by (dx, dy) rather than adding / removing it. */
        boolean move;
        /** A swap: the group goes and this one comes (e.g. pipes merged into one). */
        Item swapIn;
        /** Several changes made as one step (e.g. a whole route laid at once). */
        java.util.List<Op> batch;
        /** A pipe / duct whose points changed (stretched along with one moved next to it). */
        Run shaped;
        float[] before, after;
        /** A dimension whose ends changed (with a pipe stretched under it). */
        Dim dim;
        /** A take-off turned the other way. */
        Fit flipped;
        float dx, dy;

        Op(int page, Item item, boolean add) {
            this.page = page;
            this.item = item;
            this.add = add;
        }

        /** Does (or, with back, undoes) this change. */
        void apply(Marks m, boolean back) {
            if (flipped != null) {
                flipped.flip = !flipped.flip;
                return;
            }
            if (dim != null) {
                float[] p = back ? before : after;
                dim.x1 = p[0];
                dim.y1 = p[1];
                dim.x2 = p[2];
                dim.y2 = p[3];
                return;
            }
            if (shaped != null) {
                float[] p = back ? before : after;
                if (shaped.pts.length < p.length) shaped.pts = new float[p.length];
                System.arraycopy(p, 0, shaped.pts, 0, p.length);
                shaped.n = p.length;
                return;
            }
            if (batch != null) {
                if (back) for (int i = batch.size() - 1; i >= 0; i--) batch.get(i).apply(m, true);
                else for (Op o : batch) o.apply(m, false);
                return;
            }
            if (swapIn != null) {
                ArrayList<Item> l = m.list(page);
                if (back) {
                    l.remove(swapIn);
                    l.addAll(group);
                } else {
                    l.removeAll(group);
                    l.add(swapIn);
                }
                return;
            }
            if (move) {
                float sx = back ? -dx : dx, sy = back ? -dy : dy;
                for (Item it : group) offset(it, sx, sy);
                return;
            }
            boolean adding = back != add;
            ArrayList<Item> l = m.list(page);
            if (group != null) {
                if (adding) l.addAll(group);
                else l.removeAll(group);
            } else if (adding) l.add(item);
            else l.remove(item);
        }
    }

    /** Where the undo list stands now (see squash). */
    int undoMark() {
        return undo.size();
    }

    /** Everything done since that mark becomes one undo step. */
    void squash(int from) {
        if (from < 0 || undo.size() - from < 2) return;
        ArrayList<Op> b = new ArrayList<>(undo.subList(from, undo.size()));
        undo.subList(from, undo.size()).clear();
        Op o = new Op(b.get(0).page, null, true);
        o.batch = b;
        undo.add(o);
    }

    /** These items replaced by one new one, as one undo step. */
    void replace(int page, java.util.List<Item> old, Item nw) {
        ArrayList<Item> gone = new ArrayList<>();
        for (Item it : old) if (list(page).contains(it)) gone.add(it);
        list(page).removeAll(gone);
        list(page).add(nw);
        Op o = new Op(page, null, true);
        o.group = gone;
        o.swapIn = nw;
        undo.add(o);
        redo.clear();
    }

    /** Several items taken off a page as one undo step. */
    void removeAll(int page, java.util.List<Item> its) {
        ArrayList<Item> gone = new ArrayList<>();
        for (Item it : its) if (list(page).contains(it)) gone.add(it);
        if (gone.isEmpty()) return;
        list(page).removeAll(gone);
        Op o = new Op(page, null, false);
        o.group = gone;
        undo.add(o);
        redo.clear();
    }

    /** A dimension whose ends just changed from before {x1, y1, x2, y2}. */
    /** Turns a take-off to face the other way (one undo step). */
    void flipFit(int page, Fit f) {
        f.flip = !f.flip;
        Op o = new Op(page, null, true);
        o.flipped = f;
        undo.add(o);
        redo.clear();
    }

    void dimChanged(int page, Dim d, float[] before) {
        Op o = new Op(page, null, true);
        o.dim = d;
        o.before = before;
        o.after = new float[]{d.x1, d.y1, d.x2, d.y2};
        undo.add(o);
        redo.clear();
    }

    /** A run whose points were just changed from before (its n points) to what it has now. */
    void reshaped(int page, Run r, float[] before) {
        Op o = new Op(page, null, true);
        o.shaped = r;
        o.before = before;
        o.after = java.util.Arrays.copyOf(r.pts, r.n);
        undo.add(o);
        redo.clear();
    }

    /** Several items that were just moved together by (dx, dy): one undo step. */
    void moved(int page, java.util.List<Item> its, float dx, float dy) {
        if (its.isEmpty() || (dx == 0 && dy == 0)) return;
        Op o = new Op(page, null, true);
        o.group = new ArrayList<>(its);
        o.move = true;
        o.dx = dx;
        o.dy = dy;
        undo.add(o);
        redo.clear();
    }

    /** Shifts any item by (dx, dy) page units. */
    static void offset(Item it, float dx, float dy) {
        if (it instanceof Stroke) {
            Stroke s = (Stroke) it;
            for (int i = 0; i + 1 < s.n; i += 2) {
                s.pts[i] += dx;
                s.pts[i + 1] += dy;
            }
            s.box.offset(dx, dy);
            s.path = null;
        } else if (it instanceof Run) {
            ((Run) it).offset(dx, dy);
        } else if (it instanceof Dim) {
            Dim d = (Dim) it;
            d.x1 += dx;
            d.x2 += dx;
            d.y1 += dy;
            d.y2 += dy;
        } else if (it instanceof Fit) {
            ((Fit) it).cx += dx;
            ((Fit) it).cy += dy;
        } else if (it instanceof Stamp) {
            Stamp s = (Stamp) it;
            s.rect.offset(dx, dy);
            if (!Float.isNaN(s.lx)) {
                s.lx += dx;
                s.ly += dy;
            }
        }
    }

    /** The area an item covers on the page (page units), for box selection. */
    static RectF bounds(Item it) {
        RectF r = new RectF();
        if (it instanceof Stroke) {
            Stroke s = (Stroke) it;
            r.set(s.box);
            r.inset(-s.width / 2, -s.width / 2);
        } else if (it instanceof Run) {
            Run u = (Run) it;
            if (u.n < 2) return r;
            r.set(u.pts[0], u.pts[1], u.pts[0], u.pts[1]);
            for (int i = 2; i + 1 < u.n; i += 2) r.union(u.pts[i], u.pts[i + 1]);
            r.inset(-u.w / 2, -u.w / 2);
        } else if (it instanceof Dim) {
            Dim d = (Dim) it;
            float[] L = d.line();
            r.set(Math.min(d.x1, d.x2), Math.min(d.y1, d.y2), Math.max(d.x1, d.x2), Math.max(d.y1, d.y2));
            r.union(L[0], L[1]);
            r.union(L[2], L[3]);
        } else if (it instanceof Fit) {
            Fit f = (Fit) it;
            float e = f.type == Fit.TAKEOFF ? f.mw / 2 + f.w * 1.3f
                    : f.type == Fit.REDUCER ? Math.max(f.r / 2, f.w / 2) : f.type == Fit.TEE || f.type == Fit.CROSS ? f.r * 1.3f : f.r + f.w;
            r.set(f.cx - e, f.cy - e, f.cx + e, f.cy + e);
        } else if (it instanceof Stamp) {
            Stamp s = (Stamp) it;
            r.set(s.rect);
            if (s.rot != 0) {
                android.graphics.Matrix m = new android.graphics.Matrix();
                m.setRotate(s.rot, s.rect.centerX(), s.rect.centerY());
                m.mapRect(r);
            }
        }
        return r;
    }

    /** Which family an item belongs to, for "select similar". */
    static String groupKey(Item it) {
        if (it instanceof Run) return "run" + ((Run) it).kind + ":" + ((Run) it).clampSys();
        if (it instanceof Fit) {
            Fit f = (Fit) it;
            return "fit" + f.type + ":" + f.kind + ":" + f.deg + ":" + f.clampSys();
        }
        if (it instanceof Dim) return "dim";
        if (it instanceof Stroke) return ((Stroke) it).hi ? "marker" : "pen";
        if (it instanceof Stamp) {
            Stamp s = (Stamp) it;
            if (s.kind == Stamp.SYM) return "sym" + s.sym;
            if (s.kind == Stamp.ROOM) return "room" + s.sym;
            if (s.kind == Stamp.TEXT && s.dfmt >= 0) return "date";
            return "stamp" + s.kind;
        }
        return "?";
    }

    /** A short name for that family, e.g. "Cold water pipe" or "WC". */
    static String groupName(Item it) {
        if (it instanceof Run) return ((Run) it).describe();
        if (it instanceof Fit) {
            String d = ((Fit) it).describe();
            return d.replace(" \u2013 ", " \u00B7 ");
        }
        if (it instanceof Dim) return "Dimension";
        if (it instanceof Stroke) return ((Stroke) it).hi ? "Marker" : "Pen line";
        if (it instanceof Stamp) {
            Stamp s = (Stamp) it;
            switch (s.kind) {
                case Stamp.SYM:
                    return Mep.SYM_NAMES[Math.max(0, Math.min(Mep.SYM_NAMES.length - 1, s.sym))];
                case Stamp.SIG:
                    return "Signature";
                case Stamp.TICK:
                    return "Tick";
                case Stamp.RECT:
                    return "Rectangle";
                case Stamp.OVAL:
                    return "Oval";
                case Stamp.ROOM:
                    return "Room \u00B7 " + Design.typeName(s.sym);
                default:
                    return s.dfmt >= 0 ? "Date" : "Text";
            }
        }
        return "Item";
    }

    private final SparseArray<ArrayList<Item>> pages = new SparseArray<>();
    /** Size of each visited page as shown on screen, in points. */
    private final SparseArray<float[]> sizes = new SparseArray<>();
    private final ArrayList<Op> undo = new ArrayList<>();
    private final ArrayList<Op> redo = new ArrayList<>();

    ArrayList<Item> list(int page) {
        ArrayList<Item> l = pages.get(page);
        if (l == null) {
            l = new ArrayList<>();
            pages.put(page, l);
        }
        return l;
    }

    void setSize(int page, float w, float h) {
        sizes.put(page, new float[]{w, h});
    }

    float[] size(int page) {
        return sizes.get(page);
    }

    void add(int page, Item it) {
        list(page).add(it);
        undo.add(new Op(page, it, true));
        redo.clear();
    }

    void remove(int page, Item it) {
        if (list(page).remove(it)) {
            undo.add(new Op(page, it, false));
            redo.clear();
        }
    }

    boolean canUndo() {
        return !undo.isEmpty();
    }

    boolean canRedo() {
        return !redo.isEmpty();
    }

    /** Returns the page that changed, or -1. */
    int undo() {
        if (undo.isEmpty()) return -1;
        Op o = undo.remove(undo.size() - 1);
        o.apply(this, true);
        redo.add(o);
        return o.page;
    }

    int redo() {
        if (redo.isEmpty()) return -1;
        Op o = redo.remove(redo.size() - 1);
        o.apply(this, false);
        undo.add(o);
        return o.page;
    }

    boolean isEmpty() {
        for (int i = 0; i < pages.size(); i++) if (!pages.valueAt(i).isEmpty()) return false;
        return true;
    }

    void clear() {
        pages.clear();
        undo.clear();
        redo.clear();
    }

    /** Page numbers that have something on them. */
    ArrayList<Integer> usedPages() {
        ArrayList<Integer> out = new ArrayList<>();
        for (int i = 0; i < pages.size(); i++) {
            if (!pages.valueAt(i).isEmpty()) out.add(pages.keyAt(i));
        }
        return out;
    }

    // ---- keeping unsaved marks between sessions ----

    String toJson() throws Exception {
        JSONArray all = new JSONArray();
        for (int i = 0; i < pages.size(); i++) {
            ArrayList<Item> l = pages.valueAt(i);
            if (l.isEmpty()) continue;
            int page = pages.keyAt(i);
            JSONObject po = new JSONObject();
            po.put("page", page);
            if (scaleOf(page) > 0) po.put("mm", scaleOf(page));
            float[] sz = sizes.get(page);
            if (sz != null) {
                po.put("w", sz[0]);
                po.put("h", sz[1]);
            }
            JSONArray items = new JSONArray();
            for (Item it : l) {
                JSONObject o = new JSONObject();
                if (it instanceof Stroke) {
                    Stroke s = (Stroke) it;
                    o.put("k", "stroke");
                    o.put("c", s.color);
                    o.put("w", s.width);
                    o.put("hi", s.hi);
                    if (s.straight) o.put("st", true);
                    if (s.wall) o.put("wl", true);
                    JSONArray p = new JSONArray();
                    for (int j = 0; j < s.n; j++) p.put(Math.round(s.pts[j] * 100f) / 100.0);
                    o.put("p", p);
                } else if (it instanceof Dim) {
                    Dim d = (Dim) it;
                    o.put("k", "dim");
                    o.put("x1", d.x1);
                    o.put("y1", d.y1);
                    o.put("x2", d.x2);
                    o.put("y2", d.y2);
                    o.put("th", d.th);
                    o.put("c", d.color);
                    o.put("t", d.text);
                    o.put("hd", d.head);
                    if (d.off != 0) o.put("of", d.off);
                    if (d.lead != 0) o.put("ld", d.lead);
                } else if (it instanceof Run) {
                    Run r = (Run) it;
                    o.put("k", "run");
                    o.put("rk", r.kind);
                    o.put("sys", r.sys);
                    o.put("sz", r.size);
                    o.put("tg", r.tag);
                    o.put("nt", r.note);
                    o.put("w", r.w);
                    o.put("th", r.th);
                    if (r.flex) o.put("fx", true);
                    if (r.col != 0) o.put("co", r.col);
                    if (r.lk != 0) {
                        o.put("lk", r.lk);
                        o.put("lq", r.load);
                    }
                    if (!Float.isNaN(r.t0)) o.put("a0", r.t0);
                    if (!Float.isNaN(r.t1)) o.put("a1", r.t1);
                    JSONArray p = new JSONArray();
                    for (int j = 0; j < r.n; j++) p.put(Math.round(r.pts[j] * 100f) / 100.0);
                    o.put("p", p);
                } else if (it instanceof Fit) {
                    Fit f = (Fit) it;
                    o.put("k", "fit");
                    o.put("ft", f.type);
                    if (f.col != 0) o.put("co", f.col);
                    o.put("mw", f.mw);
                    if (f.flip) o.put("fp", true);
                    o.put("fk", f.kind);
                    o.put("sys", f.sys);
                    o.put("deg", f.deg);
                    o.put("sz", f.size);
                    o.put("tg", f.tag);
                    o.put("nt", f.note);
                    o.put("w", f.w);
                    o.put("th", f.th);
                    o.put("cx", f.cx);
                    o.put("cy", f.cy);
                    o.put("r", f.r);
                    o.put("a1", f.a1);
                    o.put("sw", f.sw);
                } else {
                    Stamp s = (Stamp) it;
                    o.put("k", s.kind == Stamp.SIG ? "sig" : s.kind == Stamp.TICK ? "tick"
                            : s.kind == Stamp.RECT ? "rect" : s.kind == Stamp.OVAL ? "oval"
                            : s.kind == Stamp.SYM ? "sym" : s.kind == Stamp.ROOM ? "room" : "text");
                    if (s.kind == Stamp.ROOM) {
                        o.put("sym", s.sym);
                        o.put("nt", s.note);
                        o.put("th", s.th);
                        o.put("rh", s.rh);
                        o.put("pp", s.ppl);
                        o.put("qo", s.qo);
                        o.put("fc", s.face);
                        o.put("ew", s.extW);
                        o.put("gl", s.glass);
                        o.put("rf", s.roof);
                        if (s.auto) o.put("au", true);
                        if (!s.gAc.isEmpty()) o.put("ga", s.gAc);
                        if (!s.gWs.isEmpty()) o.put("gw", s.gWs);
                        if (!s.gDr.isEmpty()) o.put("gd", s.gDr);
                        if (s.poly != null) {
                            JSONArray pg = new JSONArray();
                            for (float v : s.poly) pg.put((double) v);
                            o.put("pg", pg);
                            o.put("pcx", (double) s.pcx);
                            o.put("pcy", (double) s.pcy);
                        }
                        if (s.fix != null) {
                            JSONArray fx = new JSONArray();
                            for (int v : s.fix) fx.put(v);
                            o.put("fx", fx);
                        }
                    }
                    if (s.kind == Stamp.SYM) {
                        o.put("sym", s.sym);
                        o.put("tg", s.tag);
                        o.put("sz", s.size);
                        o.put("nt", s.note);
                        o.put("th", s.th);
                    }
                    o.put("t", s.text);
                    o.put("c", s.color);
                    o.put("b", s.boxed);
                    o.put("f", s.font);
                    o.put("tk", s.tick);
                    if (s.rot != 0) o.put("ro", s.rot);
                    if (s.dfmt >= 0) {
                        o.put("df", s.dfmt);
                        o.put("wh", s.when);
                    }
                    if (s.flow != 0) o.put("fw", s.flow);
                    if (s.cloud) o.put("cl", true);
                    if (!Float.isNaN(s.lx)) {
                        o.put("lx", s.lx);
                        o.put("ly", s.ly);
                    }
                    o.put("lw", s.lw);
                    o.put("l", s.rect.left);
                    o.put("tp", s.rect.top);
                    o.put("r", s.rect.right);
                    o.put("bt", s.rect.bottom);
                }
                items.put(o);
            }
            po.put("items", items);
            all.put(po);
        }
        for (int i = 0; i < scales.size(); i++) {
            int page = scales.keyAt(i);
            if (!list(page).isEmpty()) continue;
            JSONObject po = new JSONObject();
            po.put("page", page);
            po.put("mm", scales.valueAt(i));
            po.put("items", new JSONArray());
            all.put(po);
        }
        return all.toString();
    }

    void fromJson(String json) throws Exception {
        clear();
        scales.clear();
        JSONArray all = new JSONArray(json);
        for (int i = 0; i < all.length(); i++) {
            JSONObject po = all.getJSONObject(i);
            int page = po.getInt("page");
            if (po.has("mm")) setScale(page, (float) po.getDouble("mm"));
            if (po.has("w")) setSize(page, (float) po.getDouble("w"), (float) po.getDouble("h"));
            JSONArray items = po.getJSONArray("items");
            ArrayList<Item> l = list(page);
            for (int j = 0; j < items.length(); j++) {
                JSONObject o = items.getJSONObject(j);
                String k = o.getString("k");
                if (k.equals("stroke")) {
                    Stroke s = new Stroke();
                    s.color = o.getInt("c");
                    s.width = (float) o.getDouble("w");
                    s.hi = o.optBoolean("hi", false);
                    s.straight = o.optBoolean("st", false);
                    s.wall = o.optBoolean("wl", false);
                    JSONArray p = o.getJSONArray("p");
                    for (int q = 0; q + 1 < p.length(); q += 2) {
                        s.add((float) p.getDouble(q), (float) p.getDouble(q + 1));
                    }
                    if (s.n >= 2) l.add(s);
                } else if (k.equals("fit")) {
                    Fit f = new Fit();
                    f.type = o.optInt("ft", Fit.ELBOW);
                    f.col = o.optInt("co", 0);
                    f.mw = (float) o.optDouble("mw", 0);
                    f.flip = o.optBoolean("fp", false);
                    f.kind = o.optInt("fk", Run.PIPE);
                    f.sys = o.optInt("sys", 0);
                    f.deg = o.optInt("deg", 90);
                    f.size = o.optString("sz", "");
                    f.tag = o.optString("tg", "");
                    f.note = o.optString("nt", "");
                    f.w = (float) o.optDouble("w", 2);
                    f.th = (float) o.optDouble("th", 8);
                    f.cx = (float) o.getDouble("cx");
                    f.cy = (float) o.getDouble("cy");
                    f.r = (float) o.getDouble("r");
                    f.a1 = (float) o.getDouble("a1");
                    f.sw = (float) o.getDouble("sw");
                    l.add(f);
                } else if (k.equals("dim")) {
                    Dim d = new Dim();
                    d.x1 = (float) o.getDouble("x1");
                    d.y1 = (float) o.getDouble("y1");
                    d.x2 = (float) o.getDouble("x2");
                    d.y2 = (float) o.getDouble("y2");
                    d.th = (float) o.optDouble("th", 8);
                    d.color = o.optInt("c", 0xFF1565C0);
                    d.text = o.optString("t", "");
                    d.head = o.optInt("hd", 0);
                    d.off = (float) o.optDouble("of", 0);
                    d.lead = (float) o.optDouble("ld", 0);
                    l.add(d);
                } else if (k.equals("run")) {
                    Run r = new Run();
                    r.kind = o.optInt("rk", Run.PIPE);
                    r.sys = o.optInt("sys", 0);
                    r.size = o.optString("sz", "");
                    r.tag = o.optString("tg", "");
                    r.note = o.optString("nt", "");
                    r.w = (float) o.optDouble("w", 2);
                    r.th = (float) o.optDouble("th", 8);
                    r.flex = o.optBoolean("fx", false);
                    r.col = o.optInt("co", 0);
                    r.lk = o.optInt("lk", 0);
                    r.load = (float) o.optDouble("lq", 0);
                    if (o.has("a0")) r.t0 = (float) o.optDouble("a0", 0);
                    if (o.has("a1")) r.t1 = (float) o.optDouble("a1", 0);
                    JSONArray p = o.getJSONArray("p");
                    for (int q = 0; q + 1 < p.length(); q += 2) {
                        r.add((float) p.getDouble(q), (float) p.getDouble(q + 1));
                    }
                    if (r.points() >= 2) l.add(r);
                } else {
                    Stamp s = new Stamp();
                    s.kind = k.equals("sig") ? Stamp.SIG : k.equals("tick") ? Stamp.TICK
                            : k.equals("rect") ? Stamp.RECT : k.equals("oval") ? Stamp.OVAL
                            : k.equals("sym") ? Stamp.SYM : k.equals("room") ? Stamp.ROOM : Stamp.TEXT;
                    if (s.kind == Stamp.ROOM) {
                        s.rh = (float) o.optDouble("rh", 3);
                        s.ppl = o.optInt("pp", -1);
                        s.qo = (float) o.optDouble("qo", 0);
                        s.face = o.optInt("fc", -1);
                        s.extW = (float) o.optDouble("ew", 0);
                        s.glass = (float) o.optDouble("gl", 0);
                        s.roof = o.optBoolean("rf", false);
                        s.auto = o.optBoolean("au", false);
                        s.gAc = o.optString("ga", "");
                        s.gWs = o.optString("gw", "");
                        s.gDr = o.optString("gd", "");
                        JSONArray pg = o.optJSONArray("pg");
                        if (pg != null && pg.length() >= 6) {
                            s.poly = new float[pg.length()];
                            for (int q = 0; q < s.poly.length; q++) s.poly[q] = (float) pg.optDouble(q);
                            s.pcx = (float) o.optDouble("pcx", 0.5);
                            s.pcy = (float) o.optDouble("pcy", 0.5);
                        }
                        JSONArray fx = o.optJSONArray("fx");
                        if (fx != null) {
                            s.fix = new int[Design.FIX.length];
                            for (int q = 0; q < Math.min(fx.length(), s.fix.length); q++) s.fix[q] = fx.optInt(q);
                        }
                    }
                    s.sym = o.optInt("sym", 0);
                    s.tag = o.optString("tg", "");
                    s.size = o.optString("sz", "");
                    s.note = o.optString("nt", "");
                    s.th = (float) o.optDouble("th", 8);
                    s.text = o.optString("t", "");
                    s.color = o.optInt("c", 0xFFE53935);
                    s.boxed = o.optBoolean("b", true);
                    s.font = o.optInt("f", 0);
                    s.tick = o.optInt("tk", 0);
                    s.rot = (float) o.optDouble("ro", 0);
                    s.dfmt = o.optInt("df", -1);
                    s.flow = o.optInt("fw", 0);
                    s.cloud = o.optBoolean("cl", false);
                    if (o.has("lx")) {
                        s.lx = (float) o.optDouble("lx", 0);
                        s.ly = (float) o.optDouble("ly", 0);
                    }
                    s.when = o.optLong("wh", 0);
                    s.lw = (float) o.optDouble("lw", 0);
                    s.rect.set((float) o.getDouble("l"), (float) o.getDouble("tp"),
                            (float) o.getDouble("r"), (float) o.getDouble("bt"));
                    l.add(s);
                }
            }
        }
    }
}
