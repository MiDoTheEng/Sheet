package com.sheet.viewer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

/** The viewer: one page at a time, pan/zoom, doodle, signature and stamps, then save. */
public final class ViewerActivity extends Activity implements Renderer.Host, PageView.Host {
    private static final int REQ_SAVE_COPY = 2, REQ_SIG = 3, REQ_CROP = 4;
    private static final int[] COLORS = {0xFFE53935, 0xFF1E88E5, 0xFF43A047, 0xFF000000,
            0xFFFB8C00, 0xFF8E24AA};

    private Uri uri;
    private String name, fileKey;
    private final Marks marks = new Marks();
    private PageView page;
    private Renderer renderer;
    private int pageCount, pageIndex;
    private boolean pendingSig; // place the signature right after it is imported

    private TextView pageLabel, saveBtn, layersBtn, prevBtn, nextBtn, mepBtn, orthoBtn;

    private void styleOrtho() {
        boolean on = Store.ortho(this);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(Ui.dp(this, 16));
        if (on) {
            g.setColor(0xFF1E88E5);
            orthoBtn.setTextColor(0xFFFFFFFF);
        } else {
            g.setStroke(Ui.dp(this, 1.5f), Skin.alpha(Skin.TXT, 0.4f));
            orthoBtn.setTextColor(Ui.DIM);
        }
        orthoBtn.setBackground(g);
        orthoBtn.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), 0);
        orthoBtn.setText(on && Store.ortho45(this) ? "Ortho 45\u00B0" : "Ortho");
    }
    private DxfDoc cad; // set when the file is a CAD drawing
    private LinearLayout runBar;
    private TextView runTitle, runInfo, runDone, autoDimBtn;

    private void styleAutoDim() {
        boolean on = Store.autoDim(this);
        autoDimBtn.setTextColor(on ? Ui.ON : Ui.DIM);
        autoDimBtn.setBackground(on ? Ui.round(Ui.ACCENT, Ui.dp(this, 10)) : null);
    }
    private ToolButton bSelect, bHand, bPen, bHi, bEraser, bSign, bDate, bStamp, bUndo, bRedo, bDim, bScale, bRooms, bWalls;
    /** Opened for Design (rooms, loads, routes) rather than markup. */
    private boolean design;
    /** 0 draw, 1 design, 2 review. */
    private int mode;
    private boolean review;
    private FrameLayout busy;
    private int barPos;
    private boolean barVertical;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Design.loadUnits(this);
        uri = getIntent().getData();
        if (uri == null) {
            finish();
            return;
        }
        name = Ui.displayName(this, uri);
        fileKey = Ui.key(uri);
        mode = getIntent().getIntExtra("mode", getIntent().getBooleanExtra("design", false) ? 1 : 0);
        design = mode == 1;
        review = mode == 2;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        // --- top bar ---
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackgroundColor(Ui.BAR);
        root.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 52)));

        TextView back = Ui.barButton(this, "‹");
        back.setTextSize(26);
        back.setOnClickListener(v -> onBackPressed());
        top.addView(back, new LinearLayout.LayoutParams(Ui.dp(this, 48),
                ViewGroup.LayoutParams.MATCH_PARENT));

        TextView title = Ui.label(this, name, 15, Ui.TEXT);
        title.setTypeface(Ui.BOLD);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        top.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        prevBtn = Ui.barButton(this, "‹");
        prevBtn.setOnClickListener(v -> go(pageIndex - 1));
        top.addView(prevBtn, barLp());
        pageLabel = Ui.barButton(this, "–");
        pageLabel.setTextColor(Ui.DIM);
        pageLabel.setOnClickListener(v -> askPage());
        top.addView(pageLabel, barLp());
        nextBtn = Ui.barButton(this, "›");
        nextBtn.setOnClickListener(v -> go(pageIndex + 1));
        top.addView(nextBtn, barLp());

        // MEP on its own in the top bar: one tap opens the site markup panel.
        // Ortho on its own: straight horizontal / vertical lines only.
        orthoBtn = Ui.barButton(this, "Ortho");
        orthoBtn.setTextSize(13);
        // Off -> Ortho (across / up-down) -> Ortho 45 (also 45-degree runs, for 45 elbows) -> Off
        orthoBtn.setOnClickListener(v -> {
            boolean on = Store.ortho(this), o45 = Store.ortho45(this);
            if (!on) {
                on = true;
                o45 = false;
            } else if (!o45) {
                o45 = true;
            } else {
                on = false;
                o45 = false;
            }
            Store.setOrtho(this, on);
            Store.setOrtho45(this, o45);
            page.ortho = on;
            page.ortho45 = o45;
            styleOrtho();
            Ui.toast(this, !on ? "Ortho off" : o45 ? "Ortho 45\u00B0: across, up/down or at 45\u00B0 (45\u00B0 elbows)"
                    : "Ortho on: lines go only across or up/down");
        });
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 32));
        olp.setMargins(Ui.dp(this, 2), 0, Ui.dp(this, 2), 0);
        top.addView(orthoBtn, olp);

        TextView modeBtn = Ui.barButton(this, MODE_NAMES[mode] + " \u25BE");
        modeBtn.setTextSize(13);
        modeBtn.setTextColor(Ui.ACCENT);
        modeBtn.setOnClickListener(v -> switchMode());
        top.addView(modeBtn, barLp());

        mepBtn = Ui.barButton(this, "MEP");
        mepBtn.setOnClickListener(v -> togglePalette());
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 36));
        mlp.setMargins(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
        top.addView(mepBtn, mlp);
        styleMepBtn(false);

        layersBtn = Ui.barButton(this, "Layers");
        layersBtn.setOnClickListener(v -> layersDialog());
        layersBtn.setVisibility(View.GONE);
        top.addView(layersBtn, barLp());

        saveBtn = Ui.barButton(this, "Save");
        saveBtn.setTextColor(Ui.ACCENT);
        saveBtn.setOnClickListener(v -> askSave());
        top.addView(saveBtn, barLp());

        // On a phone the buttons sit closer together, so Save is never pushed off the edge.
        if (getResources().getConfiguration().screenWidthDp < 600) {
            for (int i = 0; i < top.getChildCount(); i++) {
                View v = top.getChildAt(i);
                if (!(v instanceof TextView) || v == title) continue;
                int q = Ui.dp(this, v == prevBtn || v == nextBtn ? 10 : 8);
                ((TextView) v).setMinWidth(0);
                v.setPadding(q, 0, q, 0);
            }
            back.getLayoutParams().width = Ui.dp(this, 38);
        }

        // --- the page ---
        FrameLayout mid = new FrameLayout(this);
        page = new PageView(this);
        page.setMarks(marks);
        page.setHost(this);
        mid.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        busy = new FrameLayout(this);
        busy.setBackgroundColor(0x99000000);
        busy.setClickable(true);
        ProgressBar pb = new ProgressBar(this);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.gravity = Gravity.CENTER;
        busy.addView(pb, plp);
        busy.setVisibility(View.GONE);
        buildRunBar(mid);
        buildUndoPill(mid);
        buildPalette(mid);
        buildToolPanel(mid);
        mid.addView(busy, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // --- toolbar; its place (bottom / top / left / right) is the user's choice ---
        barPos = Store.barPos(this);
        barVertical = barPos >= 2;
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(barVertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER);
        // No scrolling: every button gets an equal share of the bar.
        bar.setBackgroundColor(Ui.BAR);
        View barWrap = bar;

        LinearLayout midRow = new LinearLayout(this);
        midRow.setOrientation(LinearLayout.HORIZONTAL);
        if (barPos == 2) {
            midRow.addView(barWrap, new LinearLayout.LayoutParams(Ui.dp(this, 68),
                    ViewGroup.LayoutParams.MATCH_PARENT));
        }
        midRow.addView(mid, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        if (barPos == 3) {
            midRow.addView(barWrap, new LinearLayout.LayoutParams(Ui.dp(this, 68),
                    ViewGroup.LayoutParams.MATCH_PARENT));
        }
        if (barPos == 1) {
            root.addView(barWrap, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 64)));
        }
        root.addView(midRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        if (barPos == 0) {
            root.addView(barWrap, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 64)));
        }

        bHand = tool(bar, ToolButton.PAN, "Move", v -> {
            setTool(PageView.HAND);
            hideToolPanel();
        });
        bSelect = tool(bar, ToolButton.SELECT, "Select", v -> {
            if (page.tool == PageView.SELECT) {
                hideToolPanel();
                setTool(PageView.HAND);
            } else {
                setTool(PageView.SELECT);
                selectPanel();
            }
        });
        // Design keeps the markup tools out of the bar (they're one tap away with "Draw").
        LinearLayout mk = bar;
        if (review) {
            mk = new LinearLayout(this);
            tool(bar, ToolButton.COMPARE, "Compare", v -> {
                if ("compare".equals(curPanel)) hideToolPanel();
                else comparePanel();
            });
            tool(bar, ToolButton.CHANGES, "Sizes", v -> {
                if ("sizes".equals(curPanel)) hideToolPanel();
                else sizesPanel();
            });
            tool(bar, ToolButton.CHECK, "Check", v -> {
                if ("check".equals(curPanel)) hideToolPanel();
                else checkPanel();
            });
            tool(bar, ToolButton.COMMENT, "Comments", v -> {
                if ("comments".equals(curPanel)) hideToolPanel();
                else commentsPanel();
            });
        }
        if (design) {
            mk = new LinearLayout(this);
            bWalls = tool(bar, ToolButton.WALL, "Walls", v -> {
                if ("walls".equals(curPanel)) hideToolPanel();
                else wallsPanel();
            });
            bRooms = tool(bar, ToolButton.ROOM, "Rooms", v -> {
                if ("rooms".equals(curPanel)) hideToolPanel();
                else roomsPanel();
            });
            tool(bar, ToolButton.GROUPS, "Groups", v -> {
                if ("groups".equals(curPanel)) hideToolPanel();
                else groupsPanel();
            });
            tool(bar, ToolButton.FIX, "Edit", v -> {
                if ("fix".equals(curPanel)) hideToolPanel();
                else fixPanel();
            });
            tool(bar, ToolButton.LOADS, "Loads", v -> {
                if ("loads".equals(curPanel)) hideToolPanel();
                else loadsPanel();
            });
            tool(bar, ToolButton.ROUTE, "Routes", v -> {
                if ("routes".equals(curPanel)) hideToolPanel();
                else routesPanel();
            });
        }
        bPen = tool(mk, ToolButton.PEN, "Pen", v -> {
            boolean penFamily = page.tool == PageView.PEN || page.tool == PageView.HI
                    || page.tool == PageView.ERASER;
            if (penFamily && "pen".equals(curPanel)) hideToolPanel();
            else {
                if (!penFamily) setTool(lastPenTool);
                penDialog();
            }
        });
        // Marker and eraser now live inside the Pen panel.
        bHi = new ToolButton(this, ToolButton.MARKER, "Marker");
        bEraser = new ToolButton(this, ToolButton.ERASER, "Eraser");
        tool(mk, ToolButton.TEXT, "Text", v -> {
            if ("text".equals(curPanel)) hideToolPanel();
            else textDialog();
        });
        bSign = tool(mk, ToolButton.SIGN, "Sign", v -> {
            if ("sign".equals(curPanel) || "stamp".equals(curPanel)) hideToolPanel();
            else signPanel();
        });
        bDate = tool(mk, ToolButton.DATE, "Date", v -> {
            if ("date".equals(curPanel)) hideToolPanel();
            else dateMenu();
        });
        tool(mk, ToolButton.NOTE, "Notes", v -> {
            if ("note".equals(curPanel)) hideToolPanel();
            else notesMenu();
        });
        tool(mk, ToolButton.TICK, "Tick", v -> {
            if ("tick".equals(curPanel)) hideToolPanel();
            else tickMenu();
        });
        tool(mk, ToolButton.SHAPES, "Shape", v -> {
            if ("shape".equals(curPanel)) hideToolPanel();
            else shapeMenu();
        });
        bScale = tool(bar, ToolButton.SCALE, "Scale", v -> {
            if ("scale".equals(curPanel)) hideToolPanel();
            else scalePanel();
        });
        bDim = tool(bar, ToolButton.DIM, "Dim", v -> {
            if (page.tool == PageView.DIM && "dim".equals(curPanel)) {
                hideToolPanel();
                setTool(PageView.HAND);
            } else {
                setTool(PageView.DIM);
                bDim.setOn(true);
                dimPanel();
            }
        });
        // Undo / redo live in the floating pill at the top of the drawing.
        bUndo = new ToolButton(this, ToolButton.UNDO, "Undo");
        bRedo = new ToolButton(this, ToolButton.REDO, "Redo");
        tool(bar, ToolButton.BARPOS, "Bar", v -> {
            Store.setBarPos(this, (barPos + 1) % 4);
            recreate();
        });

        setContentView(root);
        setTool(PageView.HAND);
        marksChangedUi();

        page.design = design;
        page.designPublic = Store.designPublic(this);
        page.roomType = Store.roomType(this);
        page.penColor = Store.stampColor(this);
        page.dimHead = Store.dimHead(this);
        page.penSeen = Store.penSeen(this);
        Mep.loadColors(this); // the system colours the user picked
        page.ortho = Store.ortho(this);
        page.ortho45 = Store.ortho45(this);
        styleOrtho();
        page.autoDim = Store.autoDim(this);
        styleAutoDim();
        page.dimColor = Store.dimColor(this);
        loadMarks();
        busy.setVisibility(View.VISIBLE); // big drawings take a moment to read
        renderer = new Renderer(this, this, page);
        renderer.open(uri);
    }

    private LinearLayout.LayoutParams barLp() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private ToolButton tool(LinearLayout bar, int kind, String label, View.OnClickListener l) {
        ToolButton t = new ToolButton(this, kind, label);
        t.setOnClickListener(l);
        bar.addView(t, barVertical
                ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
                : new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        return t;
    }

    private void setTool(int t) {
        if (page.drawingRun()) cancelRunMode();
        palSelect(-1);
        page.cancelPlace();
        page.tool = t;
        page.deselect();
        if (t != PageView.SELECT) page.clearPicked();
        if (bSelect != null) bSelect.setOn(t == PageView.SELECT);
        bHand.setOn(t == PageView.HAND);
        bPen.setOn(t == PageView.PEN || t == PageView.HI || t == PageView.ERASER);
        bHi.setOn(t == PageView.HI);
        bEraser.setOn(t == PageView.ERASER);
        if (bDim != null) bDim.setOn(t == PageView.DIM);
        if (bScale != null) bScale.setOn(t == PageView.CAL);
        if (bRooms != null) bRooms.setOn((t == PageView.SHAPE && page.shapeKind == 6) || t == PageView.SPACE);
        if (bWalls != null) bWalls.setOn(t == PageView.WALL);
        if (t != PageView.HAND) page.pointPick = null;
    }

    private void marksChangedUi() {
        if (design) {
            wallsMaybeChanged();
            syncFixtures();
        }
        bUndo.setDim(!marks.canUndo());
        bRedo.setDim(!marks.canRedo());
        if (fUndo != null) {
            fUndo.setAlpha(marks.canUndo() ? 1f : 0.35f);
            fRedo.setAlpha(marks.canRedo() ? 1f : 0.35f);
        }
    }

    private TextView fUndo, fRedo;

    private void doUndo() {
        int p = marks.undo();
        if (p < 0) return;
        if (p == pageIndex) page.refresh();
        else go(p);
        marksChangedUi();
        if ("select".equals(curPanel)) selectPanel();
    }

    private void doRedo() {
        int p = marks.redo();
        if (p < 0) return;
        if (p == pageIndex) page.refresh();
        else go(p);
        marksChangedUi();
        if ("select".equals(curPanel)) selectPanel();
    }

    private interface SysPick {
        void pick(int kind, int sys);
    }

    /** Every pipe system and every duct system as chips: tapping one makes it that. */
    private void systemChips(LinearLayout box, final SysPick cb) {
        box.addView(dialogCaption("Make it a pipe"));
        final int[] pipes = Mep.PANEL_PIPES;
        String[] pn = new String[pipes.length];
        for (int i = 0; i < pipes.length; i++) pn[i] = Mep.PIPE_NAMES[pipes[i]];
        box.addView(scrollRow(chipRow(pn, -1, v -> cb.pick(Marks.Run.PIPE, pipes[v]))));
        box.addView(dialogCaption("Make it a duct"));
        box.addView(scrollRow(chipRow(Mep.DUCT_NAMES, -1, v -> cb.pick(Marks.Run.DUCT, v))));
        LinearLayout fx = flowRow();
        miniChip(fx, "\u223F Flexible duct (system from what it joins)", Ui.ACCENT, v -> cb.pick(FLEX, 0));
        box.addView(fx);
    }

    /** In a SysPick: a flexible duct. */
    private static final int FLEX = 2;

    /** Pen lines become pipes or ducts of that system. */
    private void linesToRuns(java.util.List<Marks.Item> its, int pick, int sys) {
        boolean flex = pick == FLEX;
        int kind = flex ? Marks.Run.DUCT : pick;
        lastSys[kind == Marks.Run.DUCT ? 1 : 0] = sys;
        java.util.ArrayList<Marks.Item> lines = new java.util.ArrayList<>();
        for (Marks.Item it : its) if (it instanceof Marks.Stroke && !((Marks.Stroke) it).hi) lines.add(it);
        if (lines.isEmpty()) return;
        marks.removeAll(pageIndex, lines);
        page.refresh();
        page.setRunSize(presetFor(kind, sys));
        float tol = Ui.dp(this, 4) / page.viewScale();
        for (Marks.Item it : lines) {
            Marks.Stroke s = (Marks.Stroke) it;
            float[] p = s.straight ? java.util.Arrays.copyOf(s.pts, s.n) : PageView.simplify(s.pts, s.n, tol);
            page.makeRun(p, p.length, kind, sys, flex); // one piece, so it can be changed again later
        }
        page.clearPicked();
        page.deselect();
        marksChangedUi();
        hideToolPanel();
    }

    /** A tapped pen line: turn it into a pipe / duct, or delete it. */
    private void strokePanel(final Marks.Stroke s) {
        if (s.wall) {
            wallEditor(s);
            return;
        }
        LinearLayout box = panelBox();
        systemChips(box, (kind, sys) -> linesToRuns(java.util.Collections.singletonList(s), kind, sys));
        panelRow(box, "\u2715  Delete line", Skin.RED, v -> {
            marks.remove(pageIndex, s);
            page.refresh();
            marksChangedUi();
            hideToolPanel();
        });
        showToolPanel("edit", s.straight ? "Polyline" : "Pen line", box);
    }

    /** The last pipe system and duct system picked in the MEP panel (for polylines). */
    private final int[] lastSys = {0, 0};

    @Override
    public void onPolyChanged(int points) {
        if ("poly".equals(curPanel) && toolTitle != null) {
            toolTitle.setText(points == 0 ? "Polyline" : "Polyline \u00B7 " + points + (points == 1 ? " point" : " points"));
        }
    }

    /** Leaving the polyline tool keeps what was drawn, as a line. */
    private void leavePoly() {
        page.polyClear();
        if (page.tool == PageView.POLY) {
            curPanel = null;
            setTool(PageView.HAND);
        }
    }

    /** Turns the polyline (or picked lines) into pipes or ducts of the last-used system. */
    private void finishPolyAs(int as, int sys) {
        int kind = as >= 2 ? Marks.Run.DUCT : Marks.Run.PIPE;
        if (as != 0) {
            lastSys[as >= 2 ? 1 : 0] = sys;
            page.setRunSize(presetFor(kind, sys));
        }
        page.polyFinish(as, sys);
    }

    private void polyPanel() {
        setTool(PageView.POLY);
        LinearLayout box = panelBox();
        box.addView(dialogCaption("Like AutoCAD: drag the first leg, then drag (or tap) for each next point \u2013 "
                + "it carries on from the end. Length and angle show as you go. Ortho / 45\u00B0 apply; Undo takes a leg back."));
        LinearLayout acts = flowRow();
        miniChip(acts, "\u2713 Done", Ui.ACCENT, v -> {
            Marks.Stroke done = page.polyDone();
            if (done != null) strokePanel(done); // straight on to choosing what it is
        });
        miniChip(acts, "\u27F2 Close", Ui.TEXT, v -> {
            boolean was = page.polyActive();
            java.util.List<Marks.Item> before = new java.util.ArrayList<>(page.pageItems());
            page.polyCloseCur();
            if (was) {
                for (Marks.Item it : page.pageItems()) {
                    if (it instanceof Marks.Stroke && !before.contains(it)) {
                        strokePanel((Marks.Stroke) it);
                        break;
                    }
                }
            }
        });
        box.addView(acts);
        box.addView(dialogCaption("Then tap a polyline (Move tool) to make it a pipe, duct or flexible \u2013 "
                + "and change it again any time."));
        showToolPanel("poly", "Polyline", box);
    }

    // ---- quantity take-off ----

    private java.util.List<Qs.Row> qsRows;
    private float qsMm;
    private static final int REQ_QS_PDF = 7, REQ_QS_XLSX = 8, REQ_DS_PDF = 9, REQ_DS_XLSX = 10,
            REQ_REF = 11, REQ_RC_PDF = 12, REQ_RC_XLSX = 13;

    private void qsPanel(java.util.List<Marks.Item> its) {
        qsRows = Qs.build(new java.util.ArrayList<>(its));
        qsMm = marks.scaleOf(pageIndex);
        LinearLayout box = panelBox();
        if (qsRows.isEmpty()) {
            box.addView(dialogCaption("No pipes, ducts, fittings or equipment picked."));
            showToolPanel("qs", "Quantities", box);
            return;
        }
        if (qsMm <= 0) {
            TextView w = Ui.label(this, "No scale on this page: counts only. Set it with Scale to get lengths.", 11, Skin.RED);
            w.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 2));
            box.addView(w);
        }
        LinearLayout acts = flowRow();
        miniChip(acts, "\u2B07 PDF", Ui.ACCENT, v -> qsSave(false));
        miniChip(acts, "\u2B07 Excel", Ui.ACCENT, v -> qsSave(true));
        box.addView(acts);
        String group = null;
        for (Qs.Row r : qsRows) {
            if (!r.group.equals(group)) {
                group = r.group;
                box.addView(dialogCaption(group.toUpperCase(Locale.ROOT)));
            }
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            TextView name = Ui.label(this, r.item + (r.size.isEmpty() ? "" : "  \u00B7  " + r.size), 12, Ui.TEXT);
            TextView q = Ui.label(this, r.measured
                    ? (qsMm > 0 ? Qs.len(r, qsMm) : "\u2014") + "  (" + r.count + ")"
                    : "\u00D7 " + r.count, 12, Ui.ACCENT);
            q.setTypeface(Ui.BOLD);
            q.setGravity(Gravity.END);
            line.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            line.addView(q, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            line.setPadding(0, Ui.dp(this, 3), 0, Ui.dp(this, 3));
            box.addView(line);
        }
        showToolPanel("qs", "Quantities", box);
    }

    private void qsSave(boolean excel) {
        String low = name.toLowerCase(Locale.ROOT);
        String base = low.endsWith(".pdf") || low.endsWith(".dxf") ? name.substring(0, name.length() - 4) : name;
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(excel ? "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" : "application/pdf");
        i.putExtra(Intent.EXTRA_TITLE, base + " - quantities" + (excel ? ".xlsx" : ".pdf"));
        try {
            startActivityForResult(i, excel ? REQ_QS_XLSX : REQ_QS_PDF);
        } catch (Exception e) {
            Ui.toast(this, "No file picker found on this device");
        }
    }

    private void qsWrite(android.net.Uri uri, boolean excel) {
        final java.util.List<Qs.Row> rows = qsRows;
        if (rows == null) return;
        final String title = name + "  \u00B7  page " + (pageIndex + 1);
        final float mm = qsMm;
        new Thread(() -> {
            String msg;
            try (java.io.OutputStream os = getContentResolver().openOutputStream(uri)) {
                if (excel) Qs.writeXlsx(os, rows, title, mm);
                else Qs.writePdf(os, rows, title, mm);
                msg = excel ? "Excel sheet saved" : "PDF saved";
            } catch (Exception e) {
                msg = "Couldn't save: " + e.getMessage();
            }
            final String m = msg;
            runOnUiThread(() -> Ui.toast(this, m));
        }, "sheet-qs").start();
    }

    @Override
    public void onFingerTap(int fingers) {
        if (fingers == 2) doUndo();
        else doRedo();
    }

    /** Undo / redo always at hand: a small pill in the corner of the drawing. */
    private void buildUndoPill(FrameLayout mid) {
        // Two big, separate buttons with a gap between, so the wrong one isn't hit.
        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        fUndo = Ui.label(this, "\u21B6  Undo", 16, Ui.TEXT);
        fRedo = Ui.label(this, "Redo  \u21B7", 16, Ui.TEXT);
        for (TextView t : new TextView[]{fUndo, fRedo}) {
            t.setGravity(Gravity.CENTER);
            t.setTypeface(Ui.BOLD);
            t.setBackground(Ui.round(Ui.alpha(Ui.BAR, 0xF0), Ui.dp(this, 22)));
            t.setElevation(Ui.dp(this, 6));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(Ui.dp(this, 96), Ui.dp(this, 52));
            if (t == fUndo) blp.rightMargin = Ui.dp(this, 16);
            pill.addView(t, blp);
        }
        fUndo.setOnClickListener(v -> doUndo());
        fRedo.setOnClickListener(v -> doRedo());
        // hold: undo / redo repeatedly
        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        for (final TextView t : new TextView[]{fUndo, fRedo}) {
            t.setOnLongClickListener(v -> {
                final Runnable[] rep = new Runnable[1];
                rep[0] = () -> {
                    if (!t.isPressed()) return;
                    if (t == fUndo ? !marks.canUndo() : !marks.canRedo()) return;
                    if (t == fUndo) doUndo();
                    else doRedo();
                    h.postDelayed(rep[0], 160);
                };
                h.post(rep[0]);
                return true;
            });
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        // Top-left, right under the top bar; it steps down when the pipe bar shows there.
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.leftMargin = Ui.dp(this, 8);
        lp.topMargin = Ui.dp(this, 8);
        mid.addView(pill, lp);
        mid.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            float ty = runBar != null && runBar.getVisibility() == View.VISIBLE
                    ? runBar.getBottom() : 0;
            if (pill.getTranslationY() != ty) pill.setTranslationY(ty);
        });
    }

    // ---- renderer callbacks ----

    @Override
    public void onDocOpened(int pages, DxfDoc cadDoc) {
        busy.setVisibility(View.GONE);
        pageCount = pages;
        cad = cadDoc;
        if (cad != null) {
            // Restore the layers and print look chosen last time for this drawing.
            ArrayList<String> off = Store.cadHiddenLayers(this, fileKey);
            if (off != null) {
                boolean[] h = new boolean[cad.layerNames.length];
                for (int i = 0; i < h.length; i++) h[i] = off.contains(cad.layerNames[i]);
                cad.hidden = h;
            }
            cad.mono = Store.cadMono(this);
            page.maxZoom = 400f;
            layersBtn.setVisibility(View.VISIBLE);
            prevBtn.setVisibility(View.GONE);
            nextBtn.setVisibility(View.GONE);
            pageLabel.setVisibility(View.GONE);
            if (cad.truncated) {
                Ui.toast(this, "This drawing is very large: only part of it could be loaded.");
            } else if (cad.paperOnly) {
                Ui.toast(this, "Showing the paper layout (model space is empty).");
            }
        }
        int start = Math.min(Store.lastPage(this, fileKey), pages - 1);
        go(Math.max(0, start));
    }

    @Override
    public void onDocFailed(String why) {
        busy.setVisibility(View.GONE);
        new AlertDialog.Builder(this).setMessage(why)
                .setPositiveButton("OK", (d, w) -> finish())
                .setOnCancelListener(d -> finish())
                .show();
    }

    // ---- CAD layers ----

    private void layersDialog() {
        final DxfDoc d = cad;
        if (d == null) return;
        final int[] used = d.usedLayers;
        String[] names = new String[used.length + 1];
        final boolean[] checked = new boolean[used.length + 1];
        names[0] = "◐  Black & white (print look)";
        checked[0] = d.mono;
        boolean[] hid = d.hidden;
        for (int i = 0; i < used.length; i++) {
            names[i + 1] = d.layerNames[used[i]];
            checked[i + 1] = !hid[used[i]];
        }
        new AlertDialog.Builder(this).setTitle("Layers")
                .setMultiChoiceItems(names, checked, (dlg, which, on) -> checked[which] = on)
                .setPositiveButton("Apply", (dlg, w) -> {
                    boolean[] h = d.hidden.clone();
                    for (int i = 0; i < used.length; i++) h[used[i]] = !checked[i + 1];
                    applyLayers(d, h, checked[0]);
                })
                .setNeutralButton("All on", (dlg, w) -> applyLayers(d,
                        new boolean[d.layerNames.length], d.mono))
                .setNegativeButton("Cancel", null).show();
    }

    private void applyLayers(DxfDoc d, boolean[] h, boolean mono) {
        d.hidden = h;
        d.mono = mono;
        ArrayList<String> off = new ArrayList<>();
        for (int i = 0; i < h.length; i++) if (h[i]) off.add(d.layerNames[i]);
        Store.setCadHiddenLayers(this, fileKey, off);
        Store.setCadMono(this, mono);
        renderer.refresh();
    }

    @Override
    public void onPage(int gen, int index, float w, float h, Bitmap base, float baseScale) {
        if (gen != renderer.gen) {
            base.recycle();
            return;
        }
        marks.setSize(index, w, h);
        for (Bitmap old : page.setPage(index, w, h, base, baseScale)) {
            if (old != null) old.recycle();
        }
    }

    @Override
    public void onBase(int gen, Bitmap base, float baseScale) {
        if (gen != renderer.gen) {
            base.recycle();
            return;
        }
        Bitmap old = page.setBase(base, baseScale);
        if (old != null) old.recycle();
    }

    @Override
    public void onPatch(int gen, Bitmap bmp, RectF rect, float scale) {
        if (gen != renderer.gen) {
            if (bmp != null) bmp.recycle();
            return;
        }
        Bitmap old = page.setPatch(bmp, rect, scale);
        if (old != null) old.recycle();
    }

    // ---- page view callbacks ----

    @Override
    public void onViewChanged() {
        renderer.requestPatch();
    }

    @Override
    public void onPageFling(int dir) {
        go(pageIndex + dir);
    }

    @Override
    public void onPlaced() {
        setTool(PageView.HAND);
        page.reselect();
    }

    @Override
    public void onMarksChanged() {
        marksChangedUi();
    }

    @Override
    public void onPicked() {
        if (page.tool == PageView.SELECT) selectPanel();
    }

    // ---- Select: box-pick several items, narrow them down, edit / move / delete them together ----

    private static boolean sizeable(Marks.Item it) {
        return it instanceof Marks.Run || it instanceof Marks.Fit
                || (it instanceof Marks.Stamp && ((Marks.Stamp) it).kind == Marks.Stamp.SYM);
    }

    private static boolean colorable(Marks.Item it) {
        if (it instanceof Marks.Stroke || it instanceof Marks.Dim) return true;
        if (it instanceof Marks.Run || it instanceof Marks.Fit) return true; // pipes, ducts, fittings
        if (!(it instanceof Marks.Stamp)) return false;
        int k = ((Marks.Stamp) it).kind;
        return k == Marks.Stamp.TEXT || k == Marks.Stamp.RECT || k == Marks.Stamp.OVAL || k == Marks.Stamp.SYM;
    }

    private static int colorOf(Marks.Item it) {
        if (it instanceof Marks.Stroke) return ((Marks.Stroke) it).color;
        if (it instanceof Marks.Dim) return ((Marks.Dim) it).color;
        if (it instanceof Marks.Run) return ((Marks.Run) it).color();
        if (it instanceof Marks.Fit) return ((Marks.Fit) it).color();
        return ((Marks.Stamp) it).color;
    }

    private static void setColor(Marks.Item it, int c) {
        if (it instanceof Marks.Stroke) ((Marks.Stroke) it).color = c;
        else if (it instanceof Marks.Dim) ((Marks.Dim) it).color = c;
        else if (it instanceof Marks.Run) ((Marks.Run) it).col = c;
        else if (it instanceof Marks.Fit) ((Marks.Fit) it).col = c;
        else ((Marks.Stamp) it).color = c;
    }

    /** One of size / tag / note of an MEP item: 0 size, 1 tag, 2 note. */
    private static String siteField(Marks.Item it, int f) {
        if (it instanceof Marks.Run) {
            Marks.Run r = (Marks.Run) it;
            return f == 0 ? r.size : f == 1 ? r.tag : r.note;
        }
        if (it instanceof Marks.Fit) {
            Marks.Fit r = (Marks.Fit) it;
            return f == 0 ? r.size : f == 1 ? r.tag : r.note;
        }
        Marks.Stamp s = (Marks.Stamp) it;
        return f == 0 ? s.size : f == 1 ? s.tag : s.note;
    }

    private static void setSiteField(Marks.Item it, int f, String v) {
        if (it instanceof Marks.Run) {
            Marks.Run r = (Marks.Run) it;
            if (f == 0) r.size = v; else if (f == 1) r.tag = v; else r.note = v;
        } else if (it instanceof Marks.Fit) {
            Marks.Fit r = (Marks.Fit) it;
            if (f == 0) r.size = v; else if (f == 1) r.tag = v; else r.note = v;
        } else {
            Marks.Stamp s = (Marks.Stamp) it;
            if (f == 0) s.size = v; else if (f == 1) s.tag = v; else s.note = v;
        }
    }

    /** Thinner / thicker / normal-for-this-zoom buttons for pipes and ducts. */
    private void thicknessRow(LinearLayout box, final java.util.List<Marks.Run> runs) {
        LinearLayout row = flowRow();
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView cap = Ui.label(this, "Thickness", 12, Ui.DIM);
        cap.setPadding(0, Ui.dp(this, 4), Ui.dp(this, 8), 0);
        row.addView(cap);
        miniChip(row, "\u2212 Thinner", Ui.TEXT, v -> page.setRunWidths(runs, 0.7f));
        miniChip(row, "+ Thicker", Ui.TEXT, v -> page.setRunWidths(runs, 1.4f));
        miniChip(row, "Normal", Ui.ACCENT, v -> page.setRunWidths(runs, 0));
        box.addView(scrollRow(row));
    }

    private void pickedChanged() {
        page.refresh();
        marksChangedUi();
    }

    /** Whether the Select panel's "Edit all" section is open. */
    private boolean selEditOpen;

    /** A small tappable chip for a row of actions. */
    private TextView miniChip(LinearLayout row, String text, int color, View.OnClickListener l) {
        TextView t = Ui.label(this, text, 12, color);
        t.setTypeface(Ui.BOLD);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
        t.setBackground(Ui.round(Skin.alpha(Skin.TXT, 0.08f), Ui.dp(this, 14)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Ui.dp(this, 4);
        lp.topMargin = Ui.dp(this, 4);
        row.addView(t, lp);
        t.setOnClickListener(l);
        return t;
    }

    private LinearLayout hRow() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        return r;
    }

    private void selectPanel() {
        flushEditRun();
        final java.util.List<Marks.Item> picked = new java.util.ArrayList<>(page.picked);
        LinearLayout box = panelBox();
        if (picked.isEmpty()) {
            box.addView(dialogCaption("Drag a box \u2192 fully inside \u00B7 \u2190 touching too.\n"
                    + "Tap an item to add / remove. Drag a picked one to move all."));
            panelRow(box, "\u2630  Quantities for this whole page", Ui.ACCENT, v -> qsPanel(page.pageItems()));
            showToolPanel("select", "Select", box);
            return;
        }

        // what kinds are picked: tap one to keep only that kind
        final java.util.LinkedHashMap<String, java.util.List<Marks.Item>> groups = new java.util.LinkedHashMap<>();
        for (Marks.Item it : picked) {
            String k = Marks.groupKey(it);
            java.util.List<Marks.Item> l = groups.get(k);
            if (l == null) {
                l = new java.util.ArrayList<>();
                groups.put(k, l);
            }
            l.add(it);
        }
        LinearLayout kinds = flowRow();
        for (final java.util.List<Marks.Item> l : groups.values()) {
            miniChip(kinds, Marks.groupName(l.get(0)) + " " + l.size(), groups.size() > 1 ? Ui.TEXT : Ui.ACCENT,
                    v -> {
                        if (groups.size() > 1) page.setPicked(l);
                    });
        }
        box.addView(scrollRow(kinds));

        // pick more like these, delete, clear
        boolean anySized = false;
        for (Marks.Item it : picked) if (sizeable(it) && !siteField(it, 0).trim().isEmpty()) anySized = true;
        LinearLayout acts = flowRow();
        miniChip(acts, "\uFF0B Similar", Ui.ACCENT, v -> {
            java.util.ArrayList<Marks.Item> out = new java.util.ArrayList<>();
            for (Marks.Item it : page.pageItems()) if (groups.containsKey(Marks.groupKey(it))) out.add(it);
            page.setPicked(out);
        });
        if (anySized) {
            miniChip(acts, "\uFF0B Same size", Ui.ACCENT, v -> {
                java.util.HashSet<String> keys = new java.util.HashSet<>();
                for (Marks.Item it : picked) {
                    if (sizeable(it)) keys.add(Marks.groupKey(it) + "|" + siteField(it, 0).trim());
                }
                java.util.ArrayList<Marks.Item> out = new java.util.ArrayList<>();
                for (Marks.Item it : page.pageItems()) {
                    if (sizeable(it) && keys.contains(Marks.groupKey(it) + "|" + siteField(it, 0).trim())) out.add(it);
                }
                page.setPicked(out);
            });
        }
        boolean anyLine = false;
        for (Marks.Item it : picked) if (it instanceof Marks.Stroke && !((Marks.Stroke) it).hi) anyLine = true;
        if (anyLine) {
            miniChip(acts, "\u21AA Pipe / duct", Ui.ACCENT, v -> {
                LinearLayout b2 = panelBox();
                systemChips(b2, (kind, sys) -> linesToRuns(picked, kind, sys));
                showToolPanel("convert", "Lines \u2192 pipe / duct", b2);
            });
        }
        miniChip(acts, "\u2630 Quantities", Ui.ACCENT, v -> qsPanel(picked));
        miniChip(acts, "\u2715 Delete", Skin.RED, v -> {
            page.eraseItems(new ArrayList<>(picked));
            page.clearPicked();
            pickedChanged();
        });
        miniChip(acts, "Clear", Ui.DIM, v -> page.clearPicked());
        box.addView(scrollRow(acts));

        // ---- edit them all (folded away until asked for) ----
        final java.util.List<Marks.Item> site = new java.util.ArrayList<>();
        final java.util.List<Marks.Item> colored = new java.util.ArrayList<>();
        final java.util.List<Marks.Item> texty = new java.util.ArrayList<>();
        int runKind = -2;
        for (Marks.Item it : picked) {
            if (sizeable(it)) site.add(it);
            if (colorable(it)) colored.add(it);
            if (it instanceof Marks.Run || it instanceof Marks.Fit || it instanceof Marks.Dim
                    || (it instanceof Marks.Stamp && (((Marks.Stamp) it).kind == Marks.Stamp.SYM
                    || ((Marks.Stamp) it).kind == Marks.Stamp.TEXT))) texty.add(it);
            if (it instanceof Marks.Run || it instanceof Marks.Fit) {
                int k = it instanceof Marks.Run ? ((Marks.Run) it).kind : ((Marks.Fit) it).kind;
                runKind = runKind == -2 ? k : runKind == k ? k : -1;
            }
        }
        boolean editable = runKind >= 0 || !site.isEmpty() || !colored.isEmpty() || !texty.isEmpty();
        if (editable) {
            TextView tog = Ui.label(this, (selEditOpen ? "\u25BE" : "\u25B8") + "  Edit all " + picked.size(), 13, Ui.ACCENT);
            tog.setTypeface(Ui.BOLD);
            tog.setPadding(Ui.dp(this, 2), Ui.dp(this, 8), 0, Ui.dp(this, 2));
            tog.setOnClickListener(v -> {
                selEditOpen = !selEditOpen;
                selectPanel();
            });
            box.addView(tog);
        }
        if (editable && selEditOpen) {
            if (runKind >= 0) {
                final int rk = runKind;
                final int[] idx;
                if (rk == Marks.Run.DUCT) {
                    idx = new int[Mep.DUCT_NAMES.length];
                    for (int i = 0; i < idx.length; i++) idx[i] = i;
                } else {
                    idx = Mep.PANEL_PIPES;
                }
                String[] names = new String[idx.length];
                for (int i = 0; i < idx.length; i++) {
                    names[i] = rk == Marks.Run.DUCT ? Mep.DUCT_NAMES[idx[i]] : Mep.PIPE_SHORT[idx[i]];
                }
                int cur = -1, common = -2;
                for (Marks.Item it : picked) {
                    if (!(it instanceof Marks.Run) && !(it instanceof Marks.Fit)) continue;
                    int sy = it instanceof Marks.Run ? ((Marks.Run) it).sys : ((Marks.Fit) it).sys;
                    common = common == -2 ? sy : common == sy ? sy : -1;
                }
                for (int i = 0; i < idx.length; i++) if (idx[i] == common) cur = i;
                box.addView(scrollRow(chipRow(names, cur, v -> {
                    for (Marks.Item it : picked) {
                        if (it instanceof Marks.Run) ((Marks.Run) it).sys = idx[v];
                        else if (it instanceof Marks.Fit) ((Marks.Fit) it).sys = idx[v];
                    }
                    pickedChanged();
                })));
            }
            final java.util.List<Marks.Run> pickedRuns = new java.util.ArrayList<>();
            for (Marks.Item it : picked) if (it instanceof Marks.Run) pickedRuns.add((Marks.Run) it);
            if (!pickedRuns.isEmpty()) thicknessRow(box, pickedRuns);
            if (!site.isEmpty()) {
                String[] hints = {"Size", "Tag", "Note"};
                LinearLayout two = hRow();
                for (int f = 0; f < 3; f++) {
                    final int ff = f;
                    String common = null;
                    boolean same = true;
                    for (Marks.Item it : site) {
                        String v = siteField(it, f);
                        if (common == null) common = v;
                        else if (!common.equals(v)) same = false;
                    }
                    // size and tag side by side, note under them
                    LinearLayout holder = f < 2 ? new LinearLayout(this) : box;
                    if (f < 2) holder.setOrientation(LinearLayout.VERTICAL);
                    liveField(holder, same && common != null ? common : "",
                            hints[f] + (same ? "" : " (mixed)"), false, t -> {
                                for (Marks.Item it : site) {
                                    setSiteField(it, ff, t.trim());
                                    if (ff == 0 && it instanceof Marks.Run) selSized.add((Marks.Run) it);
                                }
                                pickedChanged();
                            });
                    if (f < 2) {
                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                        if (f == 0) lp.rightMargin = Ui.dp(this, 6);
                        two.addView(holder, lp);
                    }
                    if (f == 1) box.addView(two);
                }
            }
            if (!colored.isEmpty()) {
                box.addView(colorRow(colorOf(colored.get(0)), c -> {
                    for (Marks.Item it : colored) setColor(it, c);
                    pickedChanged();
                }, false));
            }
            if (!texty.isEmpty()) {
                LinearLayout ts = flowRow();
                ts.setGravity(Gravity.CENTER_VERTICAL);
                TextView cap = Ui.label(this, "Text", 12, Ui.DIM);
                cap.setPadding(0, Ui.dp(this, 4), Ui.dp(this, 8), 0);
                ts.addView(cap);
                for (int v = 0; v < 2; v++) {
                    final float k = v == 0 ? 0.8f : 1.25f;
                    miniChip(ts, v == 0 ? "A\u2212" : "A+", Ui.TEXT, x -> {
                        for (Marks.Item it : texty) {
                            if (it instanceof Marks.Run) ((Marks.Run) it).th *= k;
                            else if (it instanceof Marks.Fit) ((Marks.Fit) it).th *= k;
                            else if (it instanceof Marks.Dim) ((Marks.Dim) it).th *= k;
                            else {
                                Marks.Stamp s = (Marks.Stamp) it;
                                if (s.kind == Marks.Stamp.SYM) s.th *= k;
                                else {
                                    float cx = s.rect.centerX(), cy = s.rect.centerY();
                                    float hw = s.rect.width() * k / 2, hh = s.rect.height() * k / 2;
                                    s.rect.set(cx - hw, cy - hh, cx + hw, cy + hh);
                                }
                            }
                        }
                        pickedChanged();
                    });
                }
                box.addView(ts);
            }
        }
        showToolPanel("select", "Selected \u00B7 " + picked.size(), box);
    }

    // ---- site markup: pipes, ducts, fixtures and equipment ----

    @Override
    public void onEditSite(Marks.Item it) {
        editPanel(it);
    }

    @Override
    public void onDraftChanged(int n) {
        runInfo.setText("Drag: new pipe \u00B7 tap a pipe: edit \u00B7 2 fingers: move");
    }

    private void buildRunBar(FrameLayout mid) {
        runBar = new LinearLayout(this);
        runBar.setOrientation(LinearLayout.HORIZONTAL);
        runBar.setGravity(Gravity.CENTER_VERTICAL);
        runBar.setBackground(Ui.round(Ui.alpha(Ui.BAR, 0xF6), Ui.dp(this, 22)));
        int p = Ui.dp(this, 12);
        runBar.setPadding(p, Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8));
        runBar.setClickable(true); // touches on the bar don't reach the page

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        runTitle = Ui.label(this, "", 15, Ui.TEXT);
        runTitle.setTypeface(Ui.BOLD);
        runInfo = Ui.label(this, "", 12, Ui.DIM);
        texts.addView(runTitle);
        texts.addView(runInfo);
        runBar.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        autoDimBtn = Ui.barButton(this, "\u21D4 Dim");
        autoDimBtn.setTextSize(13);
        autoDimBtn.setOnClickListener(v -> {
            boolean on = !Store.autoDim(this);
            Store.setAutoDim(this, on);
            page.autoDim = on;
            styleAutoDim();
            Ui.toast(this, on ? "Every new pipe gets its dimension" : "Pipes without dimensions");
        });
        runBar.addView(autoDimBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 44)));
        runSizeBtn = Ui.barButton(this, "Size \u25BE");
        runSizeBtn.setTextSize(13);
        runSizeBtn.setOnClickListener(v -> sizePreset());
        runBar.addView(runSizeBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 44)));
        TextView cancel = Ui.barButton(this, "\u2715");
        cancel.setTextColor(Ui.DIM);
        cancel.setOnClickListener(v -> exitSiteMode());
        runBar.addView(cancel, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.TOP;
        int m = Ui.dp(this, 8);
        lp.setMargins(m, m, m, 0);
        runBar.setVisibility(View.GONE);
        mid.addView(runBar, lp);
    }

    // ---- the MEP bar: every pipe, duct and fixture, always one tap away ----

    private int palSel = -1;
    private int curKind, curSys, curSym;
    /** The floating MEP panel, its list part, and whether it is folded to its title. */
    private LinearLayout palette;
    private android.widget.ScrollView palBody;
    private TextView palFold;
    private final ArrayList<PalItem> palItems = new ArrayList<>();
    /** Size given to every new pipe / duct, chosen once. */
    private final java.util.HashMap<String, String> presets = new java.util.HashMap<>();

    private String presetFor(int kind, int sys) {
        String s = presets.get(kind + "_" + sys);
        return s == null ? "" : s;
    }
    private TextView runSizeBtn;

    /** One item in the MEP panel: a small drawing of it with its full name. */
    private static final class PalItem extends View {
        final int kind, idx; // kind: 0 pipe, 1 duct, 2 fixture/equipment, 3 flexible duct
        final String name;
        boolean on;
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        PalItem(android.content.Context c, int kind, int idx, String name) {
            super(c);
            this.kind = kind;
            this.idx = idx;
            this.name = name;
            setClickable(true);
        }

        @Override
        protected void onDraw(android.graphics.Canvas c) {
            float d = getResources().getDisplayMetrics().density;
            int w = getWidth(), h = getHeight();
            p.setPathEffect(null);
            if (on) {
                p.setStyle(android.graphics.Paint.Style.FILL);
                p.setColor(Ui.alpha(Ui.ACCENT, 0x40));
                c.drawRoundRect(2 * d, 2 * d, w - 2 * d, h - 2 * d, 10 * d, 10 * d, p);
            }
            float iconTop = 4 * d, iconH = h - 32 * d, cy = iconTop + iconH / 2, cx = w / 2f;
            if (kind == 0) {
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                p.setStrokeWidth(4.5f * d);
                p.setColor(Mep.PIPE_COLOR[idx]);
                if (Mep.PIPE_DASH[idx]) {
                    p.setPathEffect(new android.graphics.DashPathEffect(new float[]{9 * d, 6 * d}, 0));
                }
                c.drawLine(12 * d, cy, w - 12 * d, cy, p);
                p.setPathEffect(null);
            } else if (kind == 3) {
                // a wavy, corrugated band
                int col = Mep.DUCT_COLOR[idx];
                android.graphics.Path top = new android.graphics.Path(), bot = new android.graphics.Path();
                float x0 = 10 * d, x1 = w - 10 * d, amp = 4 * d, half = 6 * d;
                for (int k = 0; k <= 24; k++) {
                    float x = x0 + (x1 - x0) * k / 24f;
                    float yy = cy + amp * (float) Math.sin(2 * Math.PI * k / 24f);
                    if (k == 0) {
                        top.moveTo(x, yy - half);
                        bot.moveTo(x, yy + half);
                    } else {
                        top.lineTo(x, yy - half);
                        bot.lineTo(x, yy + half);
                    }
                }
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeWidth(1.8f * d);
                p.setColor(col);
                c.drawPath(top, p);
                c.drawPath(bot, p);
                p.setStrokeWidth(1f * d);
                for (int k = 2; k < 24; k += 3) {
                    float x = x0 + (x1 - x0) * k / 24f;
                    float yy = cy + amp * (float) Math.sin(2 * Math.PI * k / 24f);
                    c.drawLine(x, yy - half, x, yy + half, p);
                }
            } else if (kind == 1) {
                int col = Mep.DUCT_COLOR[idx];
                RectF r = new RectF(10 * d, cy - 7 * d, w - 10 * d, cy + 7 * d);
                p.setStyle(android.graphics.Paint.Style.FILL);
                p.setColor((col & 0x00FFFFFF) | 0x55000000);
                c.drawRect(r, p);
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeWidth(1.8f * d);
                p.setColor(col);
                c.drawRect(r, p);
            } else {
                float a = Mep.SYM_ASPECT[idx], bh = iconH * 0.95f, bw = bh * a, maxW = w - 20 * d;
                if (bw > maxW) {
                    bw = maxW;
                    bh = bw / a;
                }
                Mep.drawSymbol(c, idx, new RectF(cx - bw / 2, cy - bh / 2, cx + bw / 2, cy + bh / 2),
                        Mep.symColor(idx));
            }
            // The full name, on two lines if needed.
            p.setStyle(android.graphics.Paint.Style.FILL);
            p.setTextAlign(android.graphics.Paint.Align.CENTER);
            p.setTextSize(10 * d);
            p.setTypeface(Ui.BOLD);
            p.setColor(on ? Ui.ACCENT : Ui.TEXT);
            float maxW = w - 4 * d;
            String l1 = name, l2 = null;
            if (p.measureText(name) > maxW && name.indexOf(' ') > 0) {
                int mid = name.length() / 2, best = -1;
                for (int i = 0; i < name.length(); i++) {
                    if (name.charAt(i) == ' ' && (best < 0 || Math.abs(i - mid) < Math.abs(best - mid))) best = i;
                }
                l1 = name.substring(0, best);
                l2 = name.substring(best + 1);
            }
            if (l2 == null) {
                c.drawText(l1, cx, h - 10 * d, p);
            } else {
                c.drawText(l1, cx, h - 17 * d, p);
                c.drawText(l2, cx, h - 5 * d, p);
            }
        }
    }

    private void buildPalette(final FrameLayout mid) {
        palette = new LinearLayout(this);
        palette.setOrientation(LinearLayout.VERTICAL);
        palette.setBackground(Skin.panel(this));
        palette.setElevation(Ui.dp(this, 10));
        palette.setClickable(true); // touches on the panel don't reach the drawing

        // Title bar: drag it to move the panel anywhere.
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 2), 0);
        palBack = Ui.barButton(this, "\u2039");
        palBack.setTextSize(22);
        palBack.setOnClickListener(v -> showSector(-1));
        palBack.setVisibility(View.GONE);
        head.addView(palBack, new LinearLayout.LayoutParams(Ui.dp(this, 32), Ui.dp(this, 34)));
        TextView title = Ui.label(this, "\u2807  MEP", 13, Ui.TEXT);
        title.setTypeface(Ui.BOLD);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        palTitle = title;
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView list = Ui.barButton(this, "\u2630");
        list.setOnClickListener(v -> siteList());
        head.addView(list, new LinearLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 34)));
        palFold = Ui.barButton(this, "\u2013");
        palFold.setOnClickListener(v -> foldPalette(palBody.getVisibility() == View.VISIBLE));
        head.addView(palFold, new LinearLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 34)));
        TextView close = Ui.barButton(this, "\u2715");
        close.setTextColor(Ui.DIM);
        close.setOnClickListener(v -> togglePalette());
        head.addView(close, new LinearLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 34)));
        palette.addView(head);
        final float[] grab = new float[2];
        head.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    grab[0] = ev.getRawX() - palette.getTranslationX();
                    grab[1] = ev.getRawY() - palette.getTranslationY();
                    return true;
                case android.view.MotionEvent.ACTION_MOVE:
                    placePalette(ev.getRawX() - grab[0], ev.getRawY() - grab[1]);
                    return true;
                case android.view.MotionEvent.ACTION_UP:
                    Store.setPanelPos(this, palette.getTranslationX(), palette.getTranslationY());
                    return true;
            }
            return false;
        });

        // The items, three to a row, in groups.
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(this, 6), 0, Ui.dp(this, 6), Ui.dp(this, 8));
        String[] pipes = new String[Mep.PANEL_PIPES.length];
        for (int i = 0; i < pipes.length; i++) pipes[i] = Mep.PIPE_SHORT[Mep.PANEL_PIPES[i]];
        group(body, "Pipes", 0, pipes, Mep.PANEL_PIPES);
        // the ducts, and the flexible with them (it takes the system of the duct / diffuser it joins)
        int nd = Mep.DUCT_NAMES.length;
        String[] ducts = new String[nd + 1];
        int[] dIdx = new int[nd + 1], dKind = new int[nd + 1];
        for (int i = 0; i < nd; i++) {
            ducts[i] = Mep.DUCT_NAMES[i];
            dIdx[i] = i;
            dKind[i] = 1;
        }
        ducts[nd] = "Flexible duct";
        dIdx[nd] = 0;
        dKind[nd] = 3;
        group(body, "Ducts", 1, ducts, dIdx, dKind, 0);
        // Fixtures and equipment, one section per trade.
        for (int g : Mep.PANEL_GROUPS) {
            int n = 0;
            for (int gi : Mep.SYM_GROUP) if (gi == g) n++;
            String[] nm = new String[n];
            int[] ix = new int[n];
            int k = 0;
            for (int i = 0; i < Mep.SYM_GROUP.length; i++) {
                if (Mep.SYM_GROUP[i] != g) continue;
                nm[k] = Mep.SYM_SHORT[i];
                ix[k++] = i;
            }
            if (g == 1) {
                // HVAC: the flexible duct sits with the diffusers and units too
                String[] nm2 = new String[n + 1];
                int[] ix2 = new int[n + 1], kd = new int[n + 1];
                nm2[0] = "Flexible duct";
                ix2[0] = 0;
                kd[0] = 3;
                for (int q = 0; q < n; q++) {
                    nm2[q + 1] = nm[q];
                    ix2[q + 1] = ix[q];
                    kd[q + 1] = 2;
                }
                group(body, Mep.GROUP_NAMES[g], 2, nm2, ix2, kd, Mep.GROUP_COLOR[1]);
            } else group(body, Mep.GROUP_NAMES[g], 2, nm, ix);
        }
        // First the sectors; tap one to see (and draw from) just its items, back to choose another.
        sectorList = new Ui.Flow(this);
        sectorList.setPadding(0, Ui.dp(this, 6), 0, 0);
        for (int i = 0; i < sections.size(); i++) {
            final int si = i;
            String nm = secNames.get(i);
            int col = secColors.get(i);
            TextView b = Ui.label(this, nm + "\n" + secCounts.get(i) + (secCounts.get(i) == 1 ? " item" : " items"), 13, Ui.TEXT);
            b.setTypeface(Ui.BOLD);
            b.setGravity(Gravity.CENTER_VERTICAL);
            b.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
            android.graphics.drawable.GradientDrawable bgd = new android.graphics.drawable.GradientDrawable();
            bgd.setColor(Skin.alpha(Skin.TXT, 0.08f));
            bgd.setCornerRadius(Ui.dp(this, 10));
            bgd.setStroke(Ui.dp(this, 2), col);
            b.setBackground(bgd);
            LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(Ui.dp(this, 98), Ui.dp(this, 52));
            lp2.setMargins(Ui.dp(this, 3), Ui.dp(this, 3), Ui.dp(this, 3), Ui.dp(this, 3));
            b.setOnClickListener(v -> showSector(si));
            sectorList.addView(b, lp2);
        }
        body.addView(sectorList, 0);
        palBody = new android.widget.ScrollView(this);
        palBody.setVerticalScrollBarEnabled(false);
        palBody.addView(body);
        palette.addView(palBody, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                Ui.dp(this, 250)));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.dp(this, 224),
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        palette.setVisibility(View.GONE);
        mid.addView(palette, lp);
        // Keep the panel on screen when the screen turns.
        mid.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (palette.getVisibility() == View.VISIBLE) {
                placePalette(palette.getTranslationX(), palette.getTranslationY());
            }
        });
    }

    /** idx: the system/item number of each name (null: in order). */
    /** MEP panel: one section per sector, and the sector list shown first. */
    private final ArrayList<View> sections = new ArrayList<>();
    private final ArrayList<String> secNames = new ArrayList<>();
    private final ArrayList<Integer> secColors = new ArrayList<>(), secCounts = new ArrayList<>();
    private LinearLayout sectorList;
    private TextView palBack, palTitle;
    private int curSector = -1;

    /** Shows one sector's items (i >= 0) or the list of sectors (-1). */
    private void showSector(int i) {
        curSector = i;
        if (sectorList != null) sectorList.setVisibility(i < 0 ? View.VISIBLE : View.GONE);
        for (int k = 0; k < sections.size(); k++) sections.get(k).setVisibility(k == i ? View.VISIBLE : View.GONE);
        if (palBack != null) palBack.setVisibility(i < 0 ? View.GONE : View.VISIBLE);
        if (palTitle != null) palTitle.setText(i < 0 ? "\u2807  MEP" : secNames.get(i));
        if (palBody != null) palBody.scrollTo(0, 0);
    }

    private void group(LinearLayout parent, String title, int kind, String[] names, int[] idx) {
        group(parent, title, kind, names, idx, null, 0);
    }

    private void group(LinearLayout parent, String title, int kind, String[] names, int[] idx, int[] kinds, int colour) {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setVisibility(View.GONE);
        parent.addView(body);
        sections.add(body);
        secNames.add(title);
        secCounts.add(names.length);
        int col = kind == 0 ? Mep.PIPE_COLOR[0] : kind == 1 || kind == 3 ? Mep.DUCT_COLOR[0] : 0xFF888888;
        if (kind == 2 && idx != null && idx.length > 0) col = Mep.GROUP_COLOR[Mep.SYM_GROUP[idx[0]]];
        if (colour != 0) col = colour;
        secColors.add(col);
        LinearLayout row = null;
        for (int i = 0; i < names.length; i++) {
            if (i % 3 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                body.addView(row);
            }
            final PalItem it = new PalItem(this, kinds != null ? kinds[i] : kind, idx != null ? idx[i] : i, names[i]);
            final int pos = palItems.size();
            palItems.add(it);
            it.setOnClickListener(v -> palClick(pos));
            row.addView(it, new LinearLayout.LayoutParams(0, Ui.dp(this, 62), 1f));
        }
        // Fill the last row so items keep the same width.
        if (row != null) {
            for (int i = names.length % 3; i != 0 && i < 3; i++) {
                row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
            }
        }
    }

    /** Moves the panel, keeping it inside the drawing area. */
    private void placePalette(float x, float y) {
        View mid = (View) palette.getParent();
        if (mid == null || mid.getWidth() == 0) return;
        float maxX = Math.max(0, mid.getWidth() - palette.getWidth());
        float maxY = Math.max(0, mid.getHeight() - Ui.dp(this, 46));
        palette.setTranslationX(Math.max(0, Math.min(maxX, x)));
        palette.setTranslationY(Math.max(0, Math.min(maxY, y)));
    }

    private void foldPalette(boolean fold) {
        palBody.setVisibility(fold ? View.GONE : View.VISIBLE);
        palFold.setText(fold ? "+" : "\u2013");
    }

    private void palSelect(int i) {
        palSel = i;
        for (int k = 0; k < palItems.size(); k++) {
            PalItem it = palItems.get(k);
            boolean on = k == i;
            if (it.on != on) {
                it.on = on;
                it.invalidate();
            }
        }
    }

    // ---- floating panel for the bottom-bar tools (Pen, Marker, Text, Stamp, Tick, Shape) ----

    private LinearLayout toolPanel, toolBody;
    private TextView toolTitle;
    private String curPanel; // which tool the panel is showing, or null

    private void buildToolPanel(FrameLayout mid) {
        toolPanel = new LinearLayout(this);
        toolPanel.setOrientation(LinearLayout.VERTICAL);
        toolPanel.setBackground(Skin.panel(this));
        toolPanel.setElevation(Ui.dp(this, 10));
        toolPanel.setClickable(true);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 2), 0);
        toolTitle = Ui.label(this, "", 13, Ui.TEXT);
        toolTitle.setTypeface(Ui.BOLD);
        head.addView(toolTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView close = Ui.barButton(this, "\u2715");
        close.setTextColor(Ui.DIM);
        close.setOnClickListener(v -> hideToolPanel());
        head.addView(close, new LinearLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 34)));
        toolPanel.addView(head);
        final float[] grab = new float[2];
        head.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    grab[0] = ev.getRawX() - toolPanel.getTranslationX();
                    grab[1] = ev.getRawY() - toolPanel.getTranslationY();
                    return true;
                case android.view.MotionEvent.ACTION_MOVE:
                    placeToolPanel(ev.getRawX() - grab[0], ev.getRawY() - grab[1]);
                    return true;
                case android.view.MotionEvent.ACTION_UP:
                    Store.setToolPanelPos(this, toolPanel.getTranslationX(), toolPanel.getTranslationY());
                    return true;
            }
            return false;
        });

        // Never taller than about half the drawing area: longer content scrolls inside.
        android.widget.ScrollView sv = new android.widget.ScrollView(this) {
            @Override
            protected void onMeasure(int w, int h) {
                View m = (View) toolPanel.getParent();
                int max = m != null && m.getHeight() > 0
                        ? (int) (m.getHeight() * 0.55f) - Ui.dp(ViewerActivity.this, 34)
                        : Ui.dp(ViewerActivity.this, 320);
                super.onMeasure(w, MeasureSpec.makeMeasureSpec(Math.max(Ui.dp(ViewerActivity.this, 120), max),
                        MeasureSpec.AT_MOST));
            }
        };
        sv.setVerticalScrollBarEnabled(true);
        sv.setScrollbarFadingEnabled(false);
        toolBody = new LinearLayout(this);
        toolBody.setOrientation(LinearLayout.VERTICAL);
        toolBody.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), Ui.dp(this, 8));
        sv.addView(toolBody);
        toolPanel.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.dp(this, 236),
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        toolPanel.setVisibility(View.GONE);
        mid.addView(toolPanel, lp);
        mid.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (toolPanel.getVisibility() == View.VISIBLE) {
                // Keep it on screen (its height is capped by the scroll view itself).
                placeToolPanel(toolPanel.getTranslationX(), toolPanel.getTranslationY());
            }
        });
    }

    private void placeToolPanel(float x, float y) {
        View mid = (View) toolPanel.getParent();
        if (mid == null || mid.getWidth() == 0) return;
        float maxX = Math.max(0, mid.getWidth() - toolPanel.getWidth());
        float maxY = Math.max(0, mid.getHeight() - Ui.dp(this, 46));
        toolPanel.setTranslationX(Math.max(0, Math.min(maxX, x)));
        toolPanel.setTranslationY(Math.max(0, Math.min(maxY, y)));
    }

    /** Shows the floating panel with this content (replacing whatever it showed). */
    private void showToolPanel(String key, String title, View content) {
        showToolPanel(key, title, content, false);
    }

    private void showToolPanel(String key, String title, View content, boolean keepMep) {
        if (!keepMep && palette.getVisibility() == View.VISIBLE) {
            exitSiteMode();
            hidePalette();
        }
        boolean wasShown = toolPanel.getVisibility() == View.VISIBLE;
        if ("edit".equals(curPanel) && !"edit".equals(key)) flushEditRun();
        if ("poly".equals(curPanel) && !"poly".equals(key)) leavePoly();
        curPanel = key;
        toolTitle.setText(title);
        toolBody.removeAllViews();
        toolBody.addView(content);
        toolPanel.setVisibility(View.VISIBLE);
        if (!wasShown) {
            final float[] pos = Store.toolPanelPos(this);
            final View mid = (View) toolPanel.getParent();
            toolPanel.post(() -> {
                if (pos != null) placeToolPanel(pos[0], pos[1]);
                else placeToolPanel(mid.getWidth() - toolPanel.getWidth() - Ui.dp(this, 10),
                        Ui.dp(this, 10));
            });
        }
    }

    private void hideToolPanel() {
        if (toolPanel == null) return;
        if ("poly".equals(curPanel)) leavePoly();
        if ("edit".equals(curPanel) || "select".equals(curPanel)) flushEditRun();
        if ("groups".equals(curPanel)) {
            groupAssign = false;
            page.groupView = 0;
            page.invalidate();
            if (page.tool == PageView.SPACE) {
                curPanel = null;
                setTool(PageView.HAND);
            }
        }
        if ((("shape".equals(curPanel) || "note".equals(curPanel) || "rooms".equals(curPanel)) && page.tool == PageView.SHAPE)
                || ("rooms".equals(curPanel) && page.tool == PageView.SPACE)
                || ("walls".equals(curPanel) && page.tool == PageView.WALL)) {
            curPanel = null;
            setTool(PageView.HAND);
        }
        if ("select".equals(curPanel) && page.tool == PageView.SELECT) {
            curPanel = null;
            setTool(PageView.HAND);
        }
        if ("edit".equals(curPanel)) page.deselect();
        toolPanel.setVisibility(View.GONE);
        curPanel = null;
        View f = getCurrentFocus();
        if (f != null) {
            android.view.inputmethod.InputMethodManager im = (android.view.inputmethod.InputMethodManager)
                    getSystemService(INPUT_METHOD_SERVICE);
            if (im != null) im.hideSoftInputFromWindow(f.getWindowToken(), 0);
        }
    }

    private LinearLayout panelBox() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }

    /** A tappable row in a floating panel. */
    private TextView panelRow(LinearLayout box, String text, int color, View.OnClickListener l) {
        TextView row = Ui.label(this, text, 14, color);
        row.setTypeface(Ui.BOLD);
        row.setPadding(Ui.dp(this, 8), Ui.dp(this, 7), Ui.dp(this, 8), Ui.dp(this, 7));
        row.setBackground(Ui.round(Skin.alpha(Skin.TXT, 0.08f), Ui.dp(this, 14)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 4);
        box.addView(row, lp);
        row.setOnClickListener(l);
        return row;
    }

    /** A row of chips: wrapping rows are shown as they are (no sideways scrolling). */
    private View scrollRow(View content) {
        if (content instanceof Ui.Flow) return content;
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(content);
        return hs;
    }

    /** A wrapping row for chips. */
    private LinearLayout flowRow() {
        return new Ui.Flow(this);
    }

    /** The MEP button: outlined when the panel is closed, filled when it is open. */
    private void styleMepBtn(boolean open) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(Ui.dp(this, 18));
        if (open) {
            g.setColor(Ui.ACCENT);
            mepBtn.setTextColor(Ui.ON);
        } else {
            g.setColor(Ui.alpha(Ui.ACCENT, 0x26));
            g.setStroke(Ui.dp(this, 1.5f), Ui.ACCENT);
            mepBtn.setTextColor(Ui.ACCENT);
        }
        mepBtn.setBackground(g);
        mepBtn.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), 0);
    }

    private void hidePalette() {
        palette.setVisibility(View.GONE);
        styleMepBtn(false);
    }

    private void togglePalette() {
        if (palette.getVisibility() == View.VISIBLE) {
            exitSiteMode();
            hidePalette();
            return;
        }
        hideToolPanel();
        palette.setVisibility(View.VISIBLE);
        styleMepBtn(true);
        // List height: up to about half of the drawing area.
        View mid = (View) palette.getParent();
        int h = Math.min(Ui.dp(this, 330), Math.max(Ui.dp(this, 160), mid.getHeight() / 2));
        palBody.getLayoutParams().height = h;
        palBody.requestLayout();
        final float[] pos = Store.panelPos(this);
        palette.post(() -> {
            if (pos != null) placePalette(pos[0], pos[1]);
            else placePalette(mid.getWidth() - palette.getWidth() - Ui.dp(this, 10), Ui.dp(this, 78));
        });
        if (!Store.siteHintShown(this)) {
            Ui.toast(this, "Pick an item. Pipes: drag to draw (start away from the last one for a separate pipe). Fixtures: tap to place.");
            Store.setSiteHintShown(this);
        }
    }

    /** Chooses the size every new pipe or duct gets. */
    private void sizePreset() {
        final boolean duct = curKind == Marks.Run.DUCT;
        final String[] chips = Mep.sizesFor(curKind, curSys);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 20);
        box.setPadding(p, Ui.dp(this, 4), p, 0);
        final EditText size = new EditText(this);
        size.setSingleLine(true);
        size.setText(presetFor(curKind, curSys));
        size.setHint(duct ? "e.g. 600x400" : Mep.isCopper(curSys) ? "e.g. 1/4\"+1/2\"" : "e.g. \u00D850");
        box.addView(chipRow(chips, -1, v -> {
            size.setText(chips[v]);
            size.setSelection(size.length());
        }));
        box.addView(size);
        new AlertDialog.Builder(this).setTitle(duct ? "Size for new ducts" : "Size for new pipes")
                .setView(box)
                .setPositiveButton("Use", (d, w) -> applyPreset(size.getText().toString().trim()))
                .setNeutralButton("No size", (d, w) -> applyPreset(""))
                .setNegativeButton("Cancel", null).show();
    }

    private void applyPreset(String s) {
        presets.put(curKind + "_" + curSys, s);
        page.pickRunSize(s);
        runSizeBtn.setText(s.isEmpty() ? "Size \u25BE" : s + " \u25BE");
    }

    private void palClick(int i) {
        if (i == palSel) { // tapping the chosen item again puts it down
            exitSiteMode();
            return;
        }
        // A pipe being drawn is kept (if it has two points) before switching.
        if (page.drawingRun()) {
            if (page.draftPoints() >= 2) page.finishRun();
            else page.cancelRun();
            runBar.setVisibility(View.GONE);
            marksChangedUi();
        }
        PalItem it = palItems.get(i);
        if (it.kind == 2) {
            setTool(PageView.HAND);
            bHand.setOn(false);
            curSym = it.idx;
            page.symbolMode();
        } else if (it.kind == 3) {
            startRun(Marks.Run.DUCT, it.idx, true);
        } else {
            startRun(it.kind == 1 ? Marks.Run.DUCT : Marks.Run.PIPE, it.idx);
        }
        palSelect(i);
    }

    private void exitSiteMode() {
        if (page.drawingRun()) cancelRunMode();
        setTool(PageView.HAND);
    }

    @Override
    public Marks.Stamp makeSymbol() {
        if (page.tool != PageView.SYMBOL) return null;
        Marks.Stamp s = new Marks.Stamp();
        s.kind = Marks.Stamp.SYM;
        s.sym = curSym;
        s.color = Mep.symColor(curSym);
        s.th = Ui.dp(this, 11) / page.viewScale();
        return s;
    }

    private void startRun(int kind, int sys) {
        startRun(kind, sys, false);
    }

    private void startRun(int kind, int sys, boolean flex) {
        page.runFlex = flex && kind == Marks.Run.DUCT;
        setTool(PageView.HAND);
        bHand.setOn(false);
        curKind = kind;
        curSys = sys;
        lastSys[kind == Marks.Run.DUCT ? 1 : 0] = sys;
        String preset = presetFor(kind, sys);
        page.setRunSize(preset);
        runSizeBtn.setText(preset.isEmpty() ? "Size \u25BE" : preset + " \u25BE");
        page.startRun(kind, sys);
        boolean duct = kind == Marks.Run.DUCT;
        runTitle.setText(page.runFlex ? "Flexible duct (system from what it joins)"
                : duct ? Mep.DUCT_NAMES[sys] + " duct" : Mep.PIPE_NAMES[sys] + " pipe");
        runTitle.setTextColor(duct ? Mep.DUCT_COLOR[sys] : Mep.PIPE_COLOR[sys]);
        onDraftChanged(0);
        runBar.setVisibility(View.VISIBLE);
    }

    private void finishRunMode() {
        if (page.draftPoints() < 2) {
            Ui.toast(this, "Drag (or tap two points) to draw the run first");
            return;
        }
        page.finishRun();
        marksChangedUi();
        // Stay on the same system, ready for the next run. Details: double-tap the pipe.
        page.startRun(curKind, curSys);
        onDraftChanged(0);
    }

    /** The ✕ on the run bar: clears the run being drawn, or leaves pipe drawing if it is empty. */
    private void clearOrExitRun() {
        if (page.draftPoints() > 0) {
            page.startRun(curKind, curSys);
            onDraftChanged(0);
        } else {
            exitSiteMode();
        }
    }

    private void cancelRunMode() {
        page.cancelRun();
        runBar.setVisibility(View.GONE);
        bHand.setOn(true);
    }

    /** Size, tag and note for a pipe, duct, fixture or piece of equipment. */
    private void siteDialog(final Marks.Item it, final int pg) {
        final boolean isRun = it instanceof Marks.Run;
        final Marks.Run r = isRun ? (Marks.Run) it : null;
        final Marks.Stamp s = isRun ? null : (Marks.Stamp) it;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 20);
        box.setPadding(p, 0, p, 0);

        final int[] sys = {isRun ? r.clampSys() : 0};
        final HorizontalScrollView sizeChips = new HorizontalScrollView(this);
        sizeChips.setHorizontalScrollBarEnabled(false);
        final EditText size = new EditText(this);
        if (isRun) {
            box.addView(dialogCaption("System"));
            final int[] order;
            if (r.kind == Marks.Run.DUCT) {
                order = new int[Mep.DUCT_NAMES.length];
                for (int i = 0; i < order.length; i++) order[i] = i;
            } else {
                // The offered pipes, plus this pipe's own system if it is an older one (e.g. CHW).
                boolean listed = false;
                for (int v : Mep.PANEL_PIPES) listed |= v == sys[0];
                order = listed ? Mep.PANEL_PIPES.clone()
                        : java.util.Arrays.copyOf(Mep.PANEL_PIPES, Mep.PANEL_PIPES.length + 1);
                if (!listed) order[order.length - 1] = sys[0];
            }
            String[] names = new String[order.length];
            int selPos = 0;
            for (int i = 0; i < order.length; i++) {
                names[i] = r.kind == Marks.Run.DUCT ? Mep.DUCT_NAMES[order[i]] : Mep.PIPE_SHORT[order[i]];
                if (order[i] == sys[0]) selPos = i;
            }
            box.addView(chipRow(names, selPos, v -> {
                sys[0] = order[v];
                fillSizeChips(sizeChips, size, Mep.sizesFor(r.kind, sys[0]));
            }));
        }

        box.addView(dialogCaption(isRun ? "Size"
                : "Size / capacity"));
        size.setSingleLine(true);
        size.setText(isRun ? r.size : s.size);
        size.setHint(isRun ? (r.kind == Marks.Run.DUCT ? "e.g. 600x400" : "e.g. \u00D850 or 1/4\"+1/2\"") : "e.g. 2 TR, 600x600");
        box.addView(size);
        if (isRun) {
            fillSizeChips(sizeChips, size, Mep.sizesFor(r.kind, sys[0]));
            box.addView(sizeChips);
        }

        box.addView(dialogCaption("Tag"));
        final EditText tag = new EditText(this);
        tag.setSingleLine(true);
        tag.setText(isRun ? r.tag : s.tag);
        tag.setHint(isRun ? "e.g. P-12" : "e.g. FCU-01");
        box.addView(tag);

        box.addView(dialogCaption("Note"));
        final EditText note = new EditText(this);
        note.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        note.setMinLines(2);
        note.setMaxLines(6);
        note.setText(isRun ? r.note : s.note);
        note.setHint("e.g. runs above false ceiling, 300 mm lower than design");
        box.addView(note);

        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(box);
        String title = isRun ? r.describe() : Mep.SYM_NAMES[Math.max(0, Math.min(Mep.SYM_NAMES.length - 1, s.sym))];
        new AlertDialog.Builder(this).setTitle(title).setView(sv)
                .setPositiveButton("Done", (d, w) -> {
                    if (isRun) {
                        r.sys = sys[0];
                        r.size = size.getText().toString().trim();
                        page.sizeToWidth(r);
                        r.tag = tag.getText().toString().trim();
                        r.note = note.getText().toString().trim();
                    } else {
                        s.size = size.getText().toString().trim();
                        s.tag = tag.getText().toString().trim();
                        s.note = note.getText().toString().trim();
                    }
                    page.refresh();
                    marksChangedUi();
                })
                .setNeutralButton("Delete", (d, w) -> {
                    if (pg == pageIndex) page.eraseItems(java.util.Collections.singletonList(it));
                    else marks.remove(pg, it);
                    page.refresh();
                    marksChangedUi();
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void fillSizeChips(HorizontalScrollView holder, final EditText size, final String[] chips) {
        holder.removeAllViews();
        holder.addView(chipRow(chips, -1, v -> {
            size.setText(chips[v]);
            size.setSelection(size.length());
        }));
    }

    /** Every pipe, duct, fixture and piece of equipment in the file, with its details. */
    private void siteList() {
        final ArrayList<Object[]> items = marks.siteItems();
        if (items.isEmpty()) {
            Ui.toast(this, "No site items yet");
            return;
        }
        String[] rows = new String[items.size()];
        for (int i = 0; i < rows.length; i++) {
            Object[] row = items.get(i);
            Marks.Item it = (Marks.Item) row[1];
            int num = (Integer) row[2];
            StringBuilder sb = new StringBuilder();
            if (num > 0) sb.append('(').append(num).append(")  ");
            sb.append(Mep.describe(it));
            String sz = Mep.sizeOf(it).trim(), tg = Mep.tagOf(it).trim(), nt = Mep.noteOf(it).trim();
            if (!sz.isEmpty()) sb.append("  ").append(sz);
            if (!tg.isEmpty()) sb.append("  \u00B7  ").append(tg);
            if (pageCount > 1) sb.append("  \u00B7  p.").append((Integer) row[0] + 1);
            if (!nt.isEmpty()) sb.append("\n").append(nt);
            rows[i] = sb.toString();
        }
        new AlertDialog.Builder(this).setTitle("Site items")
                .setItems(rows, (d, w) -> {
                    Object[] row = items.get(w);
                    int pg = (Integer) row[0];
                    if (pg != pageIndex) go(pg);
                    editPanel((Marks.Item) row[1]);
                })
                .setNegativeButton("Close", null).show();
    }

    @Override
    public void onEditStamp(final Marks.Stamp s) {
        editPanel(s);
    }

    @Override
    public void onTapItem(Marks.Item it) {
        if (it == null) {
            if ("edit".equals(curPanel)) hideToolPanel();
            return;
        }
        editPanel(it);
    }

    // ---- dimensions and drawing scale ----

    @Override
    public String dimText(Marks.Dim d) {
        if (!d.text.trim().isEmpty()) return d.text.trim();
        float mm = marks.scaleOf(pageIndex);
        if (mm <= 0) return "set scale";
        return Marks.fmtLen(d.lengthPage() * mm, Store.dimMetres(this));
    }

    /** A length on this page, in real units, or null when the page has no scale. */
    private String realLength(float pageLen) {
        float mm = marks.scaleOf(pageIndex);
        return mm <= 0 ? null : Marks.fmtLen(pageLen * mm, Store.dimMetres(this)) + (Store.dimMetres(this) ? "" : " mm");
    }

    /** "1:100" style description of this page's scale (PDF pages, which are in points). */
    private String scaleText() {
        float mm = marks.scaleOf(pageIndex);
        if (mm <= 0) return "Not set";
        if (cad != null) return "Set (" + Marks.fmtLen(1000 / mm, false) + " page units per metre)";
        float n = mm / (25.4f / 72f);
        return "1:" + Math.round(n) + " (on this page size)";
    }

    /** The Scale panel: calibrate on the drawing, or pick the paper scale / drawing units. */
    private void scalePanel() {
        LinearLayout box = panelBox();
        box.addView(dialogCaption("Scale of this page: " + scaleText()));
        panelRow(box, "\u21D4  Calibrate: drag along a known length", Ui.ACCENT, v -> {
            setTool(PageView.CAL);
            Ui.toast(this, "Drag along a length you know (e.g. a grid dimension)");
        });
        if (cad == null) {
            box.addView(dialogCaption("Or the paper scale of this drawing"));
            final int[] scales = {10, 20, 25, 50, 75, 100, 125, 200, 250, 500, 1000};
            String[] names = new String[scales.length];
            for (int i = 0; i < scales.length; i++) names[i] = "1:" + scales[i];
            box.addView(scrollRow(chipRow(names, -1, v -> {
                marks.setScale(pageIndex, scales[v] * 25.4f / 72f);
                saveMarks();
                page.refresh();
                scalePanel();
            })));
        } else {
            box.addView(dialogCaption("Or the units the drawing was drawn in"));
            box.addView(chipRow(new String[]{"Millimetres", "Centimetres", "Metres"}, -1, v -> {
                float per = v == 0 ? 1 : v == 1 ? 10 : 1000;
                marks.setScale(pageIndex, cad.drawUnitsPerPageUnit * per);
                saveMarks();
                page.refresh();
                scalePanel();
            }));
        }
        if (marks.scaleOf(pageIndex) > 0) {
            TextView clear = Ui.label(this, "Remove the scale", 13, Ui.DIM);
            clear.setPadding(Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 4));
            clear.setOnClickListener(v -> {
                marks.setScale(pageIndex, 0);
                saveMarks();
                page.refresh();
                scalePanel();
            });
            box.addView(clear);
        }
        showToolPanel("scale", "Scale", box);
    }

    /** The Dim panel: what new dimensions look like. */
    private void dimPanel() {
        LinearLayout box = panelBox();
        box.addView(dialogCaption(marks.scaleOf(pageIndex) > 0
                ? "Drag between two points to add a dimension. Tap one to edit it."
                : "This page has no scale yet \u2014 set it with the Scale button to see real lengths."));
        box.addView(dialogCaption("Measure"));
        box.addView(chipRow(new String[]{"\u2194 Length", "\u2195 Pipe / duct width"}, page.dimWidth ? 1 : 0, v -> {
            page.dimWidth = v == 1;
            if (v == 1) Ui.toast(this, "Touch a pipe or duct, slide along it to place, lift");
        }));
        box.addView(dialogCaption("Line ends"));
        box.addView(chipRow(new String[]{"\u2215 Ticks", "\u25C0\u25B6 Arrows", "\u25CF Dots"},
                Store.dimHead(this), v -> {
                    Store.setDimHead(this, v);
                    page.dimHead = v;
                }));
        box.addView(dialogCaption("Color"));
        box.addView(colorRow(Store.dimColor(this), c -> {
            Store.setDimColor(this, c);
            page.dimColor = c;
        }, false));
        box.addView(dialogCaption("Show lengths in"));
        box.addView(chipRow(new String[]{"mm", "m"}, Store.dimMetres(this) ? 1 : 0, v -> {
            Store.setDimMetres(this, v == 1);
            page.refresh();
        }));
        showToolPanel("dim", "Dimension", box);
    }

    @Override
    public void onCalibrate(final float pageLen) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 20);
        box.setPadding(p, Ui.dp(this, 4), p, 0);
        final EditText len = new EditText(this);
        len.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        len.setHint("e.g. 5000");
        box.addView(len);
        final int[] unit = {0};
        box.addView(chipRow(new String[]{"mm", "cm", "m"}, 0, v -> unit[0] = v));
        new AlertDialog.Builder(this).setTitle("Real length of the line you drew").setView(box)
                .setPositiveButton("Set scale", (d, w) -> {
                    try {
                        float v = Float.parseFloat(len.getText().toString().trim().replace(',', '.'));
                        float mm = v * (unit[0] == 0 ? 1 : unit[0] == 1 ? 10 : 1000);
                        if (mm > 0 && pageLen > 0) {
                            marks.setScale(pageIndex, mm / pageLen);
                            Ui.toast(this, "Scale set: " + scaleText());
                        }
                    } catch (Exception e) {
                        Ui.toast(this, "Type the length as a number");
                    }
                    saveMarks();
                    setTool(PageView.HAND);
                    page.refresh();
                    scalePanel();
                })
                .setNegativeButton("Cancel", (d, w) -> setTool(PageView.HAND))
                .show();
    }

    @Override
    public Marks.Run newConnectedRun(Marks.Stamp from) {
        int[] opts = Mep.connectionsOf(from.sym);
        if (opts.length == 0) return null;
        int c = page.plusFor == from && page.plusCode >= 0 ? page.plusCode : opts[0];
        Marks.Run r = new Marks.Run();
        r.kind = c >= 100 ? Marks.Run.DUCT : Marks.Run.PIPE;
        r.flex = c >= 200;
        r.sys = c >= 200 ? c - 200 : c >= 100 ? c - 100 : c;
        r.size = presetFor(r.kind, r.sys);
        r.w = page.newRunW(r.kind);
        r.th = Ui.dp(this, 11) / page.viewScale();
        // from a valve / pump / unit already on a pipe: the same size and thickness as that pipe
        Marks.Run near = page.runTouching(from, r.kind, r.sys);
        if (near != null) {
            r.w = near.w;
            r.th = near.th;
            if (near.clampSys() == r.sys && !near.size.trim().isEmpty()) r.size = near.size;
        }
        return r;
    }

    @Override
    public void onPenSeen() {
        Store.setPenSeen(this, true);
        Ui.toast(this, "Pen found: the pen draws, fingers move, zoom and turn pages");
    }

    @Override
    public void onPlusTap() {
        Ui.toast(this, "Drag the + out to draw a pipe or duct from this item");
    }

    /** The + on a unit tapped: pick which pipe / duct to draw from it (then drag the + out). */
    @Override
    public void onPlusPick(final Marks.Stamp s) {
        final int[] opts = Mep.connectionsOf(s.sym);
        if (opts.length == 0) return;
        if (opts.length == 1) {
            onPlusTap();
            return;
        }
        String[] names = new String[opts.length];
        for (int i = 0; i < opts.length; i++) names[i] = Mep.connectionName(opts[i]);
        int cur = 0;
        if (page.plusFor == s) for (int i = 0; i < opts.length; i++) if (opts[i] == page.plusCode) cur = i;
        LinearLayout box = panelBox();
        box.addView(dialogCaption("Pick one, then drag the + out from the unit to draw it."));
        box.addView(chipRow(names, cur, v -> {
            page.plusFor = s;
            page.plusCode = opts[v];
            Ui.toast(this, Mep.connectionName(opts[v]) + ": drag the + out");
        }));
        showToolPanel("plus", "Connect " + Mep.SYM_SHORT[Math.max(0, Math.min(Mep.SYM_SHORT.length - 1, s.sym))], box);
    }

    // ---- editing anything already on the page (opened by tapping it) ----

    private interface TextChange {
        void changed(String s);
    }

    private EditText liveField(LinearLayout box, String value, String hint, boolean multi,
                               final TextChange cb) {
        final EditText e = new EditText(this);
        e.setText(value);
        e.setHint(hint);
        e.setTextSize(14);
        e.setMinHeight(0);
        e.setMinimumHeight(0);
        e.setPadding(Ui.dp(this, 4), Ui.dp(this, 6), Ui.dp(this, 4), Ui.dp(this, 6));
        if (multi) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            e.setMaxLines(5);
        } else {
            e.setSingleLine(true);
        }
        e.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void afterTextChanged(android.text.Editable s) {
                cb.changed(s.toString());
            }
        });
        box.addView(e);
        return e;
    }

    /** Applies a change to an item on the page straight away. */
    private void changed(Marks.Item it) {
        if (it instanceof Marks.Stamp && ((Marks.Stamp) it).kind == Marks.Stamp.TEXT) {
            page.stampReshaped((Marks.Stamp) it);
        } else {
            page.refresh();
        }
        marksChangedUi();
    }

    /** The pipe / duct open in the edit panel, and its size when opened (for reducers). */
    private Marks.Run editRun;
    private String editRunSize;
    /** Pipes / ducts whose size was changed from the Select panel. */
    private final java.util.LinkedHashSet<Marks.Run> selSized = new java.util.LinkedHashSet<>();

    /** After editing a pipe / duct: put in or take out reducers where it joins others. */
    private void flushEditRun() {
        if (editRun != null) {
            boolean sizeChanged = !editRun.size.equals(editRunSize);
            if (sizeChanged) page.sizeToWidth(editRun);
            page.updateReducers(editRun, sizeChanged);
            editRun = null;
        }
        if (!selSized.isEmpty()) {
            for (Marks.Run r : selSized) page.updateReducers(r, true);
            selSized.clear();
        }
    }

    private void editPanel(final Marks.Item it) {
        flushEditRun();
        if (it instanceof Marks.Stroke) {
            strokePanel((Marks.Stroke) it);
            return;
        }
        if (it instanceof Marks.Run) {
            editRun = (Marks.Run) it;
            editRunSize = editRun.size;
        }
        LinearLayout box = panelBox();
        String title = "Edit";
        boolean site = Marks.isSite(it);
        if (it instanceof Marks.Dim) {
            final Marks.Dim d = (Marks.Dim) it;
            title = "Dimension";
            final float mm = marks.scaleOf(pageIndex);
            final String measured = mm > 0 ? Marks.fmtLen(d.lengthPage() * mm, Store.dimMetres(this)) : "";
            boolean typed = !d.text.trim().isEmpty();
            box.addView(dialogCaption(mm <= 0
                    ? "No scale on this page yet \u2014 set it with the Scale button to see the real length."
                    : typed ? "Showing your own text \u00B7 real length: " + measured
                    : "Showing the real length"));
            box.addView(dialogCaption("Number / text on the dimension"));
            final EditText numField = liveField(box, typed ? d.text : measured,
                    "e.g. 4250 or \u00B1 3.20 m", false, t -> {
                        // Typing the measured value again (or clearing) means "the real length".
                        String v = t.trim();
                        d.text = v.isEmpty() || v.equals(measured) ? "" : v;
                        changed(d);
                    });
            numField.setSelectAllOnFocus(true);
            if (mm > 0 && typed) {
                panelRow(box, "\u21BA  Back to the real length (" + measured + ")", Ui.ACCENT, v -> {
                    d.text = "";
                    changed(d);
                    editPanel(d);
                });
            }
            panelRow(box, d.off != 0 ? "\u21C5  Flip to the other side" : "\u21C5  Move off the line", Ui.TEXT, v -> {
                d.off = d.off != 0 ? -d.off : Ui.dp(this, 22) / page.viewScale();
                changed(d);
            });
            box.addView(dialogCaption("Or drag the blue \u21C5 handle: tap = other side, drag = nearer / farther."));
            box.addView(dialogCaption("Line ends"));
            box.addView(chipRow(new String[]{"\u2215 Ticks", "\u25C0\u25B6 Arrows", "\u25CF Dots"}, d.head, v -> {
                d.head = v;
                changed(d);
            }));
            box.addView(dialogCaption("Color"));
            box.addView(colorRow(d.color, c -> {
                d.color = c;
                changed(d);
            }, false));
        } else if (it instanceof Marks.Fit) {
            final Marks.Fit f = (Marks.Fit) it;
            title = f.type == Marks.Fit.CROSS ? "Cross" : f.type == Marks.Fit.TEE ? (f.deg == 90 ? "Tee" : f.deg + "\u00B0 lateral")
                    : f.type == Marks.Fit.TAKEOFF ? "Take-off"
                    : f.type == Marks.Fit.REDUCER ? "Reducer" : "Elbow " + f.deg + "\u00B0";
            box.addView(dialogCaption(f.describe()));
            if (f.type == Marks.Fit.TAKEOFF) {
                panelRow(box, "\u21C4  Flip direction (which way it faces the air)", Ui.ACCENT, v -> {
                    marks.flipFit(marks.pageOf(f), f);
                    changed(f);
                });
            }
            box.addView(dialogCaption("Colour"));
            box.addView(colorRow(f.color(), c -> {
                f.col = c;
                changed(f);
            }, false));
            box.addView(dialogCaption("Size"));
            liveField(box, f.size, "e.g. \u00D850", false, t -> {
                f.size = t.trim();
                changed(f);
            });
            box.addView(dialogCaption("Tag"));
            liveField(box, f.tag, "e.g. EL-01", false, t -> {
                f.tag = t.trim();
                changed(f);
            });
            box.addView(dialogCaption("Note"));
            liveField(box, f.note, "e.g. long radius", true, t -> {
                f.note = t.trim();
                changed(f);
            });
        } else if (site) {
            title = siteEditor(box, it);
        } else if (it instanceof Marks.Stamp) {
            final Marks.Stamp s = (Marks.Stamp) it;
            switch (s.kind) {
                case Marks.Stamp.ROOM:
                    title = "Room";
                    roomEditor(box, s);
                    break;
                case Marks.Stamp.TEXT:
                    title = s.dfmt >= 0 ? "Date" : "Text";
                    textEditor(box, s);
                    break;
                case Marks.Stamp.TICK: {
                    title = "Tick";
                    box.addView(dialogCaption("Mark"));
                    box.addView(chipRow(new String[]{"\u2713 Green", "\u2713 Red", "\u2715 Red"},
                            Math.max(0, s.tick - 1), v -> {
                                s.tick = v + 1;
                                changed(s);
                            }));
                    final CheckBox sq = new CheckBox(this);
                    sq.setText("Inside a square");
                    sq.setTextColor(Ui.TEXT);
                    sq.setChecked(s.boxed);
                    sq.setOnCheckedChangeListener((b, on) -> {
                        s.boxed = on;
                        page.stampReshaped(s);
                    });
                    box.addView(sq);
                    break;
                }
                case Marks.Stamp.RECT:
                case Marks.Stamp.OVAL:
                    title = Review.isComment(s) ? "Comment " + s.tag : s.cloud ? "Cloud" : s.kind == Marks.Stamp.RECT ? "Rectangle" : "Oval";
                    if (s.cloud) {
                        box.addView(dialogCaption("Comment (goes on the comment sheet)"));
                        liveField(box, s.note, "What's wrong / what to do", true, t -> {
                            s.note = t;
                            if (!t.trim().isEmpty() && (s.tag == null || !s.tag.startsWith(Review.TAG))) s.tag = Review.TAG + nextComment();
                            changed(s);
                        });
                    }
                    box.addView(dialogCaption("Color"));
                    box.addView(colorRow(s.color, c -> {
                        s.color = c;
                        changed(s);
                    }, false));
                    box.addView(dialogCaption("Line thickness"));
                    box.addView(scrollRow(chipRow(THICK_NAMES, levelOf(s), v -> {
                        s.lw = thickness(v);
                        Store.setShapeLevel(this, v);
                        changed(s);
                    })));
                    box.addView(dialogCaption("Drag the orange corner to change width and height."));
                    break;
                case Marks.Stamp.SIG:
                    title = "Signature";
                    box.addView(dialogCaption("Drag to move, orange corner to resize."));
                    panelRow(box, "Replace signature image\u2026", Ui.TEXT, v -> pickSig());
                    break;
            }
        }
        if (it instanceof Marks.Stamp && ((Marks.Stamp) it).kind != Marks.Stamp.ROOM) {
            final Marks.Stamp rs = (Marks.Stamp) it;
            box.addView(dialogCaption("Rotate (or drag the blue handle)"));
            final float[] steps = {Float.NaN, -15, 15, 0, 90, 180, 270};
            box.addView(scrollRow(chipRow(new String[]{"\u21BA 15\u00B0", "\u21BB 15\u00B0", "0\u00B0",
                    "90\u00B0", "180\u00B0", "270\u00B0"}, -1, v -> {
                float val = steps[v + 1];
                if (v <= 1) rs.rot = (((rs.rot + val) % 360f) + 360f) % 360f;
                else rs.rot = val;
                page.rememberSym(rs);
                changed(rs);
            })));
        }
        TextView del = panelRow(box, "\u2715  Delete", Skin.RED, v -> {
            int pg = marks.pageOf(it);
            if (pg == pageIndex) page.eraseItems(java.util.Collections.singletonList(it));
            else if (pg >= 0) marks.remove(pg, it);
            page.refresh();
            marksChangedUi();
            hideToolPanel();
        });
        ((LinearLayout.LayoutParams) del.getLayoutParams()).topMargin = Ui.dp(this, 14);
        showToolPanel("edit", title, box, true); // editing never closes the MEP panel
    }

    private void textEditor(LinearLayout box, final Marks.Stamp s) {
        if (s.dfmt >= 0) {
            box.addView(dialogCaption("Format"));
            for (int i = 0; i < DATE_FORMATS.length; i++) {
                final int fi = i;
                TextView row = panelRow(box, formatDate(i, s.when), i == s.dfmt ? Ui.ACCENT : Ui.TEXT, v -> {
                    s.dfmt = fi;
                    s.text = formatDate(fi, s.when);
                    changed(s);
                    editPanel(s);
                });
                row.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            }
        } else {
            box.addView(dialogCaption("Text"));
            liveField(box, s.text, "Text", true, t -> {
                if (t.trim().isEmpty()) return;
                s.text = t.trim();
                changed(s);
            });
            box.addView(dialogCaption("Font"));
            box.addView(scrollRow(chipRow(new String[]{"Simple", "Serif", "Typewriter", "Handwriting"},
                    s.font, v -> {
                        s.font = v;
                        changed(s);
                    })));
            box.addView(dialogCaption("Mark beside the text"));
            box.addView(scrollRow(chipRow(new String[]{"None", "\u2713 Green", "\u2713 Red", "\u2715 Red"},
                    s.tick, v -> {
                        s.tick = v;
                        changed(s);
                    })));
        }
        box.addView(dialogCaption("Color"));
        box.addView(colorRow(s.color, c -> {
            s.color = c;
            changed(s);
        }, false));
        final CheckBox framed = new CheckBox(this);
        framed.setText("Frame around it");
        framed.setTextColor(Ui.TEXT);
        framed.setChecked(s.boxed);
        framed.setOnCheckedChangeListener((b, on) -> {
            s.boxed = on;
            changed(s);
        });
        box.addView(framed);
    }

    /** Fields for a pipe, duct, fixture or piece of equipment. Returns the panel title. */
    private String siteEditor(LinearLayout box, final Marks.Item it) {
        final boolean isRun = it instanceof Marks.Run;
        final Marks.Run r = isRun ? (Marks.Run) it : null;
        final Marks.Stamp s = isRun ? null : (Marks.Stamp) it;
        final HorizontalScrollView sizeChips = new HorizontalScrollView(this);
        sizeChips.setHorizontalScrollBarEnabled(false);
        final EditText[] sizeField = new EditText[1];
        if (!isRun && s.kind == Marks.Stamp.SYM) {
            box.addView(dialogCaption("Colour"));
            box.addView(colorRow(s.color, c -> {
                s.color = c;
                changed(s);
            }, false));
        }
        if (!isRun && s.kind == Marks.Stamp.SYM && Mep.connectionsOf(s.sym).length > 1) {
            // what a drag from its edge draws
            final int[] opts = Mep.connectionsOf(s.sym);
            String[] names = new String[opts.length];
            for (int i = 0; i < opts.length; i++) names[i] = Mep.connectionName(opts[i]);
            int cur = 0;
            if (page.plusFor == s) for (int i = 0; i < opts.length; i++) if (opts[i] == page.plusCode) cur = i;
            box.addView(dialogCaption("Drag from its edge to draw"));
            box.addView(chipRow(names, cur, v -> {
                page.plusFor = s;
                page.plusCode = opts[v];
            }));
        }
        if (!isRun && s.kind == Marks.Stamp.SYM && Mep.flowOf(s.sym) != 0) {
            // which way the air goes (arrows on the symbol)
            boolean usualOut = Mep.flowOf(s.sym) > 0;
            boolean out = usualOut != (s.flow == 1);
            box.addView(dialogCaption("Air"));
            box.addView(chipRow(new String[]{"\u2197 Out (supply)", "\u2199 In (return / intake)"}, out ? 0 : 1, v -> {
                boolean wantOut = v == 0;
                s.flow = wantOut == usualOut ? 0 : 1;
                changed(s);
            }));
            if (Mep.connectOf(s.sym) >= 100) {
                panelRow(box, "\u223F  Connect to nearest duct with a flexible", Ui.ACCENT, v -> {
                    if (page.connectFlex(s)) {
                        marksChangedUi();
                        hideToolPanel();
                    } else {
                        Ui.toast(this, "No duct on this page to connect to");
                    }
                });
            }
        }
        if (isRun) {
            final int[] order;
            if (r.kind == Marks.Run.DUCT) {
                order = new int[Mep.DUCT_NAMES.length];
                for (int i = 0; i < order.length; i++) order[i] = i;
            } else {
                int cur = r.clampSys();
                boolean listed = false;
                for (int v : Mep.PANEL_PIPES) listed |= v == cur;
                order = listed ? Mep.PANEL_PIPES.clone()
                        : java.util.Arrays.copyOf(Mep.PANEL_PIPES, Mep.PANEL_PIPES.length + 1);
                if (!listed) order[order.length - 1] = cur;
            }
            String[] names = new String[order.length];
            int selPos = 0;
            for (int i = 0; i < order.length; i++) {
                names[i] = r.kind == Marks.Run.DUCT ? Mep.DUCT_NAMES[order[i]] : Mep.PIPE_SHORT[order[i]];
                if (order[i] == r.clampSys()) selPos = i;
            }
            box.addView(dialogCaption("System"));
            box.addView(scrollRow(chipRow(names, selPos, v -> {
                r.sys = order[v];
                changed(r);
                fillSizeChips(sizeChips, sizeField[0], Mep.sizesFor(r.kind, r.sys));
            })));
            thicknessRow(box, java.util.Collections.singletonList(r));
            // colour: this one only, or the whole system
            box.addView(dialogCaption("Colour of this one"));
            box.addView(colorRow(r.color(), c -> {
                r.col = c;
                for (Marks.Item fi : page.fitsOf(r)) ((Marks.Fit) fi).col = c;
                changed(r);
            }, false));
            final boolean ductK = r.kind == Marks.Run.DUCT;
            final int sysK = r.clampSys();
            String sysName = ductK ? Mep.DUCT_NAMES[sysK] + " ducts" : Mep.PIPE_NAMES[sysK] + " pipes";
            box.addView(dialogCaption("Colour of all " + sysName));
            box.addView(colorRow((ductK ? Mep.DUCT_COLOR : Mep.PIPE_COLOR)[sysK], c -> {
                Store.setSysColor(this, ductK ? 1 : 0, sysK, c);
                Mep.loadColors(this);
                r.col = 0;
                for (Marks.Item fi : page.fitsOf(r)) ((Marks.Fit) fi).col = 0;
                page.refresh();
                if (palette != null) palette.invalidate();
                changed(r);
            }, false));
            LinearLayout rs = flowRow();
            miniChip(rs, "\u21BA Default colours", Ui.TEXT, v -> {
                Store.setSysColor(this, ductK ? 1 : 0, sysK, 0);
                Mep.loadColors(this);
                r.col = 0;
                for (Marks.Item fi : page.fitsOf(r)) ((Marks.Fit) fi).col = 0;
                page.refresh();
                changed(r);
            });
            box.addView(rs);
            box.addView(dialogCaption("Change it to"));
            int curType = r.kind == Marks.Run.PIPE ? 1 : r.flex ? 3 : 2;
            box.addView(chipRow(new String[]{"Polyline", "Pipe", "Duct", "\u223F Flexible duct"}, curType, v -> {
                if (v == curType) return;
                int kind = v == 1 ? Marks.Run.PIPE : Marks.Run.DUCT;
                boolean sameKind = v != 0 && kind == r.kind;
                int sys = sameKind ? r.sys : lastSys[kind == Marks.Run.DUCT ? 1 : 0];
                editRun = null; // it is being replaced
                page.changeRunType(r, v, sys, presetFor(kind, sys));
                marksChangedUi();
                hideToolPanel();
            }));
        }
        if (isRun) {
            String real = realLength(r.lengthPage());
            if (real != null) box.addView(dialogCaption("Length: " + real));
            panelRow(box, "\u21D4  Dimension this " + (r.kind == Marks.Run.DUCT ? "duct" : "pipe"), Ui.ACCENT, v -> {
                Marks.Dim d = page.addDimFor(r);
                if (d != null) {
                    marksChangedUi();
                    editPanel(d);
                }
            });
        }
        box.addView(dialogCaption("Size"));
        sizeField[0] = liveField(box, isRun ? r.size : s.size,
                isRun ? (r.kind == Marks.Run.DUCT ? "e.g. 600x400" : "e.g. \u00D850 or 1/4\"+1/2\"")
                        : "e.g. 2 TR, 600x600", false, t -> {
                    if (isRun) {
                        r.size = t.trim();
                        page.sizeToWidth(r); // drawn to its new size straight away
                    } else s.size = t.trim();
                    changed(it);
                });
        if (isRun) {
            fillSizeChips(sizeChips, sizeField[0], Mep.sizesFor(r.kind, r.sys));
            box.addView(sizeChips);
        }
        box.addView(dialogCaption("Tag"));
        liveField(box, isRun ? r.tag : s.tag, isRun ? "e.g. P-12" : "e.g. FCU-01", false, t -> {
            if (isRun) r.tag = t.trim();
            else s.tag = t.trim();
            changed(it);
        });
        box.addView(dialogCaption("Note"));
        liveField(box, isRun ? r.note : s.note, "e.g. runs above false ceiling", true, t -> {
            if (isRun) r.note = t.trim();
            else s.note = t.trim();
            changed(it);
        });
        return isRun ? r.describe()
                : Mep.SYM_NAMES[Math.max(0, Math.min(Mep.SYM_NAMES.length - 1, s.sym))];
    }

    private void onEditStampOld(final Marks.Stamp s) {
        if (s.kind == Marks.Stamp.RECT || s.kind == Marks.Stamp.OVAL) {
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            int pp = Ui.dp(this, 20);
            box.setPadding(pp, pp, pp, 0);
            final int[] color = {s.color};
            box.addView(dialogCaption("Color"));
            box.addView(colorRow(s.color, c -> color[0] = c, false));
            final int[] level = {levelOf(s)};
            box.addView(dialogCaption("Line thickness"));
            box.addView(chipRow(THICK_NAMES, level[0], v -> level[0] = v));
            new AlertDialog.Builder(this).setTitle("Edit shape").setView(box)
                    .setPositiveButton("Done", (d, w) -> {
                        s.color = color[0];
                        s.lw = thickness(level[0]);
                        Store.setShapeLevel(this, level[0]);
                        page.refresh();
                    })
                    .setNegativeButton("Cancel", null).show();
            return;
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 20);
        box.setPadding(p, Ui.dp(this, 8), p, 0);

        final EditText text = new EditText(this);
        text.setText(s.text);
        text.setMinLines(1);
        text.setMaxLines(6);
        box.addView(text);

        final int[] font = {s.font};
        box.addView(dialogCaption("Font"));
        box.addView(chipRow(new String[]{"Simple", "Serif", "Typewriter", "Handwriting"}, s.font,
                v -> font[0] = v));

        box.addView(dialogCaption("Color"));
        final int[] color = {s.color};
        box.addView(colorRow(s.color, c -> color[0] = c, false));

        final int[] tick = {s.tick};
        box.addView(dialogCaption("Mark beside the text"));
        box.addView(chipRow(new String[]{"None", "✓ Green", "✓ Red", "✕ Red"}, s.tick,
                v -> tick[0] = v));

        final CheckBox boxed = new CheckBox(this);
        boxed.setText("Draw a frame around it");
        boxed.setChecked(s.boxed);
        box.addView(boxed);

        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(box);
        new AlertDialog.Builder(this).setTitle("Edit").setView(sv)
                .setPositiveButton("Done", (d, w) -> {
                    String t = text.getText().toString().trim();
                    if (!t.isEmpty()) s.text = t;
                    s.font = font[0];
                    s.color = color[0];
                    s.tick = tick[0];
                    s.boxed = boxed.isChecked();
                    page.stampReshaped(s);
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void go(int index) {
        if (pageCount <= 0) return;
        // (pipe drawing carries on onto the new page)
        index = Math.max(0, Math.min(pageCount - 1, index));
        pageIndex = index;
        pageLabel.setText((index + 1) + " / " + pageCount);
        Store.setLastPage(this, fileKey, index);
        renderer.loadPage(index);
    }

    private void askPage() {
        if (pageCount <= 1) return;
        final EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setHint("1 – " + pageCount);
        new AlertDialog.Builder(this).setTitle("Go to page").setView(e)
                .setPositiveButton("Go", (d, w) -> {
                    try {
                        go(Integer.parseInt(e.getText().toString().trim()) - 1);
                    } catch (Exception ignored) {
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }

    // ---- pen settings ----

    /** The last of pen / marker / eraser used, so the Pen button brings it back. */
    private int lastPenTool = PageView.PEN;

    private void penDialog() {
        final boolean hi = page.tool == PageView.HI;
        LinearLayout box = panelBox();
        // Pen / Marker / Eraser switch
        final int[] tools = {PageView.PEN, PageView.HI, PageView.ERASER};
        int cur0 = page.tool == PageView.HI ? 1 : page.tool == PageView.ERASER ? 2 : 0;
        box.addView(scrollRow(chipRow(new String[]{"\u270E Pen", "\u2585 Marker", "\u232B Eraser", "\u2571 Polyline"}, cur0, v -> {
            if (v == 3) {
                polyPanel();
                return;
            }
            setTool(tools[v]);
            lastPenTool = tools[v];
            penDialog();
        })));
        lastPenTool = tools[cur0];
        if (page.tool == PageView.ERASER) {
            box.addView(dialogCaption("Drag over pen lines, pipes, ducts or dimensions to erase them."));
            showToolPanel("pen", "Eraser", box);
            return;
        }
        box.addView(dialogCaption("Color"));
        box.addView(colorRow(hi ? page.hiColor : page.penColor, c -> {
            if (page.tool == PageView.HI) page.hiColor = c;
            else {
                page.penColor = c;
                Store.setStampColor(this, c);
            }
        }, hi));
        final float[] widths = hi ? new float[]{10, 16, 26} : new float[]{2, 3.2f, 5.5f};
        float cur = hi ? page.hiWidthPx : page.penWidthPx;
        int sel = 1;
        for (int i = 0; i < 3; i++) if (Math.abs(cur - Ui.dp(this, widths[i])) < Ui.dp(this, 1)) sel = i;
        box.addView(dialogCaption("Thickness"));
        box.addView(chipRow(new String[]{"Thin", "Medium", "Thick"}, sel, v -> {
            if (page.tool == PageView.HI) page.hiWidthPx = Ui.dp(this, widths[v]);
            else page.penWidthPx = Ui.dp(this, widths[v]);
        }));
        showToolPanel("pen", hi ? "Marker" : "Pen", box);
    }

    private interface ColorPick {
        void pick(int c);
    }

    /** Color dots that share the row's width evenly, so they always fit the dialog. */
    private LinearLayout colorRow(int current, final ColorPick cb, boolean hi) {
        final LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        final int[] colors = hi ? new int[]{0xFFFFEB3B, 0xFF69F0AE, 0xFF40C4FF, 0xFFFF8A80}
                : COLORS;
        int size = Ui.dp(this, 24);
        for (int i = 0; i < colors.length; i++) {
            final int c = colors[i];
            final int idx = i;
            FrameLayout cell = new FrameLayout(this);
            View v = new View(this);
            v.setBackground(Ui.dot(c, c == current ? Ui.dp(this, 3) : Ui.dp(this, 1),
                    c == current ? Ui.ACCENT : 0x33000000));
            FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(size, size);
            dlp.gravity = Gravity.CENTER;
            cell.addView(v, dlp);
            row.addView(cell, new LinearLayout.LayoutParams(0, Ui.dp(this, 34), 1f));
            cell.setOnClickListener(x -> {
                cb.pick(c);
                for (int j = 0; j < row.getChildCount(); j++) {
                    View ch = ((FrameLayout) row.getChildAt(j)).getChildAt(0);
                    boolean sel = j == idx;
                    ch.setBackground(Ui.dot(colors[j], sel ? Ui.dp(this, 3) : Ui.dp(this, 1),
                            sel ? Ui.ACCENT : 0x33000000));
                }
            });
        }
        return row;
    }

    // ---- signature ----

    /** The Sign panel: the saved signature, place it, replace or remove it. */
    private void signPanel() {
        LinearLayout box = panelBox();
        Bitmap b = Sig.get(this);
        if (b == null) {
            box.addView(dialogCaption("No signature saved yet. Pick a photo of it; you can crop it next."));
            panelRow(box, "Choose signature image\u2026", Ui.ACCENT, v -> {
                pendingSig = true;
                pickSig();
            });
        } else {
            android.widget.ImageView iv = new android.widget.ImageView(this);
            iv.setImageBitmap(b);
            iv.setAdjustViewBounds(true);
            iv.setMaxHeight(Ui.dp(this, 90));
            iv.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
            iv.setBackground(Ui.round(0xFFFFFFFF, Ui.dp(this, 10)));
            int ip = Ui.dp(this, 8);
            iv.setPadding(ip, ip, ip, ip);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(this, 4);
            box.addView(iv, lp);
            panelRow(box, "\u270D  Place signature", Ui.ACCENT, v -> {
                hideToolPanel();
                placeSig();
                marksChangedUi();
            });
            panelRow(box, "Replace image\u2026", Ui.TEXT, v -> pickSig());
            panelRow(box, "Remove saved signature", Skin.RED, v -> {
                Sig.remove(this);
                Ui.toast(this, "Signature removed");
                signPanel();
            });
        }
        box.addView(dialogCaption("Stamps"));
        panelRow(box, "\u25A3  Stamps (approved, rejected, your own\u2026)", Ui.TEXT, v -> stampMenu());
        showToolPanel("sign", "Sign & stamp", box);
    }

    private void placeSig() {
        Bitmap b = Sig.get(this);
        if (b == null) return;
        Marks.Stamp s = new Marks.Stamp();
        s.kind = Marks.Stamp.SIG;
        setTool(PageView.HAND);
        page.place(s, (float) b.getWidth() / b.getHeight(), 0.3f, 0.25f);
    }

    private void pickSig() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        try {
            startActivityForResult(Intent.createChooser(i, "Pick your signature image"), REQ_SIG);
        } catch (Exception e) {
            Ui.toast(this, "No image picker found");
        }
    }

    private void sigMenu() {
        if (Sig.get(this) == null) {
            pickSig();
            return;
        }
        new AlertDialog.Builder(this).setTitle("Signature")
                .setItems(new String[]{"Replace the image", "Remove the saved signature"},
                        (d, w) -> {
                            if (w == 0) pickSig();
                            else {
                                Sig.remove(this);
                                Ui.toast(this, "Signature removed");
                            }
                        })
                .show();
    }

    // ---- date and text stamps ----

    /** Date formats offered in the Date panel. */
    private static final String[] DATE_FORMATS = {"dd MMM yyyy", "dd/MM/yyyy", "dd-MM-yyyy",
            "dd.MM.yyyy", "yyyy-MM-dd", "MM/dd/yyyy", "d MMMM yyyy", "EEE, dd MMM yyyy",
            "dd/MM/yy"};

    private static String formatDate(int i) {
        return formatDate(i, System.currentTimeMillis());
    }

    private static String formatDate(int i, long when) {
        String f = DATE_FORMATS[Math.max(0, Math.min(DATE_FORMATS.length - 1, i))];
        return new SimpleDateFormat(f, Locale.ENGLISH).format(new Date(when));
    }

    /** Today's date in the format last chosen in the Date panel (also used by stamps). */
    private String today() {
        return formatDate(Store.dateFormat(this));
    }

    private void dateMenu() {
        LinearLayout box = panelBox();
        final CheckBox framed = new CheckBox(this);
        framed.setText("Frame around it");
        framed.setTextColor(Ui.TEXT);
        framed.setChecked(Store.dateBoxed(this));
        framed.setOnCheckedChangeListener((b, on) -> Store.setDateBoxed(this, on));
        box.addView(framed);
        box.addView(dialogCaption("Color"));
        final int[] color = {Store.stampColor(this)};
        box.addView(colorRow(color[0], c -> {
            color[0] = c;
            Store.setStampColor(this, c);
        }, false));
        box.addView(dialogCaption("Tap a format to place today's date"));
        int chosen = Store.dateFormat(this);
        for (int i = 0; i < DATE_FORMATS.length; i++) {
            final int fi = i;
            TextView row = panelRow(box, formatDate(i), i == chosen ? Ui.ACCENT : Ui.TEXT, v -> {
                Store.setDateFormat(this, fi);
                Marks.Stamp s = new Marks.Stamp();
                s.kind = Marks.Stamp.TEXT;
                s.text = formatDate(fi);
                s.dfmt = fi;
                s.when = System.currentTimeMillis();
                s.color = color[0];
                s.boxed = framed.isChecked();
                placeText(s, 0.42f);
                marksChangedUi();

            });
            row.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        }
        showToolPanel("date", "Date", box);
    }

    private void placeText(Marks.Stamp s, float fracW) {
        hideToolPanel();
        float[] nat = Marks.StampArt.natural(s);
        setTool(PageView.HAND);
        page.place(s, nat[0] / nat[1], fracW, 0.35f);
    }

    // ---- ticks ----

    private void tickMenu() {
        LinearLayout box = panelBox();
        final CheckBox sq = new CheckBox(this);
        sq.setText("Inside a square");
        sq.setTextColor(Ui.TEXT);
        sq.setChecked(Store.tickBoxed(this));
        sq.setOnCheckedChangeListener((b, on) -> Store.setTickBoxed(this, on));
        box.addView(sq);
        String[] names = {"\u2713   Green tick", "\u2713   Red tick", "\u2715   Red cross"};
        int[] colors = {Marks.StampArt.GREEN, Marks.StampArt.RED, Marks.StampArt.RED};
        for (int i = 0; i < 3; i++) {
            final int code = i + 1;
            panelRow(box, names[i], colors[i], v -> {
                hideToolPanel();
                setTool(PageView.HAND);
                final boolean boxed = sq.isChecked();
                page.place(() -> {
                    Marks.Stamp s = new Marks.Stamp();
                    s.kind = Marks.Stamp.TICK;
                    s.tick = code;
                    s.boxed = boxed;
                    return s;
                }, 1f, 0.1f, 0.12f, true);
            });
        }
        showToolPanel("tick", "Tick \u2014 tap to place", box);
    }

    // ---- shapes ----

    private static final String[] THICK_NAMES = {"Thin", "Medium", "Thick", "Extra"};
    private static final float[] THICK = {0.0015f, 0.003f, 0.006f, 0.011f};

    private float thickness(int level) {
        return Math.max(0.5f, page.pageMin() * THICK[Math.max(0, Math.min(3, level))]);
    }

    /** The thickness level closest to a shape's current line, for showing in the dialog. */
    private int levelOf(Marks.Stamp s) {
        float w = s.shapeWidth();
        int best = 1;
        float bestD = Float.MAX_VALUE;
        for (int i = 0; i < THICK.length; i++) {
            float d = Math.abs(thickness(i) - w);
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    private void shapeMenu() {
        LinearLayout box = panelBox();
        final int[] level = {Store.shapeLevel(this)};
        box.addView(dialogCaption("Line thickness"));
        box.addView(scrollRow(chipRow(THICK_NAMES, level[0], v -> {
            level[0] = v;
            Store.setShapeLevel(this, v);
            page.shapeLw = thickness(v);
        })));
        box.addView(dialogCaption("Pick a shape, then drag on the drawing to draw it (pen color)"));
        String[] kinds = {"\u25AD Rect", "\u25A1 Square", "\u2B2D Oval", "\u25CB Circle"};
        if (page.shapeKind > 3) page.shapeKind = 0;
        page.shapeColor = page.penColor;
        page.shapeLw = thickness(level[0]);
        box.addView(scrollRow(chipRow(kinds, page.shapeKind, v -> {
            page.shapeKind = v;
            setTool(PageView.SHAPE);
        })));
        setTool(PageView.SHAPE);
        showToolPanel("shape", "Shape", box);
    }

    // ---- notes: a note with a leader arrow, or a cloud ----

    private void notesMenu() {
        LinearLayout box = panelBox();
        box.addView(dialogCaption("Drag from the point to where the note goes"));
        String[] kinds = {"\u2199 Note + arrow", "\u2601 Cloud"};
        if (page.shapeKind != 4 && page.shapeKind != 5) page.shapeKind = 5;
        box.addView(scrollRow(chipRow(kinds, page.shapeKind == 5 ? 0 : 1, v -> {
            page.shapeKind = v == 0 ? 5 : 4;
            setTool(PageView.SHAPE);
        })));
        box.addView(dialogCaption("Colour"));
        box.addView(colorRow(page.noteColor, c -> page.noteColor = c, false));
        final int[] level = {Store.shapeLevel(this)};
        box.addView(dialogCaption("Cloud line"));
        box.addView(scrollRow(chipRow(THICK_NAMES, level[0], v -> {
            level[0] = v;
            Store.setShapeLevel(this, v);
            page.shapeLw = thickness(v);
        })));
        page.shapeLw = thickness(level[0]);
        setTool(PageView.SHAPE);
        showToolPanel("note", "Notes", box);
    }

    // ---- comments (free text) ----

    private interface IntPick {
        void pick(int v);
    }

    /** A row of choice chips; the chosen one is highlighted. */
    private LinearLayout chipRow(final String[] names, int selected, final IntPick cb) {
        final LinearLayout row = new Ui.Flow(this);
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView t = Ui.label(this, names[i], 12, i == selected ? Ui.ACCENT : Ui.TEXT);
            t.setGravity(Gravity.CENTER);
            t.setPadding(Ui.dp(this, 8), Ui.dp(this, 5), Ui.dp(this, 8), Ui.dp(this, 5));
            if (i == selected) t.setBackground(Ui.round(Ui.alpha(Ui.ACCENT, 0x33), Ui.dp(this, 10)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Ui.dp(this, 4);
            row.addView(t, lp);
            t.setOnClickListener(v -> {
                cb.pick(idx);
                for (int j = 0; j < row.getChildCount(); j++) {
                    TextView ch = (TextView) row.getChildAt(j);
                    boolean sel = ch == v;
                    ch.setBackground(sel ? Ui.round(Ui.alpha(Ui.ACCENT, 0x33), Ui.dp(this, 10)) : null);
                    ch.setTextColor(sel ? Ui.ACCENT : Ui.TEXT);
                }
            });
        }
        return row;
    }

    private TextView dialogCaption(String s) {
        TextView t = Ui.label(this, s, 11, Ui.DIM);
        t.setPadding(0, Ui.dp(this, 7), 0, Ui.dp(this, 2));
        return t;
    }

    private void textDialog() {
        LinearLayout box = panelBox();
        final EditText text = new EditText(this);
        text.setHint("Write your comment\u2026");
        text.setMinLines(1);
        text.setMaxLines(5);
        box.addView(text);

        final int[] font = {0};
        box.addView(dialogCaption("Font"));
        box.addView(scrollRow(chipRow(new String[]{"Simple", "Serif", "Typewriter", "Handwriting"}, 0,
                v -> font[0] = v)));
        final int[] size = {1};
        box.addView(dialogCaption("Size (drag the corner later for any size)"));
        box.addView(chipRow(new String[]{"Small", "Medium", "Large"}, 1, v -> size[0] = v));
        box.addView(dialogCaption("Color"));
        final int[] color = {Store.stampColor(this)};
        box.addView(colorRow(color[0], c -> color[0] = c, false));
        final CheckBox boxed = new CheckBox(this);
        boxed.setText("Frame around it");
        boxed.setTextColor(Ui.TEXT);
        box.addView(boxed);

        TextView place = Ui.label(this, "Place", 16, Ui.ON);
        place.setTypeface(Ui.BOLD);
        place.setGravity(Gravity.CENTER);
        Skin.press(place, Skin.main(this, 18));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 44));
        lp.topMargin = Ui.dp(this, 8);
        box.addView(place, lp);
        place.setOnClickListener(v -> {
            String t = text.getText().toString().trim();
            if (t.isEmpty()) {
                Ui.toast(this, "Write the comment first");
                return;
            }
            Marks.Stamp s = new Marks.Stamp();
            s.kind = Marks.Stamp.TEXT;
            s.text = t;
            s.color = color[0];
            s.font = font[0];
            s.boxed = boxed.isChecked();
            hideToolPanel(); // out of the way, so the comment can be dragged into place
            placeText(s, size[0] == 0 ? 0.22f : size[0] == 1 ? 0.4f : 0.6f);
            marksChangedUi();
        });
        showToolPanel("text", "Comment", box);
        text.requestFocus();
    }

    private void stampMenu() {
        final ArrayList<Store.SavedStamp> saved = Store.stamps(this);
        LinearLayout box = panelBox();
        panelRow(box, "+  New stamp\u2026", Ui.ACCENT, v -> newStampDialog());
        if (!saved.isEmpty()) box.addView(dialogCaption("Tap a stamp to place it"));
        for (int i = 0; i < saved.size(); i++) {
            final Store.SavedStamp st = saved.get(i);
            String name = st.text.replace('\n', ' ') + (st.date ? "  (+ date)" : "")
                    + (st.tick == 1 || st.tick == 2 ? "  \u2713" : st.tick == 3 ? "  \u2715" : "");
            panelRow(box, name, st.color | 0xFF000000, v -> {
                Marks.Stamp s = new Marks.Stamp();
                s.kind = Marks.Stamp.TEXT;
                s.text = st.date ? st.text + "\n" + today() : st.text;
                s.color = st.color;
                s.boxed = st.boxed;
                s.tick = st.tick;
                placeText(s, 0.42f);
                marksChangedUi();
            });
        }
        if (!saved.isEmpty()) {
            TextView edit = Ui.label(this, "Delete stamps\u2026", 13, Ui.DIM);
            edit.setPadding(Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 4));
            edit.setOnClickListener(v -> editStamps(saved));
            box.addView(edit);
        }
        showToolPanel("stamp", "Stamps", box);
    }

    private void editStamps(final ArrayList<Store.SavedStamp> saved) {
        String[] names = new String[saved.size()];
        for (int i = 0; i < saved.size(); i++) names[i] = saved.get(i).text.replace('\n', ' ');
        new AlertDialog.Builder(this).setTitle("Tap a stamp to delete it")
                .setItems(names, (d, w) -> {
                    saved.remove(w);
                    Store.saveStamps(this, saved);
                    Ui.toast(this, "Stamp deleted");
                    if ("stamp".equals(curPanel)) stampMenu();
                })
                .setNegativeButton("Close", null).show();
    }

    private void newStampDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 20);
        box.setPadding(p, Ui.dp(this, 10), p, 0);

        final EditText text = new EditText(this);
        text.setHint("Stamp text (e.g. APPROVED, REV 2, FOR REVIEW)");
        text.setMinLines(1);
        text.setMaxLines(4);
        box.addView(text);

        final int[] color = {Store.stampColor(this)};
        LinearLayout colors = colorRow(color[0], c -> color[0] = c, false);
        colors.setPadding(0, Ui.dp(this, 12), 0, 0);
        box.addView(colors);

        final int[] tick = {0};
        box.addView(dialogCaption("Mark beside the text"));
        box.addView(chipRow(new String[]{"None", "✓ Green", "✓ Red", "✕ Red"}, 0,
                v -> tick[0] = v));

        final CheckBox boxed = new CheckBox(this);
        boxed.setText("Draw a frame around it");
        boxed.setChecked(true);
        box.addView(boxed);
        final CheckBox withDate = new CheckBox(this);
        withDate.setText("Add today's date under the text");
        box.addView(withDate);
        final CheckBox keep = new CheckBox(this);
        keep.setText("Save this stamp for reuse");
        keep.setChecked(true);
        box.addView(keep);

        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(box);
        new AlertDialog.Builder(this).setTitle("New stamp").setView(scroll)
                .setPositiveButton("Place", (d, w) -> {
                    String t = text.getText().toString().trim();
                    if (t.isEmpty()) return;
                    Store.setStampColor(this, color[0]);
                    if (keep.isChecked()) {
                        ArrayList<Store.SavedStamp> saved = Store.stamps(this);
                        Store.SavedStamp st = new Store.SavedStamp();
                        st.text = t;
                        st.color = color[0];
                        st.boxed = boxed.isChecked();
                        st.date = withDate.isChecked();
                        st.tick = tick[0];
                        saved.add(0, st);
                        Store.saveStamps(this, saved);
                    }
                    Marks.Stamp s = new Marks.Stamp();
                    s.kind = Marks.Stamp.TEXT;
                    s.text = withDate.isChecked() ? t + "\n" + today() : t;
                    s.color = color[0];
                    s.boxed = boxed.isChecked();
                    s.tick = tick[0];
                    placeText(s, 0.42f);
                    if ("stamp".equals(curPanel)) stampMenu();
                })
                .setNegativeButton("Cancel", null).show();
    }

    // ---- saving the PDF ----

    private void askSave() {
        if (cad != null) {
            // A CAD drawing is always saved as a new PDF (the drawing plus any marks).
            new AlertDialog.Builder(this).setTitle("Save")
                    .setItems(new String[]{"Save as PDF"}, (d, w) -> saveCopy())
                    .setNegativeButton("Cancel", null).show();
            return;
        }
        if (marks.isEmpty()) {
            Ui.toast(this, "Nothing has been drawn yet");
            return;
        }
        new AlertDialog.Builder(this).setTitle("Save")
                .setItems(new String[]{"Save as a new copy", "Overwrite the original file"},
                        (d, w) -> {
                            if (w == 0) saveCopy();
                            else confirmOverwrite();
                        })
                .setNegativeButton("Cancel", null).show();
    }

    private void saveCopy() {
        String low = name.toLowerCase(Locale.ROOT);
        String base = low.endsWith(".pdf") || low.endsWith(".dxf")
                ? name.substring(0, name.length() - 4) : name;
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/pdf");
        i.putExtra(Intent.EXTRA_TITLE, base + (cad != null && marks.isEmpty() ? ".pdf" : " - marked.pdf"));
        try {
            startActivityForResult(i, REQ_SAVE_COPY);
        } catch (Exception e) {
            Ui.toast(this, "No file picker found on this device");
        }
    }

    private void confirmOverwrite() {
        new AlertDialog.Builder(this).setTitle("Overwrite the original?")
                .setMessage("The marks will be written into\n" + name
                        + "\nand this cannot be undone afterwards.")
                .setPositiveButton("Overwrite", (d, w) -> doSave(null))
                .setNegativeButton("Cancel", null).show();
    }

    /** dst == null means overwrite the original file. */
    private void doSave(final Uri dst) {
        busy.setVisibility(View.VISIBLE);
        new Thread(() -> {
            String err = null;
            boolean overwrote = false;
            try {
                File tmp = cad != null ? Exporter.buildCad(this, cad, marks, name)
                        : Exporter.build(this, uri, marks, dst != null, name);
                if (dst != null) {
                    Exporter.write(this, tmp, dst);
                } else {
                    renderer.closeDocAndWait();
                    try {
                        Exporter.write(this, tmp, uri);
                        overwrote = true;
                    } catch (Exception e) {
                        err = "This file does not allow overwriting here — use “Save as a new copy” instead.";
                    }
                }
            } catch (Throwable t) {
                err = "Saving failed: " + (t.getMessage() == null ? t.getClass().getSimpleName()
                        : t.getMessage());
            }
            final String ferr = err;
            final boolean reopened = dst == null;
            final boolean fOverwrote = overwrote;
            runOnUiThread(() -> {
                busy.setVisibility(View.GONE);
                if (fOverwrote) {
                    // The marks are now part of the file itself.
                    marks.clear();
                    page.refresh();
                    marksChangedUi();
                    saveMarks();
                }
                if (reopened) {
                    renderer.open(uri);
                    renderer.loadPage(pageIndex);
                }
                Ui.toast(this, ferr != null ? ferr
                        : (fOverwrote ? "Saved into the original file" : "Copy saved"));
            });
        }, "sheet-save").start();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_CROP) {
            if (res == RESULT_OK) {
                if (pendingSig) {
                    pendingSig = false;
                    placeSig();
                } else {
                    Ui.toast(this, "Signature saved");
                }
                if ("sign".equals(curPanel)) signPanel();
            } else {
                pendingSig = false;
            }
            return;
        }
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        if (req == REQ_QS_PDF || req == REQ_QS_XLSX) {
            qsWrite(data.getData(), req == REQ_QS_XLSX);
        } else if (req == REQ_DS_PDF || req == REQ_DS_XLSX) {
            loadsWrite(data.getData(), req == REQ_DS_XLSX);
        } else if (req == REQ_REF) {
            pickedRef(data.getData());
        } else if (req == REQ_RC_PDF || req == REQ_RC_XLSX) {
            commentsWrite(data.getData(), req == REQ_RC_XLSX);
        } else if (req == REQ_SAVE_COPY) {
            doSave(data.getData());
        } else if (req == REQ_SIG) {
            // Let the user crop out just the signature before it is cleaned and saved.
            Intent ci = new Intent(this, CropActivity.class);
            ci.setData(data.getData());
            ci.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(ci, REQ_CROP);
        }
    }

    // ---- keeping unsaved marks ----

    private File marksFile() {
        return new File(getFilesDir(), "marks_" + fileKey + ".json");
    }

    private void loadMarks() {
        File f = marksFile();
        if (!f.exists()) return;
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] d = new byte[(int) f.length()];
            int off = 0, n;
            while (off < d.length && (n = in.read(d, off, d.length - off)) > 0) off += n;
            marks.fromJson(new String(d, "UTF-8"));
        } catch (Exception ignored) {
        }
    }

    private void saveMarks() {
        try {
            if (marks.isEmpty() && !marks.hasScales()) {
                marksFile().delete();
                return;
            }
            byte[] d = marks.toJson().getBytes("UTF-8");
            try (FileOutputStream out = new FileOutputStream(marksFile())) {
                out.write(d);
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveMarks();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (renderer != null) renderer.shutdown();
    }

    @Override
    public void onBackPressed() {
        if (page.drawingRun()) {
            exitSiteMode();
            return;
        }
        if (page.hasSelection()) {
            page.deselect();
            return;
        }
        if (toolPanel.getVisibility() == View.VISIBLE) {
            hideToolPanel();
            return;
        }
        if (page.tool != PageView.HAND) {
            setTool(PageView.HAND);
            return;
        }
        if (palette.getVisibility() == View.VISIBLE) {
            hidePalette();
            return;
        }
        super.onBackPressed();
    }

    // ---- Design: rooms, loads, routes ----

    private static final String[] MODE_NAMES = {"\u270E Draw", "\u25A6 Design", "\u2611 Review"};

    /** Reopens this drawing in another mode (markup, design, review). */
    private void switchMode() {
        new AlertDialog.Builder(this)
                .setTitle("Open this drawing in")
                .setItems(new String[]{"\u270E  Draw \u2014 markup", "\u25A6  Design \u2014 rooms, loads, routes",
                        "\u2611  Review \u2014 compare with the consultant, comments"}, (d, w) -> {
                    if (w != mode) reopen(w);
                })
                .show();
    }

    private void reopen(int to) {
        saveMarks();
        Intent i = new Intent(this, ViewerActivity.class);
        i.setData(uri);
        i.putExtra("mode", to);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        startActivity(i);
        finish();
        overridePendingTransition(0, 0);
    }

    private java.util.List<Marks.Stamp> roomsOnPage() {
        java.util.ArrayList<Marks.Stamp> out = new java.util.ArrayList<>();
        for (Marks.Item it : marks.list(pageIndex)) {
            if (it instanceof Marks.Stamp && ((Marks.Stamp) it).kind == Marks.Stamp.ROOM) out.add((Marks.Stamp) it);
        }
        return out;
    }

    private String roomName(Marks.Stamp s) {
        return s.text == null || s.text.trim().isEmpty() ? Design.typeName(s.sym) : s.text.trim();
    }

    private LinearLayout useRow() {
        return chipRow(new String[]{"Villa / private", "Public building"}, Store.designPublic(this) ? 1 : 0, v -> {
            Store.setDesignPublic(this, v == 1);
            page.designPublic = v == 1;
            page.refresh();
        });
    }

    /** Rooms: pick the type, drag each room on the plan. */
    private void roomsPanel() {
        groupAssign = false;
        page.groupView = 0;
        LinearLayout box = panelBox();
        boolean scaled = marks.scaleOf(pageIndex) > 0;
        if (!scaled) {
            TextView w = Ui.label(this, "Set the scale first (Scale button), so areas and loads are real.", 12, Skin.RED);
            w.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 2));
            box.addView(w);
            panelRow(box, "\u21D4  Set the scale", Ui.ACCENT, v -> scalePanel());
        }
        final boolean tap = Store.roomTap(this);
        box.addView(chipRow(new String[]{"Tap inside walls", "Drag a rectangle"}, tap ? 0 : 1, v -> {
            Store.setRoomTap(this, v == 0);
            roomsPanel();
        }));
        if (tap) {
            box.addView(dialogCaption("Room type, then tap inside the room: its walls make its shape (any shape). Draw walls first with Walls"
                    + " \u2014 or let the drawing's own lines bound it:"));
            box.addView(chipRow(new String[]{"Bounded by my walls", "Walls + the drawing's lines"}, Store.spaceLines(this) ? 1 : 0,
                    v -> Store.setSpaceLines(this, v == 1)));
            box.addView(chipRow(new String[]{"Rooms appear as walls close them", "Only when I ask"}, Store.autoRooms(this) ? 0 : 1, v -> {
                Store.setAutoRooms(this, v == 0);
                if (v == 0) {
                    wallSig = 0;
                    wallsMaybeChanged();
                }
            }));
            panelRow(box, "\u2726  Find every room at once", Ui.ACCENT, v -> findAllRooms());
            box.addView(dialogCaption("Every closed space becomes a room; its name and type come from the plan's writing inside it "
                    + "(BEDROOM, KITCHEN, TOILET, \u0645\u0637\u0628\u062E\u2026) where there is any. One Undo takes them all back."));
        } else {
            box.addView(dialogCaption("Room type, then drag across the room on the plan (wall to wall). Tap a room's name to edit it."));
        }
        page.roomType = Design.clampType(Store.roomType(this));
        box.addView(chipRow(Design.TYPES, page.roomType, v -> {
            page.roomType = v;
            Store.setRoomType(this, v);
        }));
        box.addView(dialogCaption("Building"));
        box.addView(useRow());
        java.util.List<Marks.Stamp> rooms = roomsOnPage();
        if (!rooms.isEmpty()) {
            box.addView(dialogCaption("ROOMS ON THIS PAGE (" + rooms.size() + ")"));
            float mm = marks.scaleOf(pageIndex);
            for (final Marks.Stamp r : rooms) {
                Design.R c = Design.calc(r, mm, page.designPublic);
                String info = c.scaled ? Design.f1(c.area) + " m\u00B2" + (c.cooled ? " \u00B7 " + Design.f1(c.kw()) + " kW" : "") : "";
                TextView row = panelRow(box, roomName(r) + (info.isEmpty() ? "" : "   " + info), Ui.TEXT, v -> editPanel(r));
                row.setTextSize(12.5f);
            }
        }
        page.shapeKind = 6;
        setTool(tap ? PageView.SPACE : PageView.SHAPE);
        showToolPanel("rooms", "Rooms", box);
    }

    /** One room: name, type, people, height, fixtures, and what it needs. */
    private void roomEditor(LinearLayout box, final Marks.Stamp s) {
        s.auto = false; // opened by hand: it's the user's room now (keeps its shape unless walls split it)
        final TextView res = Ui.label(this, "", 12.5f, Ui.TEXT);
        res.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
        res.setBackground(Ui.round(Skin.alpha(Skin.TXT, 0.08f), Ui.dp(this, 14)));
        res.setLineSpacing(0, 1.15f);
        final Runnable show = () -> res.setText(roomSummary(s));
        box.addView(dialogCaption("Name"));
        liveField(box, s.text, "e.g. Master bedroom", false, t -> {
            s.text = t;
            changed(s);
        });
        box.addView(res);
        show.run();
        box.addView(dialogCaption("Type"));
        box.addView(chipRow(Design.TYPES, Design.clampType(s.sym), v -> {
            String old = Design.typeName(s.sym);
            s.sym = v;
            s.color = Design.TYPE_COLOR[v];
            // a name the app gave ("Bedroom 2") follows the type
            if (s.text != null && s.text.startsWith(old)) s.text = Design.typeName(v) + s.text.substring(old.length());
            changed(s);
            show.run();
        }));
        box.addView(dialogCaption("People (empty = from the type)"));
        EditText pe = liveField(box, s.ppl >= 0 ? String.valueOf(s.ppl) : "", "auto", false, t -> {
            try {
                s.ppl = t.trim().isEmpty() ? -1 : Math.max(0, Integer.parseInt(t.trim()));
            } catch (Exception e) {
                s.ppl = -1;
            }
            changed(s);
            show.run();
        });
        pe.setInputType(InputType.TYPE_CLASS_NUMBER);
        box.addView(dialogCaption("Load W/m\u00B2 (empty = " + Design.f0(Design.WPM2[Design.clampType(s.sym)]) + " for its type)"));
        EditText qe = liveField(box, s.qo > 0 ? Design.f0(s.qo) : "", "auto", false, t -> {
            try {
                s.qo = t.trim().isEmpty() ? 0 : Math.max(0, Float.parseFloat(t.trim()));
            } catch (Exception e) {
                s.qo = 0;
            }
            changed(s);
            show.run();
        });
        qe.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        box.addView(dialogCaption("Ceiling height, m"));
        EditText he = liveField(box, Design.f1(s.rh), "3.0", false, t -> {
            try {
                float v = Float.parseFloat(t.trim());
                if (v > 0.5f && v < 30) s.rh = v;
            } catch (Exception ignored) {
            }
            changed(s);
            show.run();
        });
        he.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        box.addView(dialogCaption("Envelope \u2014 goes to Calculations' detailed cooling load"));
        box.addView(chipRow(new String[]{"\u2014", "N", "NE", "E", "SE", "S", "SW", "W", "NW"}, s.face + 1, v -> {
            s.face = v - 1;
            changed(s);
        }));
        box.addView(dialogCaption("External wall length, m"));
        EditText ew = liveField(box, s.extW > 0 ? Design.f1(s.extW) : "", "0", false, t -> {
            try {
                s.extW = t.trim().isEmpty() ? 0 : Math.max(0, Float.parseFloat(t.trim()));
            } catch (Exception ignored) {
            }
            changed(s);
        });
        ew.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        box.addView(dialogCaption("Glass (windows), m\u00B2"));
        EditText gl = liveField(box, s.glass > 0 ? Design.f1(s.glass) : "", "0", false, t -> {
            try {
                s.glass = t.trim().isEmpty() ? 0 : Math.max(0, Float.parseFloat(t.trim()));
            } catch (Exception ignored) {
            }
            changed(s);
        });
        gl.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        box.addView(chipRow(new String[]{"Floor above", "Roof above"}, s.roof ? 1 : 0, v -> {
            s.roof = v == 1;
            changed(s);
        }));
        box.addView(dialogCaption("Fixtures (water & drainage)"));
        for (int i = 0; i < Design.FIX.length; i++) {
            final int fi = i;
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setGravity(Gravity.CENTER_VERTICAL);
            TextView nm = Ui.label(this, Design.FIX[i], 12.5f, Ui.TEXT);
            line.addView(nm, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            final TextView n = Ui.label(this, String.valueOf(Design.fixOf(s)[i]), 14, Ui.ACCENT);
            n.setTypeface(Ui.BOLD);
            n.setGravity(Gravity.CENTER);
            TextView minus = Ui.label(this, "\u2212", 18, Ui.TEXT);
            TextView plus = Ui.label(this, "+", 18, Ui.TEXT);
            for (TextView b : new TextView[]{minus, plus}) {
                b.setGravity(Gravity.CENTER);
                b.setBackground(Ui.round(Skin.alpha(Skin.TXT, 0.13f), Ui.dp(this, 8)));
            }
            View.OnClickListener step = v -> {
                if (s.fix == null) s.fix = Design.defaultFix(s.sym).clone();
                s.fix[fi] = Math.max(0, s.fix[fi] + (v == plus ? 1 : -1));
                n.setText(String.valueOf(s.fix[fi]));
                changed(s);
                show.run();
            };
            minus.setOnClickListener(step);
            plus.setOnClickListener(step);
            int bw = Ui.dp(this, 34);
            line.addView(minus, new LinearLayout.LayoutParams(bw, bw));
            line.addView(n, new LinearLayout.LayoutParams(Ui.dp(this, 30), ViewGroup.LayoutParams.WRAP_CONTENT));
            line.addView(plus, new LinearLayout.LayoutParams(bw, bw));
            line.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 2));
            box.addView(line);
        }
        box.addView(dialogCaption("Building"));
        box.addView(chipRow(new String[]{"Villa / private", "Public building"}, page.designPublic ? 1 : 0, v -> {
            Store.setDesignPublic(this, v == 1);
            page.designPublic = v == 1;
            page.refresh();
            show.run();
        }));
        box.addView(dialogCaption(Design.METHOD));
        box.addView(dialogCaption("Drag its orange corner to resize it to the walls."));
    }

    private String roomSummary(Marks.Stamp s) {
        float mm = marks.scaleOf(pageIndex);
        Design.R r = Design.calc(s, mm, page.designPublic);
        StringBuilder b = new StringBuilder();
        if (!r.scaled) return "No scale on this page yet: set it to get the area and loads.";
        b.append(Design.f1(r.area)).append(" m\u00B2 \u00B7 ").append(Design.f1(r.vol)).append(" m\u00B3 \u00B7 ")
                .append(r.people).append(r.people == 1 ? " person" : " people");
        if (r.cooled) {
            b.append("\nCooling: ").append(Design.f2(r.kw())).append(" kW \u00B7 ").append(Design.f2(r.tr()))
                    .append(" TR \u00B7 ").append(Design.f0(r.watts * 3.412f)).append(" BTU/h");
            b.append("\nSupply air ").append(Design.f0(r.sa)).append(" L/s (").append(Design.f0(r.sa * 2.119f)).append(" cfm)");
            b.append("\nFresh air ").append(Design.f0(r.fa)).append(" L/s");
            if (r.units > 0) {
                b.append("\nIndoor unit: ").append(r.units > 1 ? r.units + " \u00D7 " : "").append(Design.f1(r.unitKw))
                        .append(" kW \u00B7 copper ").append(r.cu);
            }
        } else {
            b.append("\nNot air-conditioned");
        }
        if (r.ex > 0) b.append("\nExhaust ").append(Design.f0(r.ex)).append(" L/s");
        if (r.wsfu > 0) b.append("\nCold water ").append(Design.f1(r.wsfu)).append(" WSFU \u00B7 ")
                .append(Design.f2(r.lps)).append(" L/s \u00B7 ").append(r.cw);
        if (r.dfu > 0) b.append("\nDrainage ").append(Design.f0(r.dfu)).append(" DFU \u00B7 ").append(r.dr);
        String g = Design.groupsOf(s);
        if (!g.isEmpty()) b.append("\nGroups: ").append(g);
        return b.toString();
    }

    /** Loads over the whole building (every page) rather than this page. */
    private boolean loadsAll;

    /** The rooms in scope, the scale of each one's page, and its page label. */
    private final java.util.ArrayList<Float> scopeMm = new java.util.ArrayList<>();
    private final java.util.ArrayList<String> scopeWhere = new java.util.ArrayList<>();

    private java.util.List<Marks.Stamp> scopeRooms(boolean all) {
        java.util.ArrayList<Marks.Stamp> out = new java.util.ArrayList<>();
        scopeMm.clear();
        scopeWhere.clear();
        int from = all ? 0 : pageIndex, to = all ? Math.max(pageCount, 1) - 1 : pageIndex;
        for (int p = from; p <= to; p++) {
            for (Marks.Item it : marks.list(p)) {
                if (it instanceof Marks.Stamp && ((Marks.Stamp) it).kind == Marks.Stamp.ROOM) {
                    out.add((Marks.Stamp) it);
                    scopeMm.add(marks.scaleOf(p));
                    scopeWhere.add(all ? "p." + (p + 1) : null);
                }
            }
        }
        return out;
    }

    private float[] scopeMms() {
        float[] f = new float[scopeMm.size()];
        for (int i = 0; i < f.length; i++) f[i] = scopeMm.get(i);
        return f;
    }

    private String[] scopeWheres() {
        return scopeWhere.toArray(new String[0]);
    }

    /** Loads: totals for the page (or the building) and room by room, with PDF / Excel. */
    private void loadsPanel() {
        LinearLayout box = panelBox();
        java.util.List<Marks.Stamp> rooms = scopeRooms(loadsAll);
        final float[] mms = scopeMms();
        final String[] wh = scopeWheres();
        box.addView(chipRow(new String[]{"This page", "Whole building (all pages)"}, loadsAll ? 1 : 0, v -> {
            loadsAll = v == 1;
            loadsPanel();
        }));
        if (rooms.isEmpty()) {
            box.addView(dialogCaption("No rooms on this page yet. Use Rooms to draw them."));
            panelRow(box, "\u25A6  Draw rooms", Ui.ACCENT, v -> roomsPanel());
            showToolPanel("loads", "Loads", box);
            return;
        }
        if (Design.unscaled(mms)) {
            TextView w = Ui.label(this, "A page here has no scale: set it (Scale) to get areas and loads.", 12, Skin.RED);
            w.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 2));
            box.addView(w);
        }
        LinearLayout acts = flowRow();
        miniChip(acts, "\u2192 Calculations", Ui.ACCENT, v -> sendToCalcs(loadsAll));
        miniChip(acts, "\u2B07 PDF", Ui.ACCENT, v -> loadsSave(false));
        miniChip(acts, "\u2B07 Excel", Ui.ACCENT, v -> loadsSave(true));
        box.addView(acts);
        box.addView(dialogCaption("Building"));
        box.addView(chipRow(new String[]{"Villa / private", "Public building"}, page.designPublic ? 1 : 0, v -> {
            Store.setDesignPublic(this, v == 1);
            page.designPublic = v == 1;
            page.refresh();
            loadsPanel();
        }));
        box.addView(dialogCaption("TOTAL"));
        for (String[] t : Design.totals(rooms, mms, page.designPublic)) box.addView(kv(t[0], t[1]));
        java.util.List<String[]> gt = Design.groupTotals(rooms, mms, page.designPublic);
        if (!gt.isEmpty()) {
            box.addView(dialogCaption("BY GROUP"));
            for (String[] g : gt) {
                TextView gv = Ui.label(this, g[0] + "\n" + g[1], 12, Ui.TEXT);
                gv.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
                box.addView(gv);
            }
        }
        box.addView(dialogCaption("ROOM BY ROOM (tap to edit)"));
        for (int ri = 0; ri < rooms.size(); ri++) {
            final Marks.Stamp r = rooms.get(ri);
            Design.R c = Design.calc(r, mms[ri], page.designPublic);
            StringBuilder b = new StringBuilder(wh[ri] != null ? wh[ri] + " \u00B7 " + roomName(r) : roomName(r));
            b.append("\n").append(Design.f1(c.area)).append(" m\u00B2");
            if (c.cooled) b.append(" \u00B7 ").append(Design.f2(c.kw())).append(" kW \u00B7 ").append(Design.f2(c.tr()))
                    .append(" TR \u00B7 FA ").append(Design.f0(c.fa)).append(" L/s");
            if (c.units > 0) b.append(" \u00B7 IU ").append(Design.f1(c.unitKw)).append(" kW");
            if (c.ex > 0) b.append(" \u00B7 EA ").append(Design.f0(c.ex)).append(" L/s");
            if (c.wsfu > 0) b.append(" \u00B7 CW ").append(c.cw);
            if (c.dfu > 0) b.append(" \u00B7 D ").append(c.dr);
            final boolean here = marks.list(pageIndex).contains(r);
            TextView row = panelRow(box, b.toString(), Ui.TEXT, v -> {
                if (!here) {
                    Ui.toast(this, "It's on another page");
                    return;
                }
                editPanel(r);
            });
            row.setTextSize(12);
            row.setTypeface(Ui.REG);
        }
        box.addView(dialogCaption(Design.METHOD));
        showToolPanel("loads", "Loads", box);
    }

    private LinearLayout kv(String k, String v) {
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        TextView a = Ui.label(this, k, 12, Ui.DIM);
        TextView b = Ui.label(this, v, 12.5f, Ui.TEXT);
        b.setTypeface(Ui.BOLD);
        line.addView(a, new LinearLayout.LayoutParams(Ui.dp(this, 82), ViewGroup.LayoutParams.WRAP_CONTENT));
        line.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        line.setPadding(0, Ui.dp(this, 3), 0, Ui.dp(this, 3));
        return line;
    }

    private void loadsSave(boolean excel) {
        String low = name.toLowerCase(Locale.ROOT);
        String base = low.endsWith(".pdf") || low.endsWith(".dxf") ? name.substring(0, name.length() - 4) : name;
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(excel ? "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" : "application/pdf");
        i.putExtra(Intent.EXTRA_TITLE, base + (loadsAll ? " - building loads" : " - loads") + (excel ? ".xlsx" : ".pdf"));
        try {
            startActivityForResult(i, excel ? REQ_DS_XLSX : REQ_DS_PDF);
        } catch (Exception e) {
            Ui.toast(this, "No file picker found on this device");
        }
    }

    private void loadsWrite(android.net.Uri out, boolean excel) {
        final java.util.List<Marks.Stamp> rooms = scopeRooms(loadsAll);
        final float[] mm = scopeMms();
        final String[] wh = scopeWheres();
        final String title = name + (loadsAll ? "  \u00B7  whole building" : "  \u00B7  page " + (pageIndex + 1));
        final boolean pub = page.designPublic;
        new Thread(() -> {
            String msg;
            try (java.io.OutputStream os = getContentResolver().openOutputStream(out)) {
                if (excel) Design.writeXlsx(os, rooms, title, mm, wh, pub);
                else Design.writePdf(os, rooms, title, mm, wh, pub);
                msg = excel ? "Excel sheet saved" : "PDF saved";
            } catch (Exception e) {
                msg = "Couldn't save: " + e.getMessage();
            }
            final String m = msg;
            runOnUiThread(() -> Ui.toast(this, m));
        }, "sheet-loads").start();
    }

    private static final String[] ROUTES = {"\u2744  AC refrigerant (VRF copper)", "\u2614  AC condensate (CDP)",
            "\u25CF  Cold water", "\u25BC  Drainage", "\u25AD  Supply air duct (from a ducted unit)"};
    private static final int[] UNIT_SYMS = {27, 26, 28};

    /** Routes: lay a whole system from where it starts to every room that needs it. */
    private void routesPanel() {
        LinearLayout box = panelBox();
        if (roomsOnPage().isEmpty()) {
            box.addView(dialogCaption("Draw the rooms first (Rooms) \u2014 the routes go to them."));
            panelRow(box, "\u25A6  Draw rooms", Ui.ACCENT, v -> roomsPanel());
            showToolPanel("routes", "Routes", box);
            return;
        }
        panelRow(box, "\u2726  Route everything to the fixtures & units", Ui.ACCENT, v -> autoRoutes());
        box.addView(dialogCaption("Place the fixtures (WC, basin, shower, sink, floor drain\u2026) and indoor units from MEP, plus the water tank "
                + "or meter, the manhole or gully, and the VRF outdoor unit \u2014 then this lays cold water and drainage to every fixture "
                + "and copper to every indoor unit, group by group. Where a start point isn't on the plan, it asks you to tap it."));
        box.addView(dialogCaption("OR ONE SYSTEM AT A TIME"));
        box.addView(dialogCaption("Pick a system, then tap where it starts on the plan: the VRF outdoor unit, the riser, or the soil stack."));
        java.util.List<Marks.Stamp> all = roomsOnPage();
        java.util.ArrayList<String> gs = new java.util.ArrayList<>();
        gs.add("All rooms");
        for (int sys = Design.G_AC; sys <= Design.G_DR; sys++) gs.addAll(Design.groups(all, sys));
        if (gs.size() > 1) {
            box.addView(dialogCaption("Only for a group (AC groups for refrigerant, condensate and ducts; WS for water; D for drainage)"));
            if (!gs.contains(routeGroup)) routeGroup = "";
            box.addView(scrollRow(chipRow(gs.toArray(new String[0]), Math.max(0, gs.indexOf(routeGroup)), v -> routeGroup = v == 0 ? "" : gs.get(v))));
        }
        for (int i = 0; i < ROUTES.length; i++) {
            final int k = i;
            panelRow(box, ROUTES[i], Ui.TEXT, v -> startRoute(k));
        }
        box.addView(dialogCaption("Supply air duct: pick the rooms the unit serves with Select first (otherwise every air-conditioned room); "
                + "each gets a diffuser and a branch sized for its supply air."));
        box.addView(dialogCaption("Indoor units the AC routes put in rooms that have none"));
        box.addView(chipRow(new String[]{"Ducted", "Cassette", "Wall-mounted"}, Store.unitKind(this), v -> Store.setUnitKind(this, v)));
        box.addView(dialogCaption("A trunk runs across, with a branch to each room; sizes step down after each branch. "
                + "Tees, elbows and reducers go in by themselves. One Undo takes the whole route away. "
                + "Move or edit any piece afterwards like one you drew."));
        showToolPanel("routes", "Routes", box);
    }

    private void startRoute(final int k) {
        setTool(PageView.HAND);
        page.pointPick = (px, py) -> doRoute(k, px, py);
        Ui.toast(this, "Tap where the " + (k == 0 ? "refrigerant starts (outdoor unit)" : k == 1 ? "condensate goes (drain point)"
                : k == 2 ? "water comes from (riser / tank)" : k == 3 ? "drainage goes (soil stack / manhole)"
                : "supply duct starts (the ducted unit)"));
    }

    /** A supply diffuser already in this room, or null. */
    private Marks.Stamp diffuserIn(Marks.Stamp room) {
        for (Marks.Item it : marks.list(pageIndex)) {
            if (!(it instanceof Marks.Stamp)) continue;
            Marks.Stamp u = (Marks.Stamp) it;
            if (u.kind == Marks.Stamp.SYM && (u.sym == 8 || u.sym == 32 || u.sym == 33)
                    && Design.contains(room, u.rect.centerX(), u.rect.centerY())) return u;
        }
        return null;
    }

    /** The indoor unit already in this room, or null. */
    private Marks.Stamp unitIn(Marks.Stamp room) {
        for (Marks.Item it : marks.list(pageIndex)) {
            if (!(it instanceof Marks.Stamp)) continue;
            Marks.Stamp u = (Marks.Stamp) it;
            if (u.kind != Marks.Stamp.SYM) continue;
            if (u.sym != 6 && u.sym != 7 && (u.sym < 26 || u.sym > 29)) continue;
            if (Design.contains(room, u.rect.centerX(), u.rect.centerY())) return u;
        }
        return null;
    }

    /** Routes only for this group ("" = every room). */
    private String routeGroup = "";

    private void doRoute(int k, float sx, float sy) {
        java.util.List<Marks.Stamp> rooms = roomsOnPage();
        if (!routeGroup.isEmpty()) {
            int sys = k == 2 ? Design.G_WS : k == 3 ? Design.G_DR : Design.G_AC;
            java.util.ArrayList<Marks.Stamp> in = new java.util.ArrayList<>();
            for (Marks.Stamp r : rooms) if (routeGroup.equals(Design.group(r, sys))) in.add(r);
            if (in.isEmpty()) {
                Ui.toast(this, routeGroup + " isn't a " + Design.G_NAMES[sys] + " group — pick one of that system, or All rooms");
                return;
            }
            rooms = in;
        }
        float mm = marks.scaleOf(pageIndex);
        boolean pub = page.designPublic;
        int mark = marks.undoMark();
        java.util.ArrayList<RectF> tg = new java.util.ArrayList<>();
        java.util.ArrayList<Float> ld = new java.util.ArrayList<>();
        java.util.ArrayList<String> bs = new java.util.ArrayList<>();
        boolean anyWc = false;
        int placed = 0, n = 0;
        if (k == 4) {
            // the rooms picked with Select, if any: one ducted unit seldom serves every room
            java.util.ArrayList<Marks.Stamp> chosen = new java.util.ArrayList<>();
            for (Marks.Item it : page.picked) {
                if (it instanceof Marks.Stamp && ((Marks.Stamp) it).kind == Marks.Stamp.ROOM) chosen.add((Marks.Stamp) it);
            }
            if (!chosen.isEmpty()) rooms = chosen;
        }
        for (Marks.Stamp r : rooms) {
            Design.R c = Design.calc(r, mm, pub);
            if (k == 4) {
                if (!c.cooled || c.sa <= 0) continue;
                Marks.Stamp dfz = diffuserIn(r);
                if (dfz == null) {
                    dfz = new Marks.Stamp();
                    dfz.kind = Marks.Stamp.SYM;
                    dfz.sym = 8;
                    dfz.color = Mep.symColor(8);
                    dfz.th = Ui.dp(this, 11) / page.viewScale();
                    float w = mm > 0 ? 600 / mm : Math.min(r.rect.width(), r.rect.height()) * 0.2f;
                    w = Math.min(w, Math.min(r.rect.width(), r.rect.height()) * 0.4f);
                    float[] sp = Design.spot(r, 0.78f);
                    float cx = sp[0], cy = sp[1];
                    dfz.rect.set(cx - w / 2, cy - w / 2, cx + w / 2, cy + w / 2);
                    dfz.size = Design.f0(c.sa) + " L/s";
                    marks.add(pageIndex, dfz);
                    placed++;
                }
                tg.add(new RectF(dfz.rect));
                ld.add(c.sa);
                bs.add(Design.ductSize(c.sa, true));
                continue;
            }
            if (k <= 1) {
                if (!c.cooled || c.units <= 0) continue;
                Marks.Stamp u = unitIn(r);
                if (u == null) {
                    u = new Marks.Stamp();
                    u.kind = Marks.Stamp.SYM;
                    u.sym = UNIT_SYMS[Math.max(0, Math.min(2, Store.unitKind(this)))];
                    u.color = Mep.symColor(u.sym);
                    u.th = Ui.dp(this, 11) / page.viewScale();
                    float aspect = Mep.SYM_ASPECT[u.sym];
                    float w = mm > 0 ? (u.sym == 26 ? 840 : u.sym == 28 ? 900 : 1000) / mm
                            : Math.min(r.rect.width(), r.rect.height()) * 0.3f;
                    w = Math.min(w, r.rect.width() * 0.6f);
                    float h = w / aspect;
                    float[] sp = Design.spot(r, 0.22f);
                    float cx = sp[0], cy = sp[1];
                    u.rect.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
                    u.tag = "IU-" + (++n);
                    u.size = (c.units > 1 ? c.units + "\u00D7" : "") + Design.f1(c.unitKw) + " kW";
                    marks.add(pageIndex, u);
                    placed++;
                }
                tg.add(new RectF(u.rect));
                ld.add(k == 0 ? c.unitKw * c.units : 1f);
                bs.add(k == 0 ? c.cu : Design.cdp(1));
            } else {
                float load = k == 2 ? c.wsfu : c.dfu;
                if (load <= 0) continue;
                float[] sp = Design.spot(r, 0.22f);
                float cx = sp[0], cy = sp[1];
                tg.add(new RectF(cx, cy, cx, cy));
                ld.add(load);
                bs.add(k == 2 ? c.cw : c.dr);
                anyWc |= c.hasWc;
            }
        }
        if (tg.isEmpty()) {
            Ui.toast(this, k <= 1 ? "No air-conditioned rooms with a load yet (set the scale, draw rooms)"
                    : "No rooms with fixtures (toilets, kitchens\u2026) on this page");
            return;
        }
        float[] loads = new float[ld.size()];
        for (int i = 0; i < loads.length; i++) loads[i] = ld.get(i);
        final boolean wc = anyWc;
        PageView.Sizer main;
        int sys;
        if (k == 4) {
            sys = 0;
            main = (l, c) -> Design.ductSize(l, false);
        } else if (k == 0) {
            sys = 11;
            main = (l, c) -> Design.mainCu(l);
        } else if (k == 1) {
            sys = 6;
            main = (l, c) -> Design.cdp(c);
        } else if (k == 2) {
            sys = 0;
            main = (l, c) -> Design.waterPipe(Design.flowLps(l), 25);
        } else {
            sys = 2;
            main = (l, c) -> Design.drainMain(l, wc);
        }
        page.route(k == 4 ? Marks.Run.DUCT : Marks.Run.PIPE, sys, sx, sy, tg.toArray(new RectF[0]), loads, main,
                bs.toArray(new String[0]), k == 0 ? 1 : k == 1 ? 5 : k == 2 ? 2 : k == 3 ? 3 : 4);
        marks.squash(mark);
        page.refresh();
        marksChangedUi();
        saveMarks();
        Ui.toast(this, tg.size() + " branches laid" + (placed > 0 ? ", " + placed + (k == 4 ? " diffusers placed" : " indoor units placed") : "")
                + ". Undo removes the whole route.");
    }

    // ---- Review: against the consultant's drawing, all on the device ----

    private java.io.File conFile, refFile;
    private String refUri;
    private int refPage, refPages;
    private float refW, refH;
    private android.graphics.Matrix refT;
    private Review.Diff diff;
    private int diffPage = -1;
    /** 0 differences, 1 consultant's drawing in blue, 2 nothing laid over. */
    private int showMode;
    private java.util.List<Review.Finding> sizeFound, checkFound;
    private boolean reviewBusy;

    private boolean loadRef() {
        if (refFile != null) return true;
        String[] r = Store.reviewRef(this, fileKey);
        if (r == null) return false;
        try {
            Uri u = Uri.parse(r[0]);
            refFile = Review.copy(this, u, "review_ref.pdf");
            refUri = r[0];
            refPage = Integer.parseInt(r[1]);
            float[] in = Review.info(refFile, refPage);
            refPages = (int) in[0];
            refW = in[1];
            refH = in[2];
            refT = null;
            if (!r[2].isEmpty()) {
                String[] v = r[2].split(",");
                if (v.length == 9) {
                    float[] f = new float[9];
                    for (int i = 0; i < 9; i++) f[i] = Float.parseFloat(v[i]);
                    refT = new android.graphics.Matrix();
                    refT.setValues(f);
                }
            }
            if (refT == null) refT = Review.fit(refW, refH, page.pageWidth(), page.pageHeight());
            return true;
        } catch (Exception e) {
            refFile = null;
            return false;
        }
    }

    private void saveRef() {
        float[] f = new float[9];
        refT.getValues(f);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 9; i++) b.append(i > 0 ? "," : "").append(f[i]);
        Store.setReviewRef(this, fileKey, refUri, refPage, b.toString());
    }

    private java.io.File conFile() throws Exception {
        if (conFile == null) conFile = Review.copy(this, uri, "review_con.pdf");
        return conFile;
    }

    private void pickRef() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/pdf");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_REF);
        } catch (Exception e) {
            Ui.toast(this, "No file picker found on this device");
        }
    }

    private void pickedRef(Uri u) {
        try {
            getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {
        }
        Store.setReviewRef(this, fileKey, u.toString(), Math.min(pageIndex, 999), "");
        refFile = null;
        dropDiff();
        if (!loadRef()) {
            Ui.toast(this, "Couldn't open that PDF");
            return;
        }
        if (refPage >= refPages) {
            refPage = 0;
            saveRef();
        }
        showMode = 1;
        runDiff();
        comparePanel();
    }

    private void dropDiff() {
        if (diff != null) {
            page.overlay = null;
            if (diff.overlay != null) diff.overlay.recycle();
            if (diff.ghost != null) diff.ghost.recycle();
        }
        diff = null;
        diffPage = -1;
        sizeFound = null;
        page.invalidate();
    }

    private void applyOverlay() {
        if (diff == null || showMode == 2) {
            page.overlay = null;
        } else {
            page.overlay = showMode == 1 ? diff.ghost : diff.overlay;
            page.overlayM.setScale(1 / diff.k, 1 / diff.k);
            page.overlayPage = diffPage;
        }
        page.invalidate();
    }

    /** Lays the two over each other (on its own thread) and shows the result. */
    private void runDiff() {
        if (cad != null) {
            Ui.toast(this, "Compare works on PDF drawings (this one is a DXF)");
            return;
        }
        if (!loadRef() || reviewBusy) return;
        reviewBusy = true;
        busy.setVisibility(View.VISIBLE);
        final int pg = pageIndex, rp = refPage;
        final float cw = page.pageWidth(), ch = page.pageHeight();
        final android.graphics.Matrix t = new android.graphics.Matrix(refT);
        new Thread(() -> {
            Review.Diff d = null;
            String err = null;
            try {
                d = Review.diff(conFile(), pg, cw, ch, refFile, rp, t, 2600);
            } catch (Throwable e) {
                err = e.getMessage();
            }
            final Review.Diff fd = d;
            final String fe = err;
            runOnUiThread(() -> {
                reviewBusy = false;
                busy.setVisibility(View.GONE);
                if (fd == null) {
                    Ui.toast(this, "Couldn't compare: " + fe);
                    return;
                }
                dropDiff();
                diff = fd;
                diffPage = pg;
                applyOverlay();
                if ("compare".equals(curPanel)) comparePanel();
            });
        }, "sheet-diff").start();
    }

    private void comparePanel() {
        LinearLayout box = panelBox();
        if (cad != null) {
            box.addView(dialogCaption("Compare works on PDF drawings; this one is a DXF. Open the contractor's PDF."));
            showToolPanel("compare", "Compare", box);
            return;
        }
        boolean has = loadRef();
        if (!has) {
            box.addView(dialogCaption("This is the contractor's drawing. Pick the consultant's PDF of the same floor and system: "
                    + "lines only the contractor has turn red, lines only the consultant has show in blue."));
            panelRow(box, "\uD83D\uDCC4  Pick the consultant's PDF\u2026", Ui.ACCENT, v -> pickRef());
            showToolPanel("compare", "Compare", box);
            return;
        }
        LinearLayout acts = flowRow();
        miniChip(acts, "\u21BB Compare page " + (pageIndex + 1), Ui.ACCENT, v -> runDiff());
        miniChip(acts, "\u2316 Line them up", Ui.TEXT, v -> startAlign());
        miniChip(acts, "\uD83D\uDCC4 Other PDF", Ui.TEXT, v -> pickRef());
        box.addView(acts);
        if (refPages > 1) {
            box.addView(dialogCaption("Consultant's page (of " + refPages + ")"));
            String[] pn = new String[refPages];
            for (int i = 0; i < refPages; i++) pn[i] = String.valueOf(i + 1);
            box.addView(scrollRow(chipRow(pn, refPage, v -> {
                refPage = v;
                try {
                    float[] in = Review.info(refFile, v);
                    refW = in[1];
                    refH = in[2];
                } catch (Exception ignored) {
                }
                saveRef();
                runDiff();
            })));
        }
        box.addView(dialogCaption("Show"));
        box.addView(chipRow(new String[]{"Differences", "Consultant in blue", "Off"}, showMode, v -> {
            showMode = v;
            applyOverlay();
        }));
        box.addView(dialogCaption("\uD83D\uDD34 only the contractor's   \uD83D\uDD35 only the consultant's   (the same: as drawn)"));
        if (diff == null || diffPage != pageIndex) {
            box.addView(dialogCaption("Tap \u201cCompare page " + (pageIndex + 1) + "\u201d. If the two don't sit on each other, "
                    + "\u201cLine them up\u201d with two points (e.g. two grid crossings)."));
        } else if (diff.areas.isEmpty()) {
            box.addView(dialogCaption("No differences found on this page."));
        } else {
            box.addView(dialogCaption("AREAS THAT DIFFER (" + diff.areas.size() + ") \u2014 tap to go there"));
            LinearLayout all = flowRow();
            miniChip(all, "\u2601 Comment on all", Ui.ACCENT, v -> {
                int mark = marks.undoMark();
                for (Review.Area a : diff.areas) addComment(a.r, a.what() + " \u2014 check against the consultant's drawing");
                marks.squash(mark);
                Ui.toast(this, diff.areas.size() + " comments added");
            });
            box.addView(all);
            int i = 0;
            for (final Review.Area a : diff.areas) {
                i++;
                findingRow(box, i + ".  " + a.what(), a.r, a.what() + " \u2014 check against the consultant's drawing");
            }
        }
        showToolPanel("compare", "Compare", box);
    }

    private void findingRow(LinearLayout box, String label, final RectF r, final String comment) {
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = Ui.label(this, label, 12, Ui.TEXT);
        t.setPadding(0, Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6));
        t.setOnClickListener(v -> page.showRect(r));
        line.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView add = Ui.label(this, "\u2601 +", 13, Ui.ACCENT);
        add.setTypeface(Ui.BOLD);
        add.setGravity(Gravity.CENTER);
        add.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6));
        add.setBackground(Ui.round(Ui.alpha(Ui.ACCENT, 0x33), Ui.dp(this, 10)));
        add.setOnClickListener(v -> {
            Marks.Stamp c = addComment(r, comment);
            add.setText("\u2713 " + c.tag);
            add.setEnabled(false);
        });
        line.addView(add);
        box.addView(line);
    }

    private int nextComment() {
        int max = 0;
        for (int p = 0; p < Math.max(pageCount, 1); p++) {
            for (Marks.Item it : marks.list(p)) {
                if (!Review.isComment(it)) continue;
                try {
                    max = Math.max(max, Integer.parseInt(((Marks.Stamp) it).tag.substring(Review.TAG.length())));
                } catch (Exception ignored) {
                }
            }
        }
        return max + 1;
    }

    private Marks.Stamp addComment(RectF r, String text) {
        float min = Math.max(page.pageWidth(), page.pageHeight()) * 0.025f;
        Marks.Stamp c = Review.cloud(r, text, nextComment(), min);
        marks.add(pageIndex, c);
        page.refresh();
        marksChangedUi();
        saveMarks();
        return c;
    }

    // lining up: a point on the contractor's, the same on the blue one; twice
    private final float[][] alignA = new float[2][], alignG = new float[2][];

    private void startAlign() {
        if (diff == null || diffPage != pageIndex) {
            Ui.toast(this, "Compare the page first, then line them up");
            return;
        }
        showMode = 1;
        applyOverlay();
        hideToolPanel();
        alignStep(0);
    }

    private void alignStep(final int step) {
        setTool(PageView.HAND);
        String[] say = {"1 of 4: tap a point on the contractor's drawing (black), e.g. a grid crossing",
                "2 of 4: now tap the SAME point on the blue drawing",
                "3 of 4: tap a second point on the black drawing, far from the first",
                "4 of 4: and the same point on the blue drawing"};
        Ui.toast(this, say[step]);
        page.pointPick = (px, py) -> {
            float[] pt = {px, py};
            if (step % 2 == 0) alignA[step / 2] = pt;
            else alignG[step / 2] = pt;
            if (step < 3) {
                alignStep(step + 1);
                return;
            }
            // the blue points back onto the consultant's page, then the fit that takes them onto the black
            android.graphics.Matrix inv = new android.graphics.Matrix();
            if (!refT.invert(inv)) return;
            float[] b1 = alignG[0].clone(), b2 = alignG[1].clone();
            inv.mapPoints(b1);
            inv.mapPoints(b2);
            android.graphics.Matrix m = Review.twoPoints(alignA[0], alignA[1], b1, b2);
            if (m == null) {
                Ui.toast(this, "The two points are too close together \u2014 try again");
                return;
            }
            refT = m;
            saveRef();
            showMode = 0;
            Ui.toast(this, "Lined up \u2014 comparing again");
            runDiff();
            comparePanel();
        };
    }

    /** Sizes, capacities and tags that changed between the two. */
    private void sizesPanel() {
        LinearLayout box = panelBox();
        if (cad != null || !loadRef()) {
            box.addView(dialogCaption(cad != null ? "Works on PDF drawings." : "Pick the consultant's PDF first (Compare)."));
            if (cad == null) panelRow(box, "\uD83D\uDCC4  Pick the consultant's PDF\u2026", Ui.ACCENT, v -> pickRef());
            showToolPanel("sizes", "Sizes & tags", box);
            return;
        }
        LinearLayout acts = flowRow();
        miniChip(acts, "\u21BB Read both drawings", Ui.ACCENT, v -> runSizes());
        box.addView(acts);
        box.addView(dialogCaption("Reads the writing on both PDFs (made from CAD, not scanned) and lists every size, capacity and tag "
                + "that changed, went or was added. Line the drawings up first (Compare) so the places match."));
        if (sizeFound != null) {
            if (sizeFound.isEmpty()) box.addView(dialogCaption("No differences in sizes, capacities or tags."));
            else {
                box.addView(dialogCaption("FOUND (" + sizeFound.size() + ") \u2014 tap to go there, \u2601+ to comment"));
                for (Review.Finding f : sizeFound) findingRow(box, f.text, f.r, f.text);
            }
        }
        showToolPanel("sizes", "Sizes & tags", box);
    }

    private void runSizes() {
        if (reviewBusy) return;
        reviewBusy = true;
        busy.setVisibility(View.VISIBLE);
        final int pg = pageIndex, rp = refPage;
        final android.graphics.Matrix t = new android.graphics.Matrix(refT);
        final float rad = Math.max(page.pageWidth(), page.pageHeight()) * 0.012f;
        new Thread(() -> {
            java.util.List<Review.Finding> out = null;
            String err = null;
            int nc = 0, nr = 0;
            try {
                java.util.List<Review.Tok> con = Review.words(this, conFile(), pg);
                java.util.List<Review.Tok> ref = Review.words(this, refFile, rp);
                nc = con.size();
                nr = ref.size();
                out = Review.compareText(con, ref, t, rad);
            } catch (Throwable e) {
                err = e.getMessage();
            }
            final java.util.List<Review.Finding> fo = out;
            final String fe = err;
            final boolean none = nc == 0 || nr == 0;
            runOnUiThread(() -> {
                reviewBusy = false;
                busy.setVisibility(View.GONE);
                if (fo == null) {
                    Ui.toast(this, "Couldn't read the drawings: " + fe);
                    return;
                }
                if (none) Ui.toast(this, "One of the PDFs has no text in it (scanned?) \u2014 sizes can't be read from a picture");
                sizeFound = fo;
                if ("sizes".equals(curPanel)) sizesPanel();
            });
        }, "sheet-sizes").start();
    }

    /** The contractor's capacities and drains against the loads of the Design rooms. */
    private void checkPanel() {
        LinearLayout box = panelBox();
        java.util.List<Marks.Stamp> rooms = roomsOnPage();
        if (rooms.isEmpty() || marks.scaleOf(pageIndex) <= 0) {
            box.addView(dialogCaption("Checks the units and drains the contractor shows against the loads. It needs the scale "
                    + "and the rooms on this drawing: open it in Design, set the scale and draw the rooms, then come back."));
            panelRow(box, "\u25A6  Open in Design", Ui.ACCENT, v -> reopen(1));
            showToolPanel("check", "Check", box);
            return;
        }
        LinearLayout acts = flowRow();
        miniChip(acts, "\u21BB Check " + rooms.size() + " rooms", Ui.ACCENT, v -> runCheck());
        box.addView(acts);
        box.addView(dialogCaption("Adds up the unit capacities written in each room (kW, BTU/h, TR, HP) against its load, "
                + "and looks for drains under \u00D8100 in rooms with a WC. Needs a PDF made from CAD."));
        if (checkFound != null) {
            if (checkFound.isEmpty()) box.addView(dialogCaption("Every room checks out."));
            else {
                box.addView(dialogCaption("FOUND (" + checkFound.size() + ")"));
                for (Review.Finding f : checkFound) findingRow(box, f.text, f.r, f.text);
            }
        }
        showToolPanel("check", "Check", box);
    }

    private void runCheck() {
        if (cad != null) {
            Ui.toast(this, "Works on PDF drawings");
            return;
        }
        if (reviewBusy) return;
        reviewBusy = true;
        busy.setVisibility(View.VISIBLE);
        final int pg = pageIndex;
        final java.util.List<Marks.Stamp> rooms = roomsOnPage();
        final float mm = marks.scaleOf(pageIndex);
        final boolean pub = Store.designPublic(this);
        new Thread(() -> {
            java.util.List<Review.Finding> out = null;
            String err = null;
            try {
                out = Review.check(rooms, Review.words(this, conFile(), pg), mm, pub);
            } catch (Throwable e) {
                err = e.getMessage();
            }
            final java.util.List<Review.Finding> fo = out;
            final String fe = err;
            runOnUiThread(() -> {
                reviewBusy = false;
                busy.setVisibility(View.GONE);
                if (fo == null) {
                    Ui.toast(this, "Couldn't read the drawing: " + fe);
                    return;
                }
                checkFound = fo;
                if ("check".equals(curPanel)) checkPanel();
            });
        }, "sheet-check").start();
    }

    private java.util.List<Review.Entry> comments() {
        java.util.ArrayList<Review.Entry> out = new java.util.ArrayList<>();
        for (int p = 0; p < Math.max(pageCount, 1); p++) {
            for (Marks.Item it : marks.list(p)) {
                if (!Review.isComment(it)) continue;
                Review.Entry e = new Review.Entry();
                e.s = (Marks.Stamp) it;
                e.page = p;
                out.add(e);
            }
        }
        java.util.Collections.sort(out, (a, b) -> Integer.compare(num(a.s.tag), num(b.s.tag)));
        return out;
    }

    private static int num(String tag) {
        try {
            return Integer.parseInt(tag.substring(Review.TAG.length()));
        } catch (Exception e) {
            return 0;
        }
    }

    /** All the review comments, adding one, and the comment sheet. */
    private void commentsPanel() {
        LinearLayout box = panelBox();
        LinearLayout acts = flowRow();
        miniChip(acts, "\u2601 + Comment here", Ui.ACCENT, v -> {
            setTool(PageView.HAND);
            Ui.toast(this, "Tap the place on the drawing");
            page.pointPick = (px, py) -> {
                float s = Math.max(page.pageWidth(), page.pageHeight()) * 0.03f;
                Marks.Stamp c = addComment(new RectF(px - s, py - s, px + s, py + s), "");
                editPanel(c);
            };
        });
        miniChip(acts, "\u2B07 PDF", Ui.ACCENT, v -> commentsSave(false));
        miniChip(acts, "\u2B07 Excel", Ui.ACCENT, v -> commentsSave(true));
        box.addView(acts);
        java.util.List<Review.Entry> es = comments();
        if (es.isEmpty()) {
            box.addView(dialogCaption("No comments yet. Add them from Compare, Sizes and Check (\u2601+), or tap a place with \u201cComment here\u201d. "
                    + "Each is a red cloud with a number; tap it to write or change its comment."));
        } else {
            box.addView(dialogCaption("COMMENTS (" + es.size() + ") \u2014 tap to go there and edit"));
            for (final Review.Entry e : es) {
                String t = e.s.tag + "  \u00B7  p." + (e.page + 1) + "\n" + (e.s.note == null || e.s.note.trim().isEmpty() ? "(no comment written yet)" : e.s.note);
                TextView row = panelRow(box, t, Ui.TEXT, v -> {
                    if (e.page != pageIndex) {
                        Ui.toast(this, "It's on page " + (e.page + 1));
                        return;
                    }
                    page.showRect(e.s.rect);
                    editPanel(e.s);
                });
                row.setTextSize(12);
                row.setTypeface(Ui.REG);
            }
        }
        box.addView(dialogCaption("The sheet has each comment with a picture of the place from the drawing and a space for the contractor's reply."));
        showToolPanel("comments", "Comments", box);
    }

    private void commentsSave(boolean excel) {
        String low = name.toLowerCase(Locale.ROOT);
        String base = low.endsWith(".pdf") || low.endsWith(".dxf") ? name.substring(0, name.length() - 4) : name;
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(excel ? "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" : "application/pdf");
        i.putExtra(Intent.EXTRA_TITLE, base + " - comments" + (excel ? ".xlsx" : ".pdf"));
        try {
            startActivityForResult(i, excel ? REQ_RC_XLSX : REQ_RC_PDF);
        } catch (Exception e) {
            Ui.toast(this, "No file picker found on this device");
        }
    }

    private void commentsWrite(Uri out, boolean excel) {
        final java.util.List<Review.Entry> es = comments();
        new Thread(() -> {
            String msg;
            try (java.io.OutputStream os = getContentResolver().openOutputStream(out)) {
                java.io.File pdf = cad == null ? conFile() : null;
                Review.writeSheet(os, es, name, pdf, excel);
                msg = "Comment sheet saved (" + es.size() + ")";
            } catch (Exception e) {
                msg = "Couldn't save: " + e.getMessage();
            }
            final String m = msg;
            runOnUiThread(() -> Ui.toast(this, m));
        }, "sheet-comments").start();
    }

    private static final String[] FACES = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};

    /**
     * Opens Calculations with a new project made from this page (or every page): the rooms
     * (area, type, people, height, envelope, fixtures) and the drawn ducts and pipes (size,
     * length, and what a laid route says they carry).
     */
    private void sendToCalcs(boolean all) {
        try {
            boolean pub = Store.designPublic(this);
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("name", name + (all ? "" : " \u00B7 p." + (pageIndex + 1)));
            o.put("pub", pub);
            org.json.JSONArray rooms = new org.json.JSONArray();
            org.json.JSONArray ducts = new org.json.JSONArray(), water = new org.json.JSONArray(), drain = new org.json.JSONArray();
            int from = all ? 0 : pageIndex, to = all ? Math.max(pageCount, 1) - 1 : pageIndex;
            for (int pg = from; pg <= to; pg++) {
                float mm = marks.scaleOf(pg);
                String pre = all && pageCount > 1 ? "p." + (pg + 1) + " \u00B7 " : "";
                for (Marks.Item it : marks.list(pg)) {
                    if (it instanceof Marks.Stamp && ((Marks.Stamp) it).kind == Marks.Stamp.ROOM) {
                        Marks.Stamp s = (Marks.Stamp) it;
                        Design.R r = Design.calc(s, mm, pub);
                        org.json.JSONObject j = new org.json.JSONObject();
                        j.put("name", pre + roomName(s));
                        j.put("type", Design.clampType(s.sym));
                        j.put("area", r.area);
                        j.put("people", r.people);
                        j.put("height", s.rh);
                        j.put("cooled", r.cooled);
                        if (s.face >= 0) j.put("orient", FACES[s.face]);
                        float wall = Math.max(0, s.extW * s.rh - s.glass);
                        if (wall > 0) j.put("wall", wall);
                        if (s.glass > 0) j.put("glass", s.glass);
                        if (s.roof) j.put("roof", r.area);
                        org.json.JSONArray fx = new org.json.JSONArray();
                        for (int v : Design.fixOf(s)) fx.put(v);
                        j.put("fix", fx);
                        rooms.put(j);
                    } else if (it instanceof Marks.Run) {
                        Marks.Run r = (Marks.Run) it;
                        float len = 0;
                        for (int i = 2; i + 1 < r.n; i += 2) len += (float) Math.hypot(r.pts[i] - r.pts[i - 2], r.pts[i + 1] - r.pts[i - 1]);
                        org.json.JSONObject j = new org.json.JSONObject();
                        j.put("size", r.size == null ? "" : r.size.trim());
                        j.put("tag", pre + (r.tag == null ? "" : r.tag.trim()));
                        j.put("len", mm > 0 ? len * mm / 1000f : 0);
                        j.put("flex", r.flex);
                        if (r.lk == 4) j.put("q", r.load);
                        if (r.lk == 2) j.put("gpm", Design.flowLps(r.load) / 0.0630902f);
                        if (r.lk == 3) j.put("dfu", r.load);
                        if (r.kind == Marks.Run.DUCT) ducts.put(j);
                        else if (r.sys == 0 || r.sys == 1) water.put(j);
                        else if (r.sys == 2) drain.put(j);
                    }
                }
            }
            o.put("rooms", rooms);
            o.put("ducts", ducts);
            o.put("water", water);
            o.put("drain", drain);
            if (rooms.length() == 0 && ducts.length() + water.length() + drain.length() == 0) {
                Ui.toast(this, "Nothing to send: draw rooms (Design) or ducts and pipes first");
                return;
            }
            Intent i = new Intent(this, com.calcs.app.MainActivity.class);
            i.putExtra("mep", o.toString());
            startActivity(i);
        } catch (Exception e) {
            Ui.toast(this, "Couldn't send to Calculations: " + e.getMessage());
        }
    }

    // ---- Design: walls and spaces of any shape ----

    private static final int[] WALL_MM = {100, 150, 200, 250, 300};

    private void applyWallW() {
        float mm = marks.scaleOf(pageIndex);
        int t = Store.wallMm(this);
        page.wallW = mm > 0 ? t / mm : Ui.dp(this, 5) / page.viewScale();
    }

    private void wallsPanel() {
        LinearLayout box = panelBox();
        if (marks.scaleOf(pageIndex) <= 0) {
            TextView w = Ui.label(this, "Set the scale first, so walls get their real thickness and length.", 12, Skin.RED);
            w.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 2));
            box.addView(w);
            panelRow(box, "\u21D4  Set the scale", Ui.ACCENT, v -> scalePanel());
        }
        int wm = Store.wallBox(this) ? 2 : Store.wallChain(this) ? 0 : 1;
        box.addView(chipRow(new String[]{"\u21B3 Keep drawing", "\u2501 One at a time", "\u25AD Box of 4"}, wm, v -> {
            Store.setWallBox(this, v == 2);
            Store.setWallChain(this, v == 0);
            page.wallBox = v == 2;
            page.wallChain = v == 0;
            page.endWallChain();
            wallsPanel();
        }));
        box.addView(dialogCaption(wm == 2
                ? "Drag from one corner of a room to the other: its four walls go in at once."
                : wm == 0 ? "Drag a wall; the next drag carries on from its end (the orange dot), wherever you start it. "
                + "Close back on the first corner, or tap anywhere, to finish that run."
                : "Drag along each wall, end to end."));
        box.addView(dialogCaption("Orange squares are the corners there are. Near one, the wall snaps to it; in line with one, "
                + "an orange dashed guide shows and the end lines up \u2014 so rooms come out square."));
        if (wm == 0) panelRow(box, "\u25A0  Finish this run of walls", Ui.TEXT, v -> page.endWallChain());
        box.addView(dialogCaption("Thickness"));
        int cur = Store.wallMm(this), sel = 2;
        String[] names = new String[WALL_MM.length];
        for (int i = 0; i < WALL_MM.length; i++) {
            names[i] = WALL_MM[i] + " mm";
            if (WALL_MM[i] == cur) sel = i;
        }
        box.addView(chipRow(names, sel, v -> {
            Store.setWallMm(this, WALL_MM[v]);
            applyWallW();
        }));
        box.addView(dialogCaption("Colour of new walls"));
        box.addView(colorRow(Store.wallColor(this), c -> {
            Store.setWallColor(this, c);
            page.wallColor = c;
        }, false));
        panelRow(box, "\u25A0  Give every wall in the drawing this colour", Ui.TEXT, v -> recolorWalls(Store.wallColor(this)));
        box.addView(dialogCaption("Then Rooms \u2192 \u201cFind every room\u201d, or tap in each room. Tap a wall to change or delete it."));
        page.wallBox = Store.wallBox(this);
        page.wallChain = Store.wallChain(this);
        page.wallColor = Store.wallColor(this);
        applyWallW();
        setTool(PageView.WALL);
        showToolPanel("walls", "Walls", box);
    }

    private void recolorWalls(int c) {
        for (int p = 0; p < Math.max(pageCount, 1); p++) {
            for (Marks.Item it : marks.list(p)) if (it instanceof Marks.Stroke && ((Marks.Stroke) it).wall) ((Marks.Stroke) it).color = c;
        }
        page.refresh();
        marksChangedUi();
        saveMarks();
    }

    /** One wall: its colour, thickness, length; delete. */
    private void wallEditor(final Marks.Stroke s) {
        LinearLayout box = panelBox();
        float mm = marks.scaleOf(pageIndex);
        if (mm > 0) {
            float len = 0;
            for (int i = 2; i + 1 < s.n; i += 2) len += (float) Math.hypot(s.pts[i] - s.pts[i - 2], s.pts[i + 1] - s.pts[i - 1]);
            box.addView(dialogCaption("Length " + Marks.fmtLen(len * mm, true) + "  \u00B7  " + Math.round(s.width * mm) + " mm thick"));
        }
        box.addView(dialogCaption("Colour"));
        box.addView(colorRow(s.color, c -> {
            s.color = c;
            changed(s);
        }, false));
        panelRow(box, "\u25A0  All walls this colour", Ui.TEXT, v -> {
            Store.setWallColor(this, s.color);
            page.wallColor = s.color;
            recolorWalls(s.color);
        });
        if (mm > 0) {
            box.addView(dialogCaption("Thickness"));
            int sel = -1;
            String[] names = new String[WALL_MM.length];
            for (int i = 0; i < WALL_MM.length; i++) {
                names[i] = WALL_MM[i] + " mm";
                if (Math.abs(WALL_MM[i] - s.width * mm) < 5) sel = i;
            }
            box.addView(chipRow(names, sel, v -> {
                s.width = WALL_MM[v] / marks.scaleOf(pageIndex);
                changed(s);
            }));
        }
        panelRow(box, "\u2715  Delete wall", Skin.RED, v -> {
            marks.remove(pageIndex, s);
            page.refresh();
            marksChangedUi();
            hideToolPanel();
        });
        showToolPanel("edit", "Wall", box);
    }

    // the plan's own writing, for naming the rooms found
    private java.util.List<Review.Tok> planWords;
    private int planWordsPage = -1;

    private java.util.List<Review.Tok> planWords(int pg) {
        if (cad != null) return java.util.Collections.emptyList();
        if (planWords != null && planWordsPage == pg) return planWords;
        try {
            planWords = Review.words(this, conFile(), pg);
        } catch (Throwable e) {
            planWords = new java.util.ArrayList<>();
        }
        planWordsPage = pg;
        return planWords;
    }

    /** The room's label on the plan ("MASTER BEDROOM"), joined from the words inside it, or null. */
    private static String labelIn(java.util.List<Review.Tok> words, Marks.Stamp room) {
        java.util.ArrayList<Review.Tok> in = new java.util.ArrayList<>();
        for (Review.Tok t : words) {
            if (t.s == null || t.s.length() < 2 || !t.s.matches(".*[A-Za-z\u0600-\u06FF].*")) continue;
            if (Design.contains(room, t.r.centerX(), t.r.centerY())) in.add(t);
        }
        if (in.isEmpty()) return null;
        // lines of writing, top to bottom; the first line that names a room type wins
        java.util.Collections.sort(in, (a, b) -> Float.compare(a.r.centerY(), b.r.centerY()));
        java.util.ArrayList<java.util.ArrayList<Review.Tok>> lines = new java.util.ArrayList<>();
        for (Review.Tok t : in) {
            java.util.ArrayList<Review.Tok> last = lines.isEmpty() ? null : lines.get(lines.size() - 1);
            if (last != null && Math.abs(last.get(0).r.centerY() - t.r.centerY()) < Math.max(t.r.height(), 1f) * 0.6f) last.add(t);
            else {
                java.util.ArrayList<Review.Tok> n = new java.util.ArrayList<>();
                n.add(t);
                lines.add(n);
            }
        }
        String first = null;
        for (int li = 0; li < lines.size(); li++) {
            java.util.ArrayList<Review.Tok> l = lines.get(li);
            java.util.Collections.sort(l, (a, b) -> Float.compare(a.r.left, b.r.left));
            StringBuilder b = new StringBuilder();
            for (Review.Tok t : l) b.append(b.length() > 0 ? " " : "").append(t.s);
            String line = b.toString().trim();
            if (first == null) first = line;
            if (Design.typeFromLabel(line) >= 0) {
                // a two-line label ("MASTER" / "BEDROOM"): take the line above too
                if (li > 0 && lines.get(li - 1).size() <= 2 && line.length() < 14) {
                    StringBuilder u = new StringBuilder();
                    for (Review.Tok t : lines.get(li - 1)) u.append(u.length() > 0 ? " " : "").append(t.s);
                    if (!u.toString().matches(".*\\d.*")) line = u + " " + line;
                }
                return line.length() > 32 ? line.substring(0, 32) : line;
            }
        }
        return null;
    }

    /** Names and types the room from the plan's writing inside it, if there is any. */
    private void nameFromPlan(Marks.Stamp s, java.util.List<Review.Tok> words) {
        if (words == null || words.isEmpty()) return;
        String l = labelIn(words, s);
        if (l == null) return;
        int t = Design.typeFromLabel(l);
        if (t >= 0) {
            s.sym = t;
            s.color = Design.TYPE_COLOR[t];
        }
        s.text = l.substring(0, 1).toUpperCase(Locale.ROOT) + l.substring(1).toLowerCase(Locale.ROOT);
    }

    private boolean spaceBusy;

    @Override
    public void onSpaceTap(final float px, final float py) {
        if (groupAssign) {
            for (Marks.Item it : marks.list(pageIndex)) {
                if (it instanceof Marks.Stamp && ((Marks.Stamp) it).kind == Marks.Stamp.ROOM && Design.contains((Marks.Stamp) it, px, py)) {
                    Marks.Stamp r = (Marks.Stamp) it;
                    boolean in = curGroup.equals(Design.group(r, groupSys));
                    Design.setGroup(r, groupSys, in ? "" : curGroup);
                    changed(r);
                    Ui.toast(this, (in ? "Out of " : "Into ") + curGroup + ": " + roomName(r));
                    groupsPanel();
                    return;
                }
            }
            Ui.toast(this, "Tap inside a room");
            return;
        }
        // on a room already made: open it
        for (Marks.Item it : marks.list(pageIndex)) {
            if (it instanceof Marks.Stamp && ((Marks.Stamp) it).kind == Marks.Stamp.ROOM && Design.contains((Marks.Stamp) it, px, py)) {
                editPanel(it);
                return;
            }
        }
        if (spaceBusy) return;
        final java.util.ArrayList<Marks.Stroke> walls = new java.util.ArrayList<>();
        for (Marks.Item it : marks.list(pageIndex)) {
            if (it instanceof Marks.Stroke && ((Marks.Stroke) it).wall) walls.add((Marks.Stroke) it);
        }
        final boolean useLines = Store.spaceLines(this) && cad == null;
        if (walls.isEmpty() && !useLines) {
            Ui.toast(this, "Draw the walls first (Walls), or choose \u201cWalls + the drawing's lines\u201d");
            return;
        }
        spaceBusy = true;
        busy.setVisibility(View.VISIBLE);
        final float pw = page.pageWidth(), ph = page.pageHeight();
        final float mm = marks.scaleOf(pageIndex);
        final int pg = pageIndex;
        new Thread(() -> {
            Spaces.Found f;
            try {
                float k = Spaces.longSide(pw, ph) / Math.max(pw, ph);
                Bitmap drawing = null;
                if (useLines) {
                    android.graphics.Matrix m = new android.graphics.Matrix();
                    m.setScale(k, k);
                    drawing = Review.render(conFile(), pg, Math.max(8, Math.round(pw * k)), Math.max(8, Math.round(ph * k)), m);
                }
                float gap = mm > 0 ? 500f / mm : 6f / k;
                f = Spaces.find(walls, drawing, pw, ph, k, px, py, gap);
                if (drawing != null) drawing.recycle();
                planWords(pg);
            } catch (Throwable e) {
                f = new Spaces.Found();
                f.err = "Couldn't find the space: " + e.getMessage();
            }
            final Spaces.Found ff = f;
            runOnUiThread(() -> {
                spaceBusy = false;
                busy.setVisibility(View.GONE);
                if (ff.err != null) {
                    Ui.toast(this, ff.err);
                    return;
                }
                if (pg != pageIndex) return;
                addSpace(ff);
            });
        }, "sheet-space").start();
    }

    private void addSpace(Spaces.Found f) {
        Marks.Stamp s = makeSpace(f, 0);
        nameFromPlan(s, planWordsPage == pageIndex ? planWords : null);
        marks.add(pageIndex, s);
        page.refresh();
        marksChangedUi();
        saveMarks();
        editPanel(s);
    }

    /** A room from a found space: shape, label point, type (picked) and a name. same: rooms of its type so far. */
    private Marks.Stamp makeSpace(Spaces.Found f, int extra) {
        float x0 = Float.MAX_VALUE, y0 = Float.MAX_VALUE, x1 = -Float.MAX_VALUE, y1 = -Float.MAX_VALUE;
        for (int i = 0; i + 1 < f.poly.length; i += 2) {
            x0 = Math.min(x0, f.poly[i]);
            x1 = Math.max(x1, f.poly[i]);
            y0 = Math.min(y0, f.poly[i + 1]);
            y1 = Math.max(y1, f.poly[i + 1]);
        }
        float w = Math.max(x1 - x0, 1e-3f), h = Math.max(y1 - y0, 1e-3f);
        Marks.Stamp s = new Marks.Stamp();
        s.kind = Marks.Stamp.ROOM;
        s.sym = Design.clampType(page.roomType);
        int same = 0;
        for (Marks.Item it : marks.list(pageIndex)) {
            if (it instanceof Marks.Stamp && ((Marks.Stamp) it).kind == Marks.Stamp.ROOM && ((Marks.Stamp) it).sym == s.sym) same++;
        }
        s.text = Design.typeName(s.sym) + " " + (same + 1 + extra);
        s.color = Design.TYPE_COLOR[s.sym];
        s.th = Ui.dp(this, 13) / page.viewScale();
        s.rect.set(x0, y0, x1, y1);
        s.poly = new float[f.poly.length];
        for (int i = 0; i + 1 < f.poly.length; i += 2) {
            s.poly[i] = (f.poly[i] - x0) / w;
            s.poly[i + 1] = (f.poly[i + 1] - y0) / h;
        }
        s.pcx = (f.lx - x0) / w;
        s.pcy = (f.ly - y0) / h;
        return s;
    }

    /** Every closed space on the page that isn't a room yet becomes one, named from the plan. */
    private void findAllRooms() {
        if (spaceBusy) return;
        final java.util.ArrayList<Marks.Stroke> walls = new java.util.ArrayList<>();
        for (Marks.Item it : marks.list(pageIndex)) {
            if (it instanceof Marks.Stroke && ((Marks.Stroke) it).wall) walls.add((Marks.Stroke) it);
        }
        final boolean useLines = Store.spaceLines(this) && cad == null;
        if (walls.isEmpty() && !useLines) {
            Ui.toast(this, "Draw the walls first (Walls), or choose \u201cWalls + the drawing's lines\u201d");
            return;
        }
        spaceBusy = true;
        busy.setVisibility(View.VISIBLE);
        Ui.toast(this, "Finding the rooms on " + Spaces.CORES + " cores\u2026");
        final float pw = page.pageWidth(), ph = page.pageHeight();
        final float mm = marks.scaleOf(pageIndex);
        final int pg = pageIndex;
        new Thread(() -> {
            java.util.List<Spaces.Found> found = null;
            String err = null;
            java.util.List<Review.Tok> words = null;
            try {
                float k = Spaces.longSide(pw, ph) / Math.max(pw, ph);
                Bitmap drawing = null;
                if (useLines) {
                    android.graphics.Matrix m = new android.graphics.Matrix();
                    m.setScale(k, k);
                    drawing = Review.render(conFile(), pg, Math.max(8, Math.round(pw * k)), Math.max(8, Math.round(ph * k)), m);
                }
                float gap = mm > 0 ? 500f / mm : 6f / k;
                // the smallest room worth making: 1 m², or a small part of the page without a scale
                float minA = mm > 0 ? 1e6f / (mm * mm) : pw * ph / 2500f;
                found = Spaces.findAll(walls, drawing, pw, ph, k, gap, minA);
                if (drawing != null) drawing.recycle();
                words = planWords(pg);
            } catch (Throwable e) {
                err = e.getMessage();
            }
            final java.util.List<Spaces.Found> ff = found;
            final String fe = err;
            final java.util.List<Review.Tok> fw = words;
            runOnUiThread(() -> {
                spaceBusy = false;
                busy.setVisibility(View.GONE);
                if (ff == null) {
                    Ui.toast(this, "Couldn't find the rooms: " + fe);
                    return;
                }
                if (pg != pageIndex) return;
                int mark = marks.undoMark(), made = 0, named = 0;
                for (Spaces.Found f : ff) {
                    boolean taken = false;
                    for (Marks.Item it : marks.list(pageIndex)) {
                        if (it instanceof Marks.Stamp && ((Marks.Stamp) it).kind == Marks.Stamp.ROOM
                                && Design.contains((Marks.Stamp) it, f.lx, f.ly)) taken = true;
                    }
                    if (taken) continue;
                    Marks.Stamp s = makeSpace(f, 0);
                    String before = s.text;
                    nameFromPlan(s, fw);
                    if (!before.equals(s.text)) named++;
                    marks.add(pageIndex, s);
                    made++;
                }
                marks.squash(mark);
                page.refresh();
                marksChangedUi();
                saveMarks();
                Ui.toast(this, made == 0 ? "No new closed rooms found \u2014 check the walls close every room"
                        : made + " rooms made" + (named > 0 ? ", " + named + " named from the plan" : "")
                        + ". Tap any to check its type and fixtures.");
                if ("rooms".equals(curPanel)) roomsPanel();
            });
        }, "sheet-rooms").start();
    }

    // ---- rooms that make themselves: whenever the walls change, closed spaces become rooms ----

    private long wallSig;
    private final android.os.Handler autoH = new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean autoBusy, autoAgain;
    private Bitmap autoDrawing;
    private int autoDrawingPage = -1;
    private float autoDrawingK;

    private long wallSignature(int pg) {
        long h = 17;
        for (Marks.Item it : marks.list(pg)) {
            if (!(it instanceof Marks.Stroke) || !((Marks.Stroke) it).wall) continue;
            Marks.Stroke s = (Marks.Stroke) it;
            h = h * 31 + s.n;
            h = h * 31 + Float.floatToIntBits(s.width);
            for (int i = 0; i < s.n; i++) h = h * 31 + Float.floatToIntBits(s.pts[i]);
        }
        return h;
    }

    private void wallsMaybeChanged() {
        if (!Store.autoRooms(this) || page == null) return;
        long sig = wallSignature(pageIndex);
        if (sig == wallSig) return;
        wallSig = sig;
        autoH.removeCallbacksAndMessages(null);
        autoH.postDelayed(this::autoRooms, 450);
    }

    /** Finds the closed spaces now; new ones become rooms, auto rooms follow their walls. */
    private void autoRooms() {
        if (autoBusy) {
            autoAgain = true;
            return;
        }
        final java.util.ArrayList<Marks.Stroke> walls = new java.util.ArrayList<>();
        for (Marks.Item it : marks.list(pageIndex)) {
            if (it instanceof Marks.Stroke && ((Marks.Stroke) it).wall) walls.add((Marks.Stroke) it);
        }
        if (walls.isEmpty()) return;
        final boolean useLines = Store.spaceLines(this) && cad == null;
        final float pw = page.pageWidth(), ph = page.pageHeight();
        final float mm = marks.scaleOf(pageIndex);
        final int pg = pageIndex;
        final long sig = wallSig;
        autoBusy = true;
        new Thread(() -> {
            java.util.List<Spaces.Found> found = null;
            java.util.List<Review.Tok> words = null;
            try {
                // quick enough to follow each wall: a bit coarser than "Find every room"
                float k = Math.min(3000, Spaces.longSide(pw, ph)) / Math.max(pw, ph);
                Bitmap drawing = null;
                if (useLines) {
                    if (autoDrawing == null || autoDrawingPage != pg || autoDrawingK != k) {
                        if (autoDrawing != null) autoDrawing.recycle();
                        android.graphics.Matrix m = new android.graphics.Matrix();
                        m.setScale(k, k);
                        autoDrawing = Review.render(conFile(), pg, Math.max(8, Math.round(pw * k)), Math.max(8, Math.round(ph * k)), m);
                        autoDrawingPage = pg;
                        autoDrawingK = k;
                    }
                    drawing = autoDrawing;
                }
                float gap = mm > 0 ? 500f / mm : 6f / k;
                float minA = mm > 0 ? 1e6f / (mm * mm) : pw * ph / 2500f;
                found = Spaces.findAll(walls, drawing, pw, ph, k, gap, minA);
                words = planWords(pg);
            } catch (Throwable ignored) {
            }
            final java.util.List<Spaces.Found> ff = found;
            final java.util.List<Review.Tok> fw = words;
            runOnUiThread(() -> {
                autoBusy = false;
                if (ff != null && pg == pageIndex && sig == wallSig) applyAutoRooms(ff, fw);
                if (autoAgain) {
                    autoAgain = false;
                    autoRooms();
                }
            });
        }, "sheet-autorooms").start();
    }

    private void applyAutoRooms(java.util.List<Spaces.Found> spaces, java.util.List<Review.Tok> words) {
        java.util.List<Marks.Stamp> rooms = roomsOnPage();
        int made = 0;
        boolean changedAny = false;
        int mark = marks.undoMark();
        for (Spaces.Found f : spaces) {
            // which rooms sit in this space (by their label point)
            java.util.ArrayList<Marks.Stamp> inside = new java.util.ArrayList<>();
            Marks.Stamp probe = makeSpace(f, 0);
            for (Marks.Stamp r : rooms) {
                float[] c = Design.centre(r);
                if (Design.contains(probe, c[0], c[1])) inside.add(r);
            }
            if (inside.isEmpty()) {
                Marks.Stamp s = probe;
                s.auto = true;
                nameFromPlan(s, words);
                marks.add(pageIndex, s);
                rooms.add(s);
                made++;
                continue;
            }
            // one room per space: an auto room (or a shaped one) takes the space's new outline
            Marks.Stamp keep = inside.get(0);
            for (Marks.Stamp r : inside) if (!r.auto) {
                keep = r;
                break;
            }
            if (keep.poly != null && !sameShape(keep, probe)) {
                keep.rect.set(probe.rect);
                keep.poly = probe.poly;
                keep.pcx = probe.pcx;
                keep.pcy = probe.pcy;
                changedAny = true;
            }
            // extra auto rooms in one space (a wall taken away joined two rooms): the user's / first one stays
            for (Marks.Stamp r : inside) {
                if (r != keep && r.auto) {
                    marks.remove(pageIndex, r);
                    rooms.remove(r);
                    changedAny = true;
                }
            }
        }
        marks.squash(mark);
        if (made > 0 || changedAny) {
            page.refresh();
            bUndo.setDim(!marks.canUndo());
            bRedo.setDim(!marks.canRedo());
            saveMarks();
            if ("rooms".equals(curPanel) || "loads".equals(curPanel)) {
                if ("rooms".equals(curPanel)) roomsPanel();
                else loadsPanel();
            }
        }
        if (made > 0) Ui.toast(this, made == 1 ? "A room was made where the walls closed \u2014 tap it to set its type"
                : made + " rooms made where the walls closed");
    }

    private static boolean sameShape(Marks.Stamp a, Marks.Stamp b) {
        float tol = Math.max(a.rect.width(), a.rect.height()) * 0.01f;
        return Math.abs(a.rect.left - b.rect.left) < tol && Math.abs(a.rect.top - b.rect.top) < tol
                && Math.abs(a.rect.right - b.rect.right) < tol && Math.abs(a.rect.bottom - b.rect.bottom) < tol
                && a.poly != null && b.poly != null && a.poly.length == b.poly.length;
    }

    // ---- Groups: rooms served together, per system ----

    private int groupSys = Design.G_AC;
    private String curGroup = "";
    private boolean groupAssign;
    private static final float[] REACH_M = {5, 8, 12, 0};
    private static final float[] CAP_KW = {7.1f, 11.2f, 14f, 22.4f, 0};
    private int reachSel = 1, capSel = 2;

    private void groupsPanel() {
        LinearLayout box = panelBox();
        java.util.List<Marks.Stamp> rooms = roomsOnPage();
        if (rooms.isEmpty()) {
            box.addView(dialogCaption("Draw the rooms first (Walls, Rooms)."));
            showToolPanel("groups", "Groups", box);
            return;
        }
        box.addView(chipRow(new String[]{"\u2744 AC", "\u25CF Water supply", "\u25BC Drainage"}, groupSys - 1, v -> {
            groupSys = v + 1;
            curGroup = "";
            groupsPanel();
        }));
        page.groupView = groupSys;
        page.invalidate();
        final float mm = marks.scaleOf(pageIndex);
        float[] mms = new float[rooms.size()];
        java.util.Arrays.fill(mms, mm);
        java.util.List<String> gs = Design.groups(rooms, groupSys);
        if (curGroup.isEmpty() || !gs.contains(curGroup)) curGroup = gs.isEmpty() ? Design.nextGroup(rooms, groupSys) : gs.get(0);

        box.addView(dialogCaption(groupSys == Design.G_AC
                ? "Rooms served by one VRF system / ducted unit. Each group gets its own totals, outdoor unit and route."
                : groupSys == Design.G_WS ? "Wet rooms fed by one riser / branch. Each group gets its own flow and pipe size."
                : "Wet rooms draining to one stack. Each group gets its own DFU and stack size."));
        // automatic
        box.addView(dialogCaption("GROUP AUTOMATICALLY \u2014 rooms near each other"));
        box.addView(chipRow(new String[]{"within 5 m", "8 m", "12 m", "whole floor"}, reachSel, v -> reachSel = v));
        if (groupSys == Design.G_AC) {
            box.addView(chipRow(new String[]{"\u2264 7.1 kW", "\u2264 11.2", "\u2264 14", "\u2264 22.4", "no limit"}, capSel, v -> capSel = v));
        }
        panelRow(box, "\u2726  Group the " + (groupSys == Design.G_AC ? "air-conditioned rooms" : "wet rooms") + " now", Ui.ACCENT, v -> {
            float reach = REACH_M[reachSel] > 0 && mm > 0 ? REACH_M[reachSel] * 1000f / mm : Float.MAX_VALUE;
            if (REACH_M[reachSel] > 0 && mm <= 0) reach = Math.max(page.pageWidth(), page.pageHeight()) * 0.12f;
            float cap = groupSys == Design.G_AC ? CAP_KW[capSel] : 0;
            int n = Design.autoGroup(rooms, mm, Store.designPublic(this), groupSys, reach, cap);
            page.refresh();
            marksChangedUi();
            saveMarks();
            curGroup = "";
            Ui.toast(this, n + (n == 1 ? " group" : " groups") + " made \u2014 tap rooms below to move them between groups");
            groupsPanel();
        });
        // by hand
        box.addView(dialogCaption("BY HAND \u2014 pick a group, then tap rooms on the plan to put them in (tap again to take out)"));
        java.util.ArrayList<String> names = new java.util.ArrayList<>(gs);
        if (!names.contains(curGroup)) names.add(curGroup);
        box.addView(scrollRow(chipRow(names.toArray(new String[0]), names.indexOf(curGroup), v -> {
            curGroup = names.get(v);
            groupsPanel();
        })));
        LinearLayout acts = flowRow();
        miniChip(acts, "+ New group", Ui.ACCENT, v -> {
            java.util.ArrayList<Marks.Stamp> tmp = new java.util.ArrayList<>(rooms);
            String g = Design.nextGroup(tmp, groupSys);
            // a name not yet on any room, and not the one being filled
            if (g.equals(curGroup)) {
                Marks.Stamp fake = new Marks.Stamp();
                Design.setGroup(fake, groupSys, curGroup);
                tmp.add(fake);
                g = Design.nextGroup(tmp, groupSys);
            }
            curGroup = g;
            groupsPanel();
        });
        boolean anyPicked = false;
        for (Marks.Item it : page.picked) if (it instanceof Marks.Stamp && ((Marks.Stamp) it).kind == Marks.Stamp.ROOM) anyPicked = true;
        if (anyPicked) {
            miniChip(acts, "Put the selected rooms in " + curGroup, Ui.TEXT, v -> {
                for (Marks.Item it : page.picked) {
                    if (it instanceof Marks.Stamp && ((Marks.Stamp) it).kind == Marks.Stamp.ROOM) Design.setGroup((Marks.Stamp) it, groupSys, curGroup);
                }
                page.refresh();
                saveMarks();
                groupsPanel();
            });
        }
        box.addView(acts);
        box.addView(dialogCaption("Rename " + curGroup));
        final String old = curGroup;
        liveField(box, curGroup, "e.g. AC-Ground floor", false, t -> {
            String nn = t.trim();
            if (nn.isEmpty()) return;
            for (Marks.Stamp r : rooms) if (old.equals(Design.group(r, groupSys))) Design.setGroup(r, groupSys, nn);
            curGroup = nn;
            page.refresh();
            saveMarks();
        });
        // totals
        if (!gs.isEmpty()) {
            box.addView(dialogCaption("GROUPS"));
            for (String g : gs) {
                TextView gv = Ui.label(this, Design.groupSummary(rooms, mms, Store.designPublic(this), groupSys, g), 12, Ui.TEXT);
                gv.setPadding(Ui.dp(this, 8), Ui.dp(this, 5), Ui.dp(this, 8), Ui.dp(this, 5));
                gv.setBackground(Ui.round((Design.groupColor(g) & 0x00FFFFFF) | (g.equals(curGroup) ? 0x55000000 : 0x26000000), Ui.dp(this, 8)));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.topMargin = Ui.dp(this, 4);
                final String gg = g;
                gv.setOnClickListener(v -> {
                    curGroup = gg;
                    groupsPanel();
                });
                box.addView(gv, lp);
            }
            int none = 0;
            for (Marks.Stamp r : rooms) {
                Design.R c = Design.calc(r, mm, Store.designPublic(this));
                if (Design.serves(r, groupSys, c) && Design.group(r, groupSys).isEmpty()) none++;
            }
            if (none > 0) box.addView(dialogCaption(none + (none == 1 ? " room" : " rooms") + " of this system in no group yet (grey on the plan)."));
            panelRow(box, "\u2715  Clear all " + Design.G_NAMES[groupSys] + " groups", Skin.RED, v -> {
                for (Marks.Stamp r : rooms) Design.setGroup(r, groupSys, "");
                page.refresh();
                saveMarks();
                curGroup = "";
                groupsPanel();
            });
        }
        box.addView(dialogCaption("Routes can then be laid group by group (Routes \u2192 Only for a group); Loads and the schedule show each group's totals."));
        groupAssign = true;
        setTool(PageView.SPACE);
        showToolPanel("groups", "Groups", box);
    }

    // ---- fixtures drawn on the plan count for their rooms; routes laid to them in one go ----

    /** Rooms with fixture symbols in them take their fixture counts from those symbols. */
    private void syncFixtures() {
        java.util.List<Marks.Stamp> rooms = null;
        java.util.List<Marks.Item> items = marks.list(pageIndex);
        boolean anyFix = false;
        for (Marks.Item it : items) {
            if (it instanceof Marks.Stamp && ((Marks.Stamp) it).kind == Marks.Stamp.SYM && Design.fixOfSym(((Marks.Stamp) it).sym) >= 0) {
                anyFix = true;
                break;
            }
        }
        if (!anyFix) return;
        rooms = roomsOnPage();
        for (Marks.Stamp r : rooms) {
            int[] cnt = new int[Design.FIX.length];
            boolean any = false;
            for (Marks.Item it : items) {
                if (!(it instanceof Marks.Stamp)) continue;
                Marks.Stamp f = (Marks.Stamp) it;
                if (f.kind != Marks.Stamp.SYM) continue;
                int k = Design.fixOfSym(f.sym);
                if (k < 0 || !Design.contains(r, f.rect.centerX(), f.rect.centerY())) continue;
                cnt[k]++;
                any = true;
            }
            if (any) r.fix = cnt;
        }
    }

    private static final class RouteJob {
        int k;                 // 0 copper, 2 water, 3 drainage (as in doRoute)
        String label;
        final java.util.ArrayList<RectF> tg = new java.util.ArrayList<>();
        final java.util.ArrayList<Float> ld = new java.util.ArrayList<>();
        final java.util.ArrayList<String> bs = new java.util.ArrayList<>();
        boolean wc;
        float sx = Float.NaN, sy;
    }

    private Marks.Stamp roomAt(float x, float y) {
        for (Marks.Stamp r : roomsOnPage()) if (Design.contains(r, x, y)) return r;
        return null;
    }

    private Marks.Stamp nearestSym(int[] syms, float x, float y) {
        Marks.Stamp best = null;
        double bd = Double.MAX_VALUE;
        for (Marks.Item it : marks.list(pageIndex)) {
            if (!(it instanceof Marks.Stamp) || ((Marks.Stamp) it).kind != Marks.Stamp.SYM) continue;
            Marks.Stamp s = (Marks.Stamp) it;
            boolean want = false;
            for (int v : syms) want |= s.sym == v;
            if (!want) continue;
            double d = Math.hypot(s.rect.centerX() - x, s.rect.centerY() - y);
            if (d < bd) {
                bd = d;
                best = s;
            }
        }
        return best;
    }

    private static float kwOf(String size) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+(\\.\\d+)?)\\s*kW").matcher(size == null ? "" : size);
        return m.find() ? Float.parseFloat(m.group(1)) : 0;
    }

    /** Everything: water and drainage to each fixture, copper to each indoor unit, group by group. */
    private void autoRoutes() {
        boolean pub = Store.designPublic(this);
        float mm = marks.scaleOf(pageIndex);
        java.util.LinkedHashMap<String, RouteJob> jobs = new java.util.LinkedHashMap<>();
        for (Marks.Item it : marks.list(pageIndex)) {
            if (!(it instanceof Marks.Stamp) || ((Marks.Stamp) it).kind != Marks.Stamp.SYM) continue;
            Marks.Stamp f = (Marks.Stamp) it;
            Marks.Stamp room = roomAt(f.rect.centerX(), f.rect.centerY());
            int fx = Design.fixOfSym(f.sym);
            if (fx >= 0) {
                float ws = pub ? Design.WSFU_PUB[fx] : Design.WSFU_PRI[fx];
                float df = pub ? Design.DFU_PUB[fx] : Design.DFU_PRI[fx];
                if (ws > 0) {
                    String g = room != null ? room.gWs : "";
                    RouteJob j = jobs.get("w" + g);
                    if (j == null) {
                        j = new RouteJob();
                        j.k = 2;
                        j.label = "cold water" + (g.isEmpty() ? "" : " (" + g + ")");
                        jobs.put("w" + g, j);
                    }
                    j.tg.add(new RectF(f.rect));
                    j.ld.add(ws);
                    j.bs.add(Design.waterPipe(Design.flowLps(ws), 20));
                }
                if (df > 0) {
                    String g = room != null ? room.gDr : "";
                    RouteJob j = jobs.get("d" + g);
                    if (j == null) {
                        j = new RouteJob();
                        j.k = 3;
                        j.label = "drainage" + (g.isEmpty() ? "" : " (" + g + ")");
                        jobs.put("d" + g, j);
                    }
                    j.tg.add(new RectF(f.rect));
                    j.ld.add(df);
                    j.bs.add(Design.drainBranch(df, fx == 0));
                    j.wc |= fx == 0;
                }
            } else if (Design.isIndoorUnit(f.sym)) {
                float kw = kwOf(f.size);
                if (kw <= 0 && room != null) {
                    Design.R c = Design.calc(room, mm, pub);
                    kw = c.unitKw;
                }
                if (kw <= 0) kw = 3.6f;
                String g = room != null ? room.gAc : "";
                RouteJob j = jobs.get("a" + g);
                if (j == null) {
                    j = new RouteJob();
                    j.k = 0;
                    j.label = "VRF copper" + (g.isEmpty() ? "" : " (" + g + ")");
                    jobs.put("a" + g, j);
                }
                j.tg.add(new RectF(f.rect));
                j.ld.add(kw);
                j.bs.add(Design.branchCu(kw));
            }
        }
        if (jobs.isEmpty()) {
            Ui.toast(this, "Place the fixtures and indoor units first (MEP \u2192 Plumbing / HVAC)");
            return;
        }
        // start points already on the plan: the nearest tank / meter, manhole / gully, outdoor unit
        for (RouteJob j : jobs.values()) {
            float cx = 0, cy = 0;
            for (RectF r : j.tg) {
                cx += r.centerX();
                cy += r.centerY();
            }
            cx /= j.tg.size();
            cy /= j.tg.size();
            int[] src = j.k == 2 ? new int[]{25, 24} : j.k == 3 ? new int[]{22, 23, 21} : new int[]{30};
            Marks.Stamp s = nearestSym(src, cx, cy);
            if (s != null) {
                j.sx = s.rect.centerX();
                j.sy = s.rect.centerY();
            }
        }
        routeMark = marks.undoMark();
        routeCount = 0;
        runJobs(new java.util.ArrayList<>(jobs.values()), 0);
    }

    private int routeMark, routeCount;

    private void runJobs(final java.util.List<RouteJob> jobs, final int i) {
        if (i >= jobs.size()) {
            marks.squash(routeMark);
            page.refresh();
            marksChangedUi();
            saveMarks();
            Ui.toast(this, routeCount + " systems routed. One Undo takes them all away; drag any pipe to re-route it \u2014 the pipes joined to it follow.");
            return;
        }
        final RouteJob j = jobs.get(i);
        if (Float.isNaN(j.sx)) {
            setTool(PageView.HAND);
            Ui.toast(this, "Tap where the " + j.label + " starts (" + (j.k == 2 ? "riser / tank" : j.k == 3 ? "stack / manhole" : "outdoor unit") + ")");
            page.pointPick = (px, py) -> {
                j.sx = px;
                j.sy = py;
                runJobs(jobs, i);
            };
            return;
        }
        float[] loads = new float[j.ld.size()];
        for (int q = 0; q < loads.length; q++) loads[q] = j.ld.get(q);
        final boolean wc = j.wc;
        PageView.Sizer main = j.k == 0 ? (l, c) -> Design.mainCu(l) : j.k == 2 ? (l, c) -> Design.waterPipe(Design.flowLps(l), 25)
                : (l, c) -> Design.drainMain(l, wc);
        int sys = j.k == 0 ? 11 : j.k == 2 ? 0 : 2;
        page.route(Marks.Run.PIPE, sys, j.sx, j.sy, j.tg.toArray(new RectF[0]), loads, main, j.bs.toArray(new String[0]),
                j.k == 0 ? 1 : j.k == 2 ? 2 : 3);
        routeCount++;
        runJobs(jobs, i + 1);
    }

    // ---- Edit after the design: sizes in bulk, and any writing found to be wrong ----

    private boolean fixAll;
    private String findText = "", replText = "";

    private String sysName(Marks.Run r) {
        if (r.flex) return "Flexible duct";
        return r.kind == Marks.Run.DUCT ? Mep.DUCT_NAMES[Math.max(0, Math.min(Mep.DUCT_NAMES.length - 1, r.sys))]
                : Mep.PIPE_SHORT[Math.max(0, Math.min(Mep.PIPE_SHORT.length - 1, r.sys))];
    }

    private void fixPanel() {
        LinearLayout box = panelBox();
        box.addView(chipRow(new String[]{"This page", "All pages"}, fixAll ? 1 : 0, v -> {
            fixAll = v == 1;
            fixPanel();
        }));
        // every size in use, system by system: tap one to change all of them at once
        java.util.LinkedHashMap<String, java.util.ArrayList<Marks.Run>> sizes = new java.util.LinkedHashMap<>();
        int from = fixAll ? 0 : pageIndex, to = fixAll ? Math.max(pageCount, 1) - 1 : pageIndex;
        for (int p = from; p <= to; p++) {
            for (Marks.Item it : marks.list(p)) {
                if (!(it instanceof Marks.Run)) continue;
                Marks.Run r = (Marks.Run) it;
                String key = sysName(r) + "\u0000" + (r.size == null ? "" : r.size.trim());
                java.util.ArrayList<Marks.Run> l = sizes.get(key);
                if (l == null) sizes.put(key, l = new java.util.ArrayList<>());
                l.add(r);
            }
        }
        box.addView(dialogCaption("SIZES \u2014 tap one to change every run of that size in that system (widths, fittings and labels follow)"));
        if (sizes.isEmpty()) box.addView(dialogCaption("No pipes or ducts here yet."));
        java.util.ArrayList<String> keys = new java.util.ArrayList<>(sizes.keySet());
        java.util.Collections.sort(keys);
        for (String key : keys) {
            final java.util.ArrayList<Marks.Run> runs = sizes.get(key);
            String[] kv = key.split("\u0000", -1);
            float len = 0;
            for (Marks.Run r : runs) len += r.lengthPage();
            float mm = marks.scaleOf(pageIndex);
            String extra = mm > 0 && !fixAll ? "  \u00B7  " + Marks.fmtLen(len * mm, true) : "";
            TextView row = panelRow(box, kv[0] + "   " + (kv[1].isEmpty() ? "(no size)" : kv[1]) + "   \u00D7" + runs.size() + extra,
                    Ui.TEXT, v -> changeSize(runs, kv[0], kv[1]));
            row.setTextSize(12.5f);
        }
        panelRow(box, "\u2310  Put an elbow at every corner on this page", Ui.TEXT, v -> {
            int n = page.elbowAllCorners();
            page.refresh();
            marksChangedUi();
            saveMarks();
            Ui.toast(this, n == 0 ? "Every corner already has its elbow" : n + (n == 1 ? " elbow" : " elbows") + " put in");
        });
        // find & replace in any writing
        box.addView(dialogCaption("FIND & REPLACE \u2014 sizes, tags, notes, room names, unit labels, text and dimensions"));
        final TextView count = Ui.label(this, "", 12, Ui.DIM);
        final Runnable recount = () -> {
            int n = findText.isEmpty() ? 0 : replaceText(findText, replText, false);
            count.setText(findText.isEmpty() ? "" : n == 0 ? "Not found" : n + (n == 1 ? " place" : " places") + " with \u201c" + findText + "\u201d");
        };
        liveField(box, findText, "Find (e.g. \u00D875, FCU-1, Bedrom)", false, t -> {
            findText = t;
            recount.run();
        });
        liveField(box, replText, "Replace with", false, t -> replText = t);
        box.addView(count);
        recount.run();
        LinearLayout acts = flowRow();
        miniChip(acts, "Replace all", Ui.ACCENT, v -> {
            if (findText.isEmpty()) {
                Ui.toast(this, "Type what to find first");
                return;
            }
            int n = replaceText(findText, replText, true);
            page.refresh();
            marksChangedUi();
            saveMarks();
            Ui.toast(this, n == 0 ? "Not found" : n + " replaced");
            fixPanel();
        });
        box.addView(acts);
        box.addView(dialogCaption("To fix one thing only, tap it on the drawing: every pipe, duct, fitting, unit, room and note opens its own panel."));
        showToolPanel("fix", "Edit", box);
    }

    private void changeSize(final java.util.List<Marks.Run> runs, String sys, String size) {
        LinearLayout box = panelBox();
        box.addView(dialogCaption(sys + " \u00B7 " + (size.isEmpty() ? "no size" : size) + " \u00B7 " + runs.size() + " runs"));
        final String[] val = {size};
        liveField(box, size, "New size, e.g. \u00D832 or 600x300", false, t -> val[0] = t.trim());
        LinearLayout acts = flowRow();
        miniChip(acts, "Change all " + runs.size(), Ui.ACCENT, v -> {
            for (Marks.Run r : runs) {
                r.size = val[0];
                if (marks.list(pageIndex).contains(r)) page.sizeToWidth(r);
            }
            page.refresh();
            marksChangedUi();
            saveMarks();
            Ui.toast(this, runs.size() + " runs now " + val[0]);
            fixPanel();
        });
        miniChip(acts, "\u2039 Back", Ui.TEXT, v -> fixPanel());
        box.addView(acts);
        showToolPanel("fix", "Change size", box);
    }

    private static String rep(String s, String find, String repl, int[] n, boolean doIt) {
        if (s == null || s.isEmpty()) return s;
        int at = s.indexOf(find), c = 0;
        while (at >= 0) {
            c++;
            at = s.indexOf(find, at + find.length());
        }
        n[0] += c;
        return doIt && c > 0 ? s.replace(find, repl) : s;
    }

    /** Counts (and with doIt, makes) the replacement everywhere in scope. */
    private int replaceText(String find, String repl, boolean doIt) {
        int[] n = {0};
        int from = fixAll ? 0 : pageIndex, to = fixAll ? Math.max(pageCount, 1) - 1 : pageIndex;
        for (int p = from; p <= to; p++) {
            for (Marks.Item it : marks.list(p)) {
                if (it instanceof Marks.Run) {
                    Marks.Run r = (Marks.Run) it;
                    String before = r.size;
                    r.size = rep(r.size, find, repl, n, doIt);
                    r.tag = rep(r.tag, find, repl, n, doIt);
                    r.note = rep(r.note, find, repl, n, doIt);
                    if (doIt && before != null && !before.equals(r.size) && p == pageIndex) page.sizeToWidth(r);
                } else if (it instanceof Marks.Fit) {
                    Marks.Fit f = (Marks.Fit) it;
                    f.size = rep(f.size, find, repl, n, doIt);
                    f.tag = rep(f.tag, find, repl, n, doIt);
                    f.note = rep(f.note, find, repl, n, doIt);
                } else if (it instanceof Marks.Stamp) {
                    Marks.Stamp s = (Marks.Stamp) it;
                    s.text = rep(s.text, find, repl, n, doIt);
                    s.tag = rep(s.tag, find, repl, n, doIt);
                    s.size = rep(s.size, find, repl, n, doIt);
                    s.note = rep(s.note, find, repl, n, doIt);
                } else if (it instanceof Marks.Dim) {
                    Marks.Dim d = (Marks.Dim) it;
                    d.text = rep(d.text, find, repl, n, doIt);
                }
            }
        }
        return n[0];
    }
}
