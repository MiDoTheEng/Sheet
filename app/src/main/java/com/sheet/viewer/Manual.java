package com.sheet.viewer;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The user manual, written as a PDF on the device (always matching the version installed). */
final class Manual {
    private Manual() {}

    // ---- what the manual says ----

    private static final int CHAPTER = 0, H2 = 1, P = 2, BULLETS = 3, STEPS = 4, TOOL = 5, TIP = 6;

    private static final class Block {
        int kind, icon = -1;
        String title, text;
        String[] items;

        Block(int kind, String title, String text) {
            this.kind = kind;
            this.title = title;
            this.text = text;
        }
    }

    private static final ArrayList<Block> B = new ArrayList<>();

    private static void chapter(String t, String intro) {
        B.add(new Block(CHAPTER, t, intro));
    }

    private static void h2(String t) {
        B.add(new Block(H2, t, null));
    }

    private static void p(String t) {
        B.add(new Block(P, null, t));
    }

    private static void bullets(String... items) {
        Block b = new Block(BULLETS, null, null);
        b.items = items;
        B.add(b);
    }

    private static void steps(String... items) {
        Block b = new Block(STEPS, null, null);
        b.items = items;
        B.add(b);
    }

    private static void tool(int icon, String name, String what) {
        Block b = new Block(TOOL, name, what);
        b.icon = icon;
        B.add(b);
    }

    private static void tip(String t) {
        B.add(new Block(TIP, null, t));
    }

    static {
        chapter("Getting started", "MEP has four parts. Pick one on the start screen, then open a drawing.");
        tool(ToolButton.PEN, "Draw", "Mark up PDF and DXF drawings on site: pipes, ducts, equipment, valves, notes, clouds, signature, date, stamps, dimensions and quantities.");
        tool(ToolButton.ROOM, "Design", "Draw the walls and rooms on a plan: cooling loads, fresh air, exhaust, water supply and drainage are worked out, and the routes are laid for you.");
        tool(ToolButton.COMPARE, "Review", "Lay the contractor's drawing over the consultant's: see every difference in colour, every changed size, check units against loads, and write a comment sheet.");
        tool(ToolButton.LOADS, "Calculations", "Water supply, drainage, rainwater, fire fighting and HVAC calculations with PDF and Excel reports. Design can fill them from the drawing.");
        h2("Opening a drawing");
        bullets("Tap Draw, Design or Review, then \u201cOpen drawing\u201d and pick a PDF or DXF file.",
                "Files you opened are listed under Recent; tap one to open it again. Press and hold to take it off the list (the file itself stays).",
                "Inside a drawing, the button at the top left of the bar (\u270E Draw \u25BE) opens the same drawing in another part, keeping everything you did.");
        h2("Moving around");
        bullets("Two fingers: zoom and move the drawing. It stays sharp at any zoom.",
                "With a pen (stylus): the pen draws, your fingers zoom and pan \u2014 so you never draw by accident.",
                "\u2039 and \u203A at the top turn the pages; the number between them shows where you are.",
                "Undo and Redo sit right under the bar, large enough not to miss.");
        h2("Saving");
        bullets("Everything you draw is kept with the drawing by itself; close the app and it's there next time.",
                "Save makes a PDF with your markup on it: as a new copy, or over the original file.",
                "A Site notes page is added at the end, listing every numbered note.");

        chapter("Draw \u2014 markup on drawings", "The bar at the bottom holds the tools; most open a small floating panel. Tap a tool again to close it. Bar moves the bar to another side of the screen.");
        tool(ToolButton.PAN, "Move", "Drag the drawing, or touch any item and drag it to move it. Tap an item to open its panel: size, colour, text, rotate, delete.");
        tool(ToolButton.SELECT, "Select", "Drag a box round several items. Then: pick similar items, same size, move them together, change their colour, convert pipe \u2194 duct, delete, or get Quantities (PDF / Excel).");
        tool(ToolButton.PEN, "Pen", "Freehand pen, marker (see-through) and eraser, in any colour and thickness. Polyline: straight legs like AutoCAD; tap the polyline afterwards to turn it into a pipe or duct.");
        tool(ToolButton.TEXT, "Text", "Tap where the text goes and type. Change size, font, colour and frame later by tapping it.");
        tool(ToolButton.SIGN, "Sign", "Place your signature picture; crop it once, then drag and resize where it goes.");
        tool(ToolButton.DATE, "Date", "Today's date in the format you choose, with or without a frame.");
        tool(ToolButton.STAMP, "Stamp", "Your own stamps (APPROVED, REVISE\u2026), in a frame if you like.");
        tool(ToolButton.TICK, "Tick", "A green tick or red cross in a square: for checking items off a drawing.");
        tool(ToolButton.SHAPES, "Shape", "Rectangles, squares, ovals, clouds and notes with an arrow, drawn by dragging.");
        tool(ToolButton.SCALE, "Scale", "Tell the app the drawing's scale (two points and their real distance, or 1:50 / 1:100). Lengths, sizes and areas then come out real.");
        tool(ToolButton.DIM, "Dim", "Dimensions between two points, with arrows or ticks, in the colour you pick; the number can be typed over and put back.");
        h2("MEP: pipes, ducts and equipment");
        steps("Tap MEP at the top. Pick a sector (HVAC, plumbing, drainage, fire fighting, electrical\u2026), then the item.",
                "Pipes and ducts: pick the system and size, then drag to draw. Ortho keeps lines straight (Ortho 45 allows 45\u00B0).",
                "Equipment, fixtures and valves: tap or drag where they go. Dropped on a pipe or duct, they sit on it. The next one comes out the same size and turn as the last.",
                "\u2039 goes back to the sectors.");
        bullets("Start a pipe from the end of another and it carries on at the same size; at an angle an elbow goes in.",
                "Start from the side of a pipe for a branch: a tee (pipes) or a take-off (ducts). Two branches off an elbow make a cross.",
                "Change the size as you go and a reducer goes in. Straight runs joined end to end become one.",
                "Drag from just outside a unit's edge (an AC unit, a pump\u2026) to draw the pipe or duct that leaves it.",
                "Flexible ducts curve by themselves, with a collar at both ends, and follow a diffuser when you move it.",
                "Tap a pipe or duct to change its size (it is redrawn to that width), system, thickness, colour, or to add its dimension. Tap a fitting or unit to change it.",
                "Moving a pipe? The pipes joined to it stretch with it.");

        chapter("Design \u2014 rooms, loads and routes", "Open a plan in Design. The bar holds Walls, Rooms, Groups, Edit, Loads and Routes. Set the Scale first: every area, load and length depends on it.");
        tool(ToolButton.WALL, "Walls", "Draw the walls. Keep drawing: each drag carries on from the last end (the orange dot) until you close back on the first corner or tap. One at a time, or Box of 4 for a whole rectangular room in one drag.");
        bullets("Orange squares mark every wall corner. Near one, the wall snaps onto it.",
                "In line with a corner, an orange dashed guide shows and the end locks onto it \u2014 so rooms come out square.",
                "Choose the thickness (100\u2013300 mm) and colour. Tap a wall later to change its colour or thickness, or delete it.");
        tool(ToolButton.ROOM, "Rooms", "Rooms appear by themselves as soon as walls close a space, in its real shape (L, T, angled\u2026).");
        bullets("Find every room at once: every closed space becomes a room in one go.",
                "Tap inside walls: makes the room you tap. Walls + the drawing's lines: lets the plan's own lines bound rooms (door openings are closed).",
                "Names and types come from the plan's writing inside each room (BEDROOM, KITCHEN, W.C, \u0645\u0637\u0628\u062E\u2026) when the PDF was made from CAD.",
                "Drag a rectangle: for quick rectangular rooms.",
                "Rooms stay with their walls: move a wall and the room follows; a wall across a room splits it; take a wall away and two rooms join.");
        h2("A room's panel");
        p("Tap a room's name to open it. It shows the area, volume, people, cooling load (kW, TR, BTU/h), supply air, fresh air, exhaust, the indoor unit and its copper, and the water and drainage it needs.");
        bullets("Type: one of twenty (bedroom, majlis, office, classroom, toilet, kitchen, electrical room\u2026). It sets the load, people, fresh air and fixtures.",
                "People and W/m\u00B2: leave empty for the type's values, or type your own.",
                "Ceiling height, facing, external wall length, glass and roof: used by Calculations' detailed cooling load.",
                "Fixtures: + and \u2212 for each. Fixtures placed from MEP inside the room count by themselves.");
        tool(ToolButton.GROUPS, "Groups", "Rooms served together, set apart for AC, water supply and drainage. A toilet can be in WS-1, D-2 and AC-3 at once.");
        bullets("Group automatically: rooms near each other (5, 8, 12 m or the whole floor) join one group; for AC, each group also stays within one unit's size.",
                "By hand: pick a group and tap rooms to put them in or take them out. Rename any group.",
                "Each group shows its totals: kW, TR, units and outdoor HP for AC; WSFU, flow and riser size for water; DFU and stack size for drainage.");
        tool(ToolButton.ROUTE, "Routes", "Lays the pipes and ducts for you, sized from the loads they carry.");
        bullets("Route everything to the fixtures & units: cold water and drainage to every fixture, copper to every indoor unit, group by group, from the tank or meter, the manhole or gully and the VRF outdoor unit on the plan (or where you tap).",
                "One system at a time: VRF copper, condensate, cold water, drainage, or a supply air duct from a ducted unit to the rooms you select.",
                "Tees, elbows and reducers go in by themselves. Only pipes of the same system join.",
                "One Undo takes a whole route away. Drag any pipe to re-route it: the pipes joined to it follow.");
        tool(ToolButton.FIX, "Edit", "Every size in use, system by system: tap one to change all of them at once. Find & replace any writing: sizes, tags, notes, room names, labels.");
        tool(ToolButton.LOADS, "Loads", "Totals for this page or the whole building, by group and room by room. Save the schedule as PDF or Excel, or send it all to Calculations.");
        tip("The loads are a quick estimate: W/m\u00B2 for each room type in UAE summer plus people; fresh air from ASHRAE 62.1; water by Hunter's curve; drainage by IPC fixture units. Check them against a full load calculation before you rely on them.");

        chapter("Review \u2014 contractor against consultant", "Open the contractor's drawing in Review. Everything works on the device, with no internet.");
        tool(ToolButton.COMPARE, "Compare", "Pick the consultant's PDF once. The two are laid over each other: red is only on the contractor's drawing, blue only on the consultant's. The areas that differ are listed; tap one to go there.");
        bullets("If the two don't sit on each other, Line them up: tap a point on the contractor's drawing, then the same point on the blue one, twice (two grid crossings work well).",
                "Show: differences, the consultant's drawing in blue, or nothing.");
        tool(ToolButton.CHANGES, "Sizes", "Reads the writing on both drawings and lists every size, capacity and tag that changed, went or was added. Needs PDFs made from CAD, not scans.");
        tool(ToolButton.CHECK, "Check", "With rooms drawn (Design), compares the unit capacities written in each room with its load, and flags WC drains under \u00D8100.");
        tool(ToolButton.COMMENT, "Comments", "Every finding can become a comment with \u2601+: a numbered red cloud (RC-1, RC-2\u2026). Tap it to write the comment. Save the comment sheet as PDF (with a picture of each place) or Excel.");

        chapter("Calculations", "From the start screen: \u2211 Calculations. Pick a branch, fill in the tables, and get the report.");
        bullets("Branches: water supply, drainage, rainwater, fire fighting and HVAC (cooling load, fresh air & exhaust, duct sizing and ESP).",
                "Projects: each with its own name and details; old projects are kept and can be reopened.",
                "Reports: PDF and Excel, with the method and the figures.",
                "Backups: save a project as a backup file and open it on any device with MEP.");
        h2("From the drawing");
        steps("In Design: set the scale, make the rooms, set their types and fixtures (and draw or route the pipes and ducts).",
                "Open Loads and tap \u201c\u2192 Calculations\u201d (this page, or the whole building).",
                "Calculations opens with a new project: rooms in the cooling load and fresh air, wet rooms in water supply and drainage, runs in the sizing tables \u2014 with their lengths and the flows the routes carry.",
                "Fill in what a drawing can't hold (walls and glass where not given, airflow of hand-drawn ducts\u2026) and print the report.");

        chapter("Good to know", null);
        bullets("Undo and Redo work on everything; batch jobs (a route, every room found) undo in one step.",
                "Everything works offline. Heavy work (finding rooms, comparing drawings) uses every core of the device, and only while you wait for it.",
                "Scanned PDFs are pictures: they can be viewed, marked up and compared, but their writing can't be read (sizes, room names).",
                "DXF files open with their layers (Layers at the top). Compare and the plan's writing need PDFs.",
                "Every screen keeps its place: closing a panel or coming back never jumps to the top.");
    }

    // ---- writing it ----

    private static final int W = 595, H = 842, M = 48;
    private static final int ACCENT = 0xFF0277BD, INK = 0xFF202124, DIM = 0xFF5F6368, RULE = 0xFFDADCE0;

    private static TextPaint tp(float size, boolean bold, int color) {
        TextPaint t = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        t.setTextSize(size);
        t.setColor(color);
        t.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        return t;
    }

    private static StaticLayout lay(String s, TextPaint t, int w) {
        return StaticLayout.Builder.obtain(s, 0, s.length(), t, w).setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0, 1.18f).build();
    }

    /** Lays the pages out; with draw false, only counts where each chapter starts. */
    private static final class Writer {
        final PdfDocument doc;
        final boolean draw;
        final String version;
        PdfDocument.Page page;
        Canvas c;
        int pageNo;
        float y;
        final List<Integer> chapterPages = new ArrayList<>();

        Writer(PdfDocument doc, boolean draw, String version) {
            this.doc = doc;
            this.draw = draw;
            this.version = version;
        }

        void newPage() {
            finish();
            pageNo++;
            if (draw) {
                page = doc.startPage(new PdfDocument.PageInfo.Builder(W, H, pageNo).create());
                c = page.getCanvas();
                // footer
                Paint r = new Paint();
                r.setColor(RULE);
                c.drawLine(M, H - 34, W - M, H - 34, r);
                TextPaint f = tp(8, false, DIM);
                c.drawText("MEP \u2014 User manual \u00B7 " + version, M, H - 22, f);
                f.setTextAlign(Paint.Align.RIGHT);
                c.drawText(String.valueOf(pageNo), W - M, H - 22, f);
            }
            y = M;
        }

        void finish() {
            if (draw && page != null) doc.finishPage(page);
            page = null;
        }

        void need(float h) {
            if (y + h > H - 46) newPage();
        }

        void text(StaticLayout l, float x) {
            if (draw) {
                c.save();
                c.translate(x, y);
                l.draw(c);
                c.restore();
            }
            y += l.getHeight();
        }
    }

    static void icon(Canvas c, int kind, float x, float y, float size, int color) {
        Path p = new Path();
        ToolButton.buildPath(kind, p);
        Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        line.setColor(color);
        float k = size / 24f;
        line.setStrokeWidth(1.7f);
        c.save();
        c.translate(x, y);
        c.scale(k, k);
        c.drawPath(p, line);
        c.restore();
    }

    private static void body(Writer w) {
        int chapterNo = 0;
        int textW = W - 2 * M;
        for (Block b : B) {
            switch (b.kind) {
                case CHAPTER: {
                    chapterNo++;
                    w.newPage();
                    w.chapterPages.add(w.pageNo);
                    if (w.draw) {
                        Paint band = new Paint();
                        band.setColor(ACCENT);
                        w.c.drawRect(0, 0, W, 96, band);
                        TextPaint n = tp(11, true, 0xCCFFFFFF);
                        w.c.drawText("CHAPTER " + chapterNo, M, 40, n);
                        TextPaint t = tp(22, true, 0xFFFFFFFF);
                        w.c.drawText(b.title, M, 72, t);
                    }
                    w.y = 120;
                    if (b.text != null) {
                        w.text(lay(b.text, tp(11.5f, false, INK), textW), M);
                        w.y += 10;
                    }
                    break;
                }
                case H2: {
                    StaticLayout l = lay(b.title, tp(13.5f, true, ACCENT), textW);
                    w.need(l.getHeight() + 40);
                    w.y += 10;
                    w.text(l, M);
                    w.y += 4;
                    break;
                }
                case P: {
                    StaticLayout l = lay(b.text, tp(10.5f, false, INK), textW);
                    w.need(l.getHeight() + 6);
                    w.text(l, M);
                    w.y += 6;
                    break;
                }
                case BULLETS:
                case STEPS: {
                    int i = 0;
                    for (String it : b.items) {
                        i++;
                        StaticLayout l = lay(it, tp(10.5f, false, INK), textW - 18);
                        w.need(l.getHeight() + 4);
                        if (w.draw) {
                            if (b.kind == BULLETS) {
                                Paint d = new Paint(Paint.ANTI_ALIAS_FLAG);
                                d.setColor(ACCENT);
                                w.c.drawCircle(M + 4, w.y + 7, 2.2f, d);
                            } else {
                                TextPaint n = tp(10.5f, true, ACCENT);
                                w.c.drawText(i + ".", M, w.y + 10.5f, n);
                            }
                        }
                        w.text(l, M + 18);
                        w.y += 4;
                    }
                    w.y += 4;
                    break;
                }
                case TOOL: {
                    StaticLayout name = lay(b.title, tp(11.5f, true, INK), textW - 48);
                    StaticLayout l = lay(b.text, tp(10.5f, false, INK), textW - 48);
                    float h = Math.max(36, name.getHeight() + l.getHeight() + 2);
                    w.need(h + 10);
                    if (w.draw) {
                        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
                        bg.setColor(0xFFE1F5FE);
                        w.c.drawRoundRect(new RectF(M, w.y, M + 34, w.y + 34), 8, 8, bg);
                        icon(w.c, b.icon, M + 5, w.y + 5, 24, ACCENT);
                    }
                    float y0 = w.y;
                    w.text(name, M + 48);
                    w.y += 1;
                    w.text(l, M + 48);
                    w.y = Math.max(w.y, y0 + 36) + 10;
                    break;
                }
                case TIP: {
                    StaticLayout l = lay(b.text, tp(10, false, 0xFF5D4037), textW - 24);
                    w.need(l.getHeight() + 24);
                    if (w.draw) {
                        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
                        bg.setColor(0xFFFFF8E1);
                        w.c.drawRoundRect(new RectF(M, w.y, W - M, w.y + l.getHeight() + 16), 8, 8, bg);
                        Paint bar = new Paint();
                        bar.setColor(0xFFFFB020);
                        w.c.drawRect(M, w.y, M + 4, w.y + l.getHeight() + 16, bar);
                    }
                    w.y += 8;
                    w.text(l, M + 14);
                    w.y += 18;
                    break;
                }
                default:
                    break;
            }
        }
        w.finish();
    }

    private static final String[] CHAPTERS;

    static {
        ArrayList<String> t = new ArrayList<>();
        for (Block b : B) if (b.kind == CHAPTER) t.add(b.title);
        CHAPTERS = t.toArray(new String[0]);
    }

    static void write(Context ctx, OutputStream os) throws Exception {
        String version = "";
        try {
            version = "version " + ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        // first a dry run, to know on which page each chapter starts
        Writer dry = new Writer(null, false, version);
        dry.pageNo = 2; // cover and contents come first
        body(dry);

        PdfDocument doc = new PdfDocument();
        Writer w = new Writer(doc, true, version);
        // cover
        w.pageNo = 1;
        PdfDocument.Page cover = doc.startPage(new PdfDocument.PageInfo.Builder(W, H, 1).create());
        Canvas c = cover.getCanvas();
        Paint band = new Paint();
        band.setColor(0xFF0277BD);
        c.drawRect(0, 0, W, H * 0.58f, band);
        Paint band2 = new Paint();
        band2.setColor(0xFF4FC3F7);
        c.drawRect(0, H * 0.58f - 10, W, H * 0.58f, band2);
        try {
            Bitmap bg = BitmapFactory.decodeResource(ctx.getResources(), R.drawable.ic_launcher_bg);
            Bitmap fg = BitmapFactory.decodeResource(ctx.getResources(), R.drawable.ic_launcher_fgpng);
            RectF ir = new RectF(W / 2f - 90, 120, W / 2f + 90, 300);
            android.graphics.Path clip = new android.graphics.Path();
            clip.addRoundRect(ir, 40, 40, android.graphics.Path.Direction.CW);
            c.save();
            c.clipPath(clip);
            c.drawBitmap(bg, null, ir, new Paint(Paint.FILTER_BITMAP_FLAG));
            c.drawBitmap(fg, null, ir, new Paint(Paint.FILTER_BITMAP_FLAG));
            c.restore();
        } catch (Throwable ignored) {
        }
        TextPaint big = tp(44, true, 0xFFFFFFFF);
        big.setTextAlign(Paint.Align.CENTER);
        c.drawText("MEP", W / 2f, 370, big);
        TextPaint sub = tp(16, false, 0xE6FFFFFF);
        sub.setTextAlign(Paint.Align.CENTER);
        c.drawText("Drawings, site markup, design, review and calculations", W / 2f, 400, sub);
        TextPaint man = tp(26, true, INK);
        c.drawText("User manual", M, H * 0.58f + 70, man);
        TextPaint v = tp(12, false, DIM);
        String date = new java.text.SimpleDateFormat("d MMMM yyyy", Locale.ENGLISH).format(new java.util.Date());
        c.drawText(version + "  \u00B7  " + date, M, H * 0.58f + 96, v);
        TextPaint what = tp(11.5f, false, INK);
        StaticLayout wl = lay("How to use every part of the app: marking up drawings on site, designing rooms with their loads and routes, "
                + "reviewing the contractor's drawings against the consultant's, and the calculations with their reports.", what, W - 2 * M);
        c.save();
        c.translate(M, H * 0.58f + 120);
        wl.draw(c);
        c.restore();
        doc.finishPage(cover);
        // contents
        PdfDocument.Page cp = doc.startPage(new PdfDocument.PageInfo.Builder(W, H, 2).create());
        c = cp.getCanvas();
        c.drawText("Contents", M, M + 24, tp(24, true, INK));
        float y = M + 70;
        TextPaint ct = tp(13, false, INK), cn = tp(13, true, ACCENT);
        cn.setTextAlign(Paint.Align.RIGHT);
        Paint dots = new Paint();
        dots.setColor(RULE);
        for (int i = 0; i < CHAPTERS.length; i++) {
            c.drawText((i + 1) + "   " + CHAPTERS[i], M, y, ct);
            c.drawLine(M + ct.measureText((i + 1) + "   " + CHAPTERS[i]) + 8, y - 4, W - M - 30, y - 4, dots);
            c.drawText(String.valueOf(dry.chapterPages.get(i)), W - M, y, cn);
            y += 30;
        }
        y += 20;
        StaticLayout hint = lay("The icons in this manual are the ones on the app's bar, and button names are written as they appear in the app (Walls, Rooms, Routes\u2026).",
                tp(10.5f, false, DIM), W - 2 * M);
        c.save();
        c.translate(M, y);
        hint.draw(c);
        c.restore();
        doc.finishPage(cp);
        w.pageNo = 2;
        body(w);
        doc.writeTo(os);
        doc.close();
    }
}
