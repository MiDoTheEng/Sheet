package com.sheet.viewer;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import java.util.ArrayList;

/**
 * Site markup for MEP work: pipe and duct systems, fixture and equipment symbols, and how they
 * are drawn on the page, in saved PDFs and in the "Site notes" schedule.
 */
final class Mep {
    private Mep() {}

    // ---- pipes ----
    // New systems are only ever added at the end, so drawings saved earlier keep their meaning.
    static final String[] PIPE_NAMES = {"Cold water", "Hot water", "Drainage", "Vent",
            "Chilled water supply", "Chilled water return", "Condensate drain (AC)", "Fire fighting",
            "Gas", "Rain water", "Copper refrigerant \u2013 Split AC", "Copper refrigerant \u2013 VRF"};
    static final String[] PIPE_ABBR = {"CW", "HW", "D", "V", "CHWS", "CHWR", "CDP", "FF", "G", "RW",
            "CU-SPLIT", "CU-VRF"};
    static final int[] PIPE_COLOR = {0xFF1E88E5, 0xFFE53935, 0xFF6D4C41, 0xFF43A047, 0xFF00897B,
            0xFF00897B, 0xFF8E24AA, 0xFFC62828, 0xFFF9A825, 0xFF3949AB, 0xFFC0702A, 0xFF9C4A16};
    static final boolean[] PIPE_DASH = {false, false, false, true, false, true, false, false, false,
            false, false, false};
    /** Pipes offered in the MEP panel, in this order (chilled water is not offered). */
    static final int[] PANEL_PIPES = {0, 1, 2, 3, 10, 11, 6, 7, 8, 9};
    static final String[] COPPER_SIZES = {"1/4\"", "3/8\"", "1/2\"", "5/8\"", "3/4\"", "7/8\"",
            "1-1/8\"", "1-3/8\"", "1/4\"+3/8\"", "1/4\"+1/2\"", "3/8\"+5/8\"", "3/8\"+3/4\"",
            "1/2\"+7/8\""};
    static final String[] CDP_SIZES = {"\u00D820", "\u00D825", "\u00D832", "\u00D840",
            "\u00D850", "3/4\"", "1\""};

    static boolean isCopper(int sys) {
        return sys == 10 || sys == 11;
    }

    /** Quick size buttons that suit a pipe or duct system. */
    static String[] sizesFor(int kind, int sys) {
        if (kind == Marks.Run.DUCT) return DUCT_SIZES;
        if (isCopper(sys)) return COPPER_SIZES;
        if (sys == 6) return CDP_SIZES;
        return PIPE_SIZES;
    }
    static final String[] PIPE_SIZES = {"Ø15", "Ø20", "Ø25", "Ø32", "Ø40",
            "Ø50", "Ø65", "Ø80", "Ø100", "Ø150", "Ø200"};

    // ---- ducts ----
    static final String[] DUCT_NAMES = {"Supply air", "Return air", "Fresh air", "Exhaust air"};
    static final String[] DUCT_ABBR = {"SA", "RA", "FA", "EA"};
    static final int[] DUCT_COLOR = {0xFF1E88E5, 0xFFFB8C00, 0xFF43A047, 0xFF8E24AA};
    /** The original system colours, for "reset". */
    static final int[] PIPE_COLOR_DEF = PIPE_COLOR.clone(), DUCT_COLOR_DEF = DUCT_COLOR.clone();

    /** Puts the user's saved system colours in place (0 = default). */
    static void loadColors(android.content.Context c) {
        for (int i = 0; i < PIPE_COLOR.length; i++) {
            int v = Store.sysColor(c, 0, i);
            PIPE_COLOR[i] = v != 0 ? v : PIPE_COLOR_DEF[i];
        }
        for (int i = 0; i < DUCT_COLOR.length; i++) {
            int v = Store.sysColor(c, 1, i);
            DUCT_COLOR[i] = v != 0 ? v : DUCT_COLOR_DEF[i];
        }
    }
    static final String[] DUCT_SIZES = {"300x200", "400x250", "500x300", "600x400", "800x400",
            "1000x500", "Ø200", "Ø250"};

    // ---- fixtures and equipment ----
    static final int WC = 0, BASIN = 1, SINK = 2, SHOWER = 3, FD = 4, WH = 5, AC = 6, FCU = 7,
            DIFF = 8, GRILLE = 9, EXFAN = 10, THERMO = 11, VALVE = 12, PUMP = 13, PANEL = 14,
            LIGHT = 15;
    static final String[] SYM_NAMES = {"WC", "Wash basin", "Kitchen sink", "Shower",
            "Floor drain", "Water heater", "Split AC unit", "FCU / AHU", "Supply diffuser",
            "Return grille", "Exhaust fan", "Thermostat", "Valve", "Pump", "Electrical panel (DB)",
            "Light", "Floor trap", "Urinal", "Bathtub", "Bidet", "Hose tap", "Clean out", "Manhole", "Gully trap", "Water meter", "Water tank", "Cassette unit (4-way)", "Ducted unit", "Wall-mounted unit", "Floor-standing unit", "VRF outdoor unit", "Refrigerant branch joint", "Linear slot diffuser", "Round diffuser", "Exhaust grille", "Fresh air louver", "Volume damper", "Fire damper", "Pendent sprinkler", "Upright sprinkler", "Sidewall sprinkler", "Fire hose reel", "Fire extinguisher", "Smoke detector", "Heat detector", "Manual call point", "Fire alarm bell / sounder", "Alarm check valve", "Fire department connection", "Socket outlet", "Light switch", "Emergency light", "Exit sign", "Isolator", "Data outlet", "CCTV camera", "Check valve", "Pressure gauge", "Fresh air outlet (cone)", "Gate valve", "Globe valve", "Ball valve", "Butterfly valve", "Balancing valve (DRV)", "Pressure reducing valve (PRV)", "Y-strainer", "Motorized 2-way valve", "Motorized 3-way valve", "Solenoid valve", "Float valve", "Automatic air vent", "Safety / relief valve", "Angle valve", "Needle valve", "Plug valve", "Diaphragm valve", "PICV (pressure independent control valve)", "Thermostatic mixing valve", "Double check valve", "Backflow preventer (RPZ)", "Foot valve", "T&P relief valve", "Gas valve", "Inline circulator pump", "End-suction pump", "Booster pump set", "Submersible / sump pump", "Condensate pump", "OS&Y gate valve", "Butterfly valve with tamper switch", "Zone control valve (with flow switch)", "Flow switch", "Tamper / supervisory switch", "Landing valve", "Deluge valve", "Pre-action valve", "Fire hydrant", "Test & drain valve", "Electric fire pump", "Diesel fire pump", "Jockey pump"};
    /** Short names: shown in the MEP bar and under each placed item. */
    static final String[] SYM_SHORT = {"WC", "Wash basin", "Kitchen sink", "Shower", "Floor drain",
            "Water heater", "Split AC", "FCU / AHU", "Diffuser", "Return grille", "Exhaust fan",
            "Thermostat", "Valve", "Pump", "Panel (DB)", "Light", "Floor trap", "Urinal", "Bathtub", "Bidet", "Hose tap", "Clean out", "Manhole", "Gully trap", "Water meter", "Water tank", "Cassette", "Ducted unit", "Wall unit", "Floor unit", "VRF outdoor", "Branch joint", "Slot diffuser", "Round diffuser", "Exhaust grille", "Fresh air", "Vol. damper", "Fire damper", "Pendent spr.", "Upright spr.", "Sidewall spr.", "Hose reel", "Extinguisher", "Smoke det.", "Heat det.", "Call point", "Alarm bell", "Alarm valve", "FDC", "Socket", "Switch", "Emergency light", "Exit sign", "Isolator", "Data outlet", "CCTV", "Check valve", "Gauge", "FA outlet", "Gate valve", "Globe valve", "Ball valve", "Butterfly", "DRV", "PRV", "Strainer", "2-way MV", "3-way MV", "Solenoid", "Float valve", "Air vent", "Relief valve", "Angle valve", "Needle valve", "Plug valve", "Diaphragm", "PICV", "Mixing valve", "Double check", "RPZ", "Foot valve", "T&P valve", "Gas valve", "Circulator", "End-suction", "Booster set", "Sump pump", "Cond. pump", "OS&Y valve", "BFV + tamper", "Zone valve", "Flow switch", "Tamper switch", "Landing valve", "Deluge valve", "Pre-action", "Hydrant", "Test & drain", "Fire pump (E)", "Fire pump (D)", "Jockey pump"};
    /** Pipe names short enough for the MEP panel. */
    static final String[] PIPE_SHORT = {"Cold water", "Hot water", "Drainage", "Vent",
            "CHW supply", "CHW return", "CDP (AC drain)", "Fire fighting", "Gas", "Rain water",
            "Copper Split AC", "Copper VRF"};
    /** 0 plumbing, 1 HVAC, 2 general, 3 electrical / low current, 4 fire fighting. */
    static final int[] SYM_GROUP = {0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 1, 1, 2, 2, 3, 3, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 3, 3, 3, 3, 3, 3, 3, 2, 2, 1, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 6, 6, 6, 6, 6, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4};
    static final int[] GROUP_COLOR = {0xFF1565C0, 0xFF00897B, 0xFF6D4C41, 0xFFEF6C00, 0xFFC62828, 0xFF3949AB, 0xFF00838F};
    static final String[] GROUP_NAMES = {"Plumbing", "HVAC", "General", "Electrical & low current",
            "Fire fighting", "Valves", "Pumps"};
    /** The order the sectors appear in the MEP panel. */
    static final int[] PANEL_GROUPS = {0, 5, 6, 1, 4, 3, 2};
    /** Width / height of each symbol. */
    static final float[] SYM_ASPECT = {0.7f, 1.3f, 1.8f, 1f, 1f, 1f, 2.8f, 1.8f, 1f, 1.6f, 1f, 1f, 1.6f, 1f, 2f, 1f, 1.0f, 1.0f, 2.1f, 0.75f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.6f, 1.0f, 2.2f, 4.0f, 2.0f, 1.9f, 1.6f, 4.0f, 1.0f, 1.0f, 1.6f, 0.42f, 1.6f, 1.0f, 1.0f, 1.6f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.6f, 1.6f, 1.5f, 1.0f, 1.0f, 2.4f, 1.4f, 1.15f, 1.6f, 1.6f, 1.0f, 0.95f, 1.6f, 1.6f, 1.6f, 1.6f, 1.6f, 1.6f, 1.5f, 1.3f, 1.2f, 1.3f, 1.6f, 0.8f, 1.2f, 1.0f, 1.6f, 1.6f, 1.6f, 1.3f, 1.2f, 2.0f, 2.2f, 1.0f, 1.2f, 1.6f, 1.3f, 1.3f, 2.0f, 0.9f, 1.3f, 1.6f, 1.6f, 2.2f, 1.4f, 1.4f, 1.0f, 1.4f, 1.4f, 1.0f, 1.4f, 1.4f, 1.4f, 1.3f};

    /**
     * What the "+" on a fixture/equipment draws: a pipe system (0..99), a duct system (100 + n),
     * or -1 for items that take no pipe (detectors, sockets...).
     */
    private static final int[] CONNECT = {
            2, 0, 0, 0, 2, 1,                 // WC, basin, sink, shower, floor drain, water heater
            10, 11, 100, 101, 103, -1,        // split AC, FCU/AHU, diffuser, return grille, exhaust fan, thermostat
            0, 0, -1, -1,                     // valve, pump, panel, light
            2, 2, 2, 0, 0, 2, 2, 2, 0, 0,     // floor trap, urinal, bathtub, bidet, hose tap, clean out, manhole, gully, meter, tank
            11, 100, 10, 10, 11, 11,          // cassette, ducted, wall, floor-standing, VRF outdoor, branch joint
            100, 100, 103, 102, 100, 100,     // slot diff, round diff, exhaust grille, fresh air, vol damper, fire damper
            7, 7, 7, 7, -1, -1, -1, -1, -1, 7, 7, // sprinklers x3, hose reel, extinguisher, smoke, heat, call point, bell, ACV, FDC
            -1, -1, -1, -1, -1, -1, -1,       // socket, switch, emergency light, exit, isolator, data, CCTV
            0, 0,                             // check valve, gauge
            102,                              // fresh air outlet (on a fresh air duct)
            0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, // valves: on any pipe
            0, 0, 0, 0, 0, 1, 0, 0, 0, 1, 8, 1, 0, 0, 2, 6, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7 // more valves, pumps, fire fighting
    };

    // ---- what each item can be connected to (its "+"): pipe system i, 100 + duct system, 200 + flexible ----
    private static final int[] SANITARY = {0, 1, 2}, PUMP_PIPES = {0, 1, 4, 5, 7, 2, 9}, ANY_PIPE = {0, 1, 4, 5, 7, 2, 9, 8};

    static int[] connectionsOf(int sym) {
        switch (sym) {
            case 0: return new int[]{2, 0, 3};                       // WC: drain, cold water, vent
            case 1: case 2: case 3: case 18: case 19: return SANITARY;
            case 5: return new int[]{0, 1};                          // water heater
            case 6: return new int[]{10, 6};                         // split AC: copper + CDP
            case 7: return new int[]{100, 101, 102, 4, 5, 6, 11};    // FCU / AHU
            case 8: case 32: case 33: return new int[]{200, 100};    // supply terminals
            case 9: return new int[]{201, 101};
            case 10: return new int[]{103, 203};
            case 12: case 56: case 57: return ANY_PIPE;
            case 13: case 83: case 84: case 85: return PUMP_PIPES;
            case 17: return new int[]{2, 0};
            case 23: return new int[]{2, 9};
            case 25: return new int[]{0, 2};
            case 26: return new int[]{11, 10, 6};                    // cassette
            case 27: return new int[]{100, 101, 102, 11, 10, 6};     // ducted unit
            case 28: case 29: return new int[]{10, 11, 6};           // wall / floor-standing
            case 34: return new int[]{203, 103};
            case 35: case 58: return new int[]{102, 202};
            case 36: case 37: return new int[]{100, 101, 102, 103};
            case 77: case 81: return new int[]{1, 0};
            case 86: return new int[]{2, 9};
            default:
                if (sym >= 59 && sym <= 82) return ANY_PIPE;         // valves
                int c = connectOf(sym);
                return c < 0 ? new int[0] : new int[]{c};
        }
    }

    static String connectionName(int code) {
        if (code >= 200) return DUCT_NAMES[Math.min(DUCT_NAMES.length - 1, code - 200)] + " flexible";
        if (code >= 100) return DUCT_NAMES[Math.min(DUCT_NAMES.length - 1, code - 100)] + " duct";
        return PIPE_NAMES[Math.min(PIPE_NAMES.length - 1, code)];
    }

    static int connectOf(int sym) {
        return sym >= 0 && sym < CONNECT.length ? CONNECT[sym] : -1;
    }

    // ---- dimensions ----

    /** Where a dimension's text goes: {centre x, centre y, angle, width, height}. */
    /** A width dimension's line carried out of the pipe: {from, to} or null. */
    static float[] leadLine(Marks.Dim d) {
        if (d.lead == 0) return null;
        float[] L = d.line();
        float len = (float) Math.hypot(L[2] - L[0], L[3] - L[1]);
        if (len == 0) return null;
        float ux = (L[2] - L[0]) / len, uy = (L[3] - L[1]) / len;
        if (d.lead > 0) return new float[]{L[2], L[3], L[2] + ux * d.lead, L[3] + uy * d.lead};
        return new float[]{L[0], L[1], L[0] + ux * d.lead, L[1] + uy * d.lead};
    }

    static float[] dimLabelPos(Marks.Dim d, String text) {
        float[] L = d.line();
        float ang = (float) Math.atan2(L[3] - L[1], L[2] - L[0]);
        if (ang > Math.PI / 2 + 0.01) ang -= (float) Math.PI;
        else if (ang < -Math.PI / 2 - 0.01) ang += (float) Math.PI;
        float[] sz = labelSize(text, d.th, 0);
        float[] ld = leadLine(d);
        if (ld != null) {
            // out of the pipe: the text just beyond the end of the line carried out
            float lx = ld[2] - ld[0], ly = ld[3] - ld[1], ll = (float) Math.hypot(lx, ly);
            float k = (sz[0] / 2 + d.th * 0.3f) / Math.max(1e-4f, ll);
            return new float[]{ld[2] + lx * k, ld[3] + ly * k, ang, sz[0], sz[1]};
        }
        float gap = sz[1] / 2 + d.th * 0.25f;
        float nx, ny;
        if (d.off != 0) {
            // On the outer side, away from what is measured.
            float[] n = d.normal();
            float s = Math.signum(d.off);
            nx = n[0] * s;
            ny = n[1] * s;
        } else {
            nx = (float) Math.sin(ang);
            ny = (float) -Math.cos(ang);
        }
        return new float[]{(L[0] + L[2]) / 2 + nx * gap, (L[1] + L[3]) / 2 + ny * gap, ang, sz[0], sz[1]};
    }

    /** Extension lines from the measured points out past the shifted dimension line (or null). */
    static float[] extLines(Marks.Dim d) {
        if (d.off == 0) return null;
        float[] n = d.normal();
        float s = Math.signum(d.off), gap = d.th * 0.3f, over = d.th * 0.55f;
        float a = s * gap, b = d.off + s * over;
        return new float[]{
                d.x1 + n[0] * a, d.y1 + n[1] * a, d.x1 + n[0] * b, d.y1 + n[1] * b,
                d.x2 + n[0] * a, d.y2 + n[1] * a, d.x2 + n[0] * b, d.y2 + n[1] * b};
    }

    /** A filled arrow head with its tip at (x, y), pointing against (ux, uy): {tip, base1, base2}. */
    static float[] arrowHead(float x, float y, float ux, float uy, float th) {
        float L = th * 0.95f, hw = th * 0.3f, bx = x + ux * L, by = y + uy * L;
        return new float[]{x, y, bx - uy * hw, by + ux * hw, bx + uy * hw, by - ux * hw};
    }

    /** The line with its end marks (ticks, arrows or dots) and short end bars, plus its text. */
    static void drawDim(Canvas c, Marks.Dim d, String text, boolean withText) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(d.color);
        p.setStrokeWidth(d.th * 0.09f);
        float[] DL = d.line();
        float X1 = DL[0], Y1 = DL[1], X2 = DL[2], Y2 = DL[3];
        c.drawLine(X1, Y1, X2, Y2, p);
        float[] ld = leadLine(d);
        if (ld != null) c.drawLine(ld[0], ld[1], ld[2], ld[3], p);
        float[] ext = extLines(d);
        if (ext != null) c.drawLines(ext, p);
        float len = d.lengthPage();
        if (len > 0) {
            float ux = (X2 - X1) / len, uy = (Y2 - Y1) / len, nx = -uy, ny = ux;
            float t = d.th * 0.45f, e = d.th * 0.6f;
            Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
            f.setColor(d.color);
            for (int i = 0; i < 2; i++) {
                float x = i == 0 ? X1 : X2, y = i == 0 ? Y1 : Y2;
                float dir = i == 0 ? 1 : -1; // pointing back along the line, inwards
                p.setStrokeWidth(d.th * 0.09f);
                if (d.off == 0) c.drawLine(x - nx * e, y - ny * e, x + nx * e, y + ny * e, p);
                if (d.head == 1) {
                    float[] ar = arrowHead(x, y, ux * dir, uy * dir, d.th);
                    Path a = new Path();
                    a.moveTo(ar[0], ar[1]);
                    a.lineTo(ar[2], ar[3]);
                    a.lineTo(ar[4], ar[5]);
                    a.close();
                    c.drawPath(a, f);
                } else if (d.head == 2) {
                    c.drawCircle(x, y, d.th * 0.22f, f);
                } else {
                    p.setStrokeWidth(d.th * 0.14f);
                    c.drawLine(x - (ux + nx) * t, y - (uy + ny) * t, x + (ux + nx) * t, y + (uy + ny) * t, p);
                }
            }
        }
        if (withText && !text.isEmpty()) {
            float[] lp = dimLabelPos(d, text);
            c.save();
            c.translate(lp[0], lp[1]);
            c.rotate((float) Math.toDegrees(lp[2]));
            drawLabel(c, text, d.color, d.th, 0);
            c.restore();
        }
    }

    static int symColor(int sym) {
        return GROUP_COLOR[SYM_GROUP[Math.max(0, Math.min(SYM_GROUP.length - 1, sym))]];
    }

    // =====================================================================================
    // Symbols
    // =====================================================================================

    /** Draws a fixture or equipment symbol filling r. */
    static void drawSymbol(Canvas c, int sym, RectF r, int color) {
        drawSymbol(c, sym, r, color, false);
    }

    /** Which way air goes at an air terminal: 1 out of the duct, -1 into it, 0 not a terminal. */
    static int flowOf(int sym) {
        switch (sym) {
            case 8: case 32: case 33: case 58: // supply / slot / round diffusers, fresh air outlet
                return 1;
            case 9: case 34: case 35: // return grille, exhaust grille, fresh air louver
                return -1;
            default:
                return 0;
        }
    }

    /** Small arrowheads on each side of an air terminal: pointing out (supply) or in (return). */
    private static void flowArrows(Canvas c, RectF box, boolean out, int color) {
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        f.setColor(color);
        Paint e = new Paint(Paint.ANTI_ALIAS_FLAG);
        e.setColor(0xFFFFFFFF);
        e.setStyle(Paint.Style.STROKE);
        float w = box.width(), h = box.height();
        boolean longX = w > h * 2f, longY = h > w * 2f;
        float s = Math.min(w, h) * (longX || longY ? 0.32f : 0.17f);
        float cx = box.centerX(), cy = box.centerY();
        // {x, y, dx, dy}: a side's middle and its outward direction
        java.util.ArrayList<float[]> sides = new java.util.ArrayList<>();
        if (!longY) {
            sides.add(new float[]{cx, box.top, 0, -1});
            sides.add(new float[]{cx, box.bottom, 0, 1});
        }
        if (!longX) {
            sides.add(new float[]{box.left, cy, -1, 0});
            sides.add(new float[]{box.right, cy, 1, 0});
        }
        e.setStrokeWidth(s * 0.18f);
        for (float[] d : sides) {
            // the head sits just inside the edge, pointing out of (or into) the terminal
            float bx = d[0] - d[2] * s * 1.25f, by = d[1] - d[3] * s * 1.25f; // base centre
            float tipX = out ? d[0] - d[2] * s * 0.2f : bx - d[2] * s * 0.95f;
            float tipY = out ? d[1] - d[3] * s * 0.2f : by - d[3] * s * 0.95f;
            float baseX = out ? bx : d[0] - d[2] * s * 0.2f, baseY = out ? by : d[1] - d[3] * s * 0.2f;
            float nx = -d[3], ny = d[2];
            Path t = new Path();
            t.moveTo(tipX, tipY);
            t.lineTo(baseX + nx * s * 0.55f, baseY + ny * s * 0.55f);
            t.lineTo(baseX - nx * s * 0.55f, baseY - ny * s * 0.55f);
            t.close();
            c.drawPath(t, e);
            c.drawPath(t, f);
        }
    }

    /** A hollow arrow along x through (cx..), pointing right if right, filling x0..x1. */
    private static void hollowArrow(Canvas c, float x0, float x1, float cy, float hh, boolean right, Paint p, Paint bg) {
        float len = x1 - x0, head = Math.min(len * 0.5f, hh * 2.2f), shaft = hh * 0.42f;
        Path a = new Path();
        if (right) {
            a.moveTo(x0, cy - shaft);
            a.lineTo(x1 - head, cy - shaft);
            a.lineTo(x1 - head, cy - hh);
            a.lineTo(x1, cy);
            a.lineTo(x1 - head, cy + hh);
            a.lineTo(x1 - head, cy + shaft);
            a.lineTo(x0, cy + shaft);
        } else {
            a.moveTo(x1, cy - shaft);
            a.lineTo(x0 + head, cy - shaft);
            a.lineTo(x0 + head, cy - hh);
            a.lineTo(x0, cy);
            a.lineTo(x0 + head, cy + hh);
            a.lineTo(x0 + head, cy + shaft);
            a.lineTo(x1, cy + shaft);
        }
        a.close();
        c.drawPath(a, bg);
        c.drawPath(a, p);
    }

    /** rev: an air terminal whose air goes the other way (see Marks.Stamp.flow). */
    // ---- valves seen from above (plan), drawn to the pipe's size ----

    static final int V_WHEEL = 0, V_LEVER = 1, V_GEAR = 2, V_CHECK = 3, V_DCHECK = 4, V_RPZ = 5, V_ACT = 6,
            V_THREE = 7, V_SOL = 8, V_BONNET = 9, V_STRAINER = 10, V_CAP = 11, V_SWITCH = 12, V_GLOBE = 13;

    /** How a valve looks from above (-1: not a valve drawn this way). */
    static int valveStyle(int sym) {
        switch (sym) {
            case 12: case 59: case 72: case 73: case 75: case 88: return V_WHEEL;
            case 60: return V_GLOBE;
            case 61: case 74: case 82: case 97: return V_LEVER;
            case 62: case 89: return V_GEAR;
            case 47: case 56: return V_CHECK;
            case 78: return V_DCHECK;
            case 79: return V_RPZ;
            case 66: case 76: case 90: case 94: case 95: return V_ACT;
            case 67: return V_THREE;
            case 68: return V_SOL;
            case 63: case 64: case 71: case 77: case 81: return V_BONNET;
            case 65: return V_STRAINER;
            case 69: case 70: return V_CAP;
            case 91: case 92: return V_SWITCH;
            default: return -1;
        }
    }

    /** Size of a valve on a pipe of diameter d (page units): {along, across}. */
    static float[] valveSize(int sym, float d) {
        int st = valveStyle(sym);
        float along = d * 3.4f, across = d * 2.6f;
        if (st == V_LEVER) across = d * 2.0f;
        if (st == V_THREE || st == V_STRAINER) across = d * 3.0f;
        return new float[]{along, across};
    }

    /**
     * A valve from above, along x: the pipe ends and their flanges, the body, and what sits on top
     * (handwheel, lever, gearbox, actuator, bonnet\u2026) as it looks from above.
     */
    private static void drawValveTop(Canvas c, int style, RectF r, int color) {
        float w = r.width(), h = r.height(), cx = r.centerX(), cy = r.centerY();
        float d = Math.min(h / 2.6f, w / 3.4f); // the pipe's diameter
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(color);
        float sw = Math.max(d * 0.12f, 0.15f);
        p.setStrokeWidth(sw);
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(0xF2FFFFFF);
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        f.setColor(color);
        // pipe ends (double line) and flanges
        float fl = r.left + w * 0.1f, fr = r.right - w * 0.1f;
        c.drawRect(r.left, cy - d / 2, r.right, cy + d / 2, bg);
        c.drawLine(r.left, cy - d / 2, fl, cy - d / 2, p);
        c.drawLine(r.left, cy + d / 2, fl, cy + d / 2, p);
        c.drawLine(fr, cy - d / 2, r.right, cy - d / 2, p);
        c.drawLine(fr, cy + d / 2, r.right, cy + d / 2, p);
        float fh = d * 0.85f, fw = Math.max(d * 0.22f, sw * 2);
        for (float x : new float[]{fl, fr - fw}) {
            RectF fx = new RectF(x, cy - fh, x + fw, cy + fh);
            c.drawRect(fx, bg);
            c.drawRect(fx, p);
        }
        // body
        float bl = fl + fw, br = fr - fw, bh = d * 0.75f;
        RectF body = new RectF(bl, cy - bh, br, cy + bh);
        if (style == V_GLOBE) {
            c.drawOval(body, bg);
            c.drawOval(body, p);
        } else {
            c.drawRoundRect(body, bh * 0.5f, bh * 0.5f, bg);
            c.drawRoundRect(body, bh * 0.5f, bh * 0.5f, p);
        }
        float bw = br - bl;
        switch (style) {
            case V_WHEEL:
            case V_GLOBE: {
                float rr = Math.min(h / 2 - sw, bw * 0.62f);
                c.drawCircle(cx, cy, rr, bg);
                c.drawCircle(cx, cy, rr, p);
                c.drawLine(cx - rr * 0.8f, cy, cx + rr * 0.8f, cy, p);
                c.drawLine(cx, cy - rr * 0.8f, cx, cy + rr * 0.8f, p);
                c.drawCircle(cx, cy, rr * 0.22f, f);
                break;
            }
            case V_LEVER: {
                float lt = d * 0.32f, ll = w * 0.46f;
                RectF lever = new RectF(cx - lt * 0.6f, cy - lt / 2, cx + ll, cy + lt / 2);
                c.drawRoundRect(lever, lt / 2, lt / 2, f);
                c.drawCircle(cx, cy, d * 0.36f, f);
                break;
            }
            case V_GEAR: {
                // the gearbox on top, its small handwheel to one side (all inside the item)
                float g = Math.min(bw * 0.42f, h * 0.2f);
                RectF box = new RectF(cx - g, cy - g, cx + g, cy + g);
                c.drawRect(box, bg);
                c.drawRect(box, p);
                float wr = Math.max(sw, Math.min(g * 0.7f, (h / 2 - sw - g) / 1.7f));
                c.drawCircle(cx, cy + g + wr * 0.7f, wr, bg);
                c.drawCircle(cx, cy + g + wr * 0.7f, wr, p);
                c.drawLine(cx, cy + g, cx, cy + g + wr * 0.7f - wr, p);
                break;
            }
            case V_CHECK:
            case V_DCHECK:
            case V_RPZ: {
                int n = style == V_CHECK ? 1 : 2;
                for (int i = 0; i < n; i++) {
                    float x0 = bl + bw * (i + 0.18f) / n, x1 = bl + bw * (i + 0.82f) / n, ah = bh * 0.55f;
                    Path a = new Path();
                    a.moveTo(x1, cy);
                    a.lineTo(x0 + (x1 - x0) * 0.35f, cy - ah);
                    a.lineTo(x0 + (x1 - x0) * 0.35f, cy + ah);
                    a.close();
                    c.drawPath(a, f);
                    c.drawLine(x0, cy, x1, cy, p);
                }
                if (style == V_RPZ) {
                    float rr = bh * 0.55f;
                    c.drawCircle(cx, cy + bh + rr * 0.9f, rr, bg);
                    c.drawCircle(cx, cy + bh + rr * 0.9f, rr, p);
                }
                break;
            }
            case V_ACT:
            case V_THREE: {
                if (style == V_THREE) {
                    // the third port, down the side
                    c.drawRect(cx - d / 2, cy, cx + d / 2, r.bottom - sw, bg);
                    c.drawLine(cx - d / 2, cy + bh, cx - d / 2, r.bottom - sw, p);
                    c.drawLine(cx + d / 2, cy + bh, cx + d / 2, r.bottom - sw, p);
                    c.drawLine(cx - d * 0.85f, r.bottom - sw, cx + d * 0.85f, r.bottom - sw, p);
                }
                float a = Math.min(bw * 0.6f, h * 0.36f);
                RectF box = new RectF(cx - a, cy - a, cx + a, cy + a);
                c.drawRect(box, bg);
                c.drawRect(box, p);
                Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
                t.setColor(color);
                t.setTextAlign(Paint.Align.CENTER);
                t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                t.setTextSize(a * 1.15f);
                c.drawText("M", cx, cy + a * 0.42f, t);
                break;
            }
            case V_SOL: {
                float a = Math.min(bw * 0.5f, h * 0.3f);
                RectF box = new RectF(cx - a, cy - a, cx + a, cy + a);
                c.drawRect(box, bg);
                c.drawRect(box, p);
                c.drawLine(box.left, box.bottom, box.right, box.top, p);
                break;
            }
            case V_BONNET: {
                float rr = Math.min(h / 2 - sw, bw * 0.55f);
                Path hex = new Path();
                for (int i = 0; i < 6; i++) {
                    double an = Math.PI / 3 * i + Math.PI / 6;
                    float x = cx + (float) Math.cos(an) * rr, y = cy + (float) Math.sin(an) * rr;
                    if (i == 0) hex.moveTo(x, y);
                    else hex.lineTo(x, y);
                }
                hex.close();
                c.drawPath(hex, bg);
                c.drawPath(hex, p);
                c.drawCircle(cx, cy, rr * 0.5f, p);
                c.drawCircle(cx, cy, rr * 0.16f, f);
                break;
            }
            case V_STRAINER: {
                // the screen leg, angled down and away
                Path leg = new Path();
                float lx = cx - d * 0.2f, ly = cy + bh * 0.4f, len = (r.bottom - sw - ly) * 1.25f;
                float ux = 0.6f, uy = 0.8f;
                leg.moveTo(lx - uy * d * 0.45f, ly + ux * d * 0.45f);
                leg.lineTo(lx - uy * d * 0.45f + ux * len, ly + ux * d * 0.45f + uy * len * 0.8f);
                leg.lineTo(lx + uy * d * 0.45f + ux * len, ly - ux * d * 0.45f + uy * len * 0.8f);
                leg.lineTo(lx + uy * d * 0.45f, ly - ux * d * 0.45f);
                leg.close();
                c.drawPath(leg, bg);
                c.drawPath(leg, p);
                c.drawRoundRect(body, bh * 0.5f, bh * 0.5f, bg);
                c.drawRoundRect(body, bh * 0.5f, bh * 0.5f, p);
                break;
            }
            case V_CAP: {
                float rr = Math.min(h / 2 - sw, bw * 0.5f);
                c.drawCircle(cx, cy, rr, bg);
                c.drawCircle(cx, cy, rr, p);
                c.drawCircle(cx, cy, rr * 0.25f, f);
                break;
            }
            case V_SWITCH: {
                float a = Math.min(bw * 0.5f, h * 0.3f);
                RectF box = new RectF(cx - a, cy - h / 2 + sw, cx + a, cy - bh * 0.2f);
                c.drawRect(box, bg);
                c.drawRect(box, p);
                c.drawLine(cx, box.bottom, cx, cy, p);
                break;
            }
            default:
                break;
        }
    }

    static void drawSymbol(Canvas c, int sym, RectF r, int color, boolean rev) {
        int vs = valveStyle(sym);
        if (vs >= 0) {
            drawValveTop(c, vs, r, color);
            return;
        }
        float w = r.width(), h = r.height(), L = r.left, T = r.top;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(color);
        float sw = Math.min(w, h) * 0.07f;
        p.setStrokeWidth(sw);
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        f.setColor(color);
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(0xD9FFFFFF);
        float in = sw / 2f;
        RectF box = new RectF(L + in, T + in, L + w - in, T + h - in);

        switch (sym) {
            case WC: {
                RectF tank = new RectF(L + w * 0.08f, T + in, L + w * 0.92f, T + h * 0.27f);
                RectF bowl = new RectF(L + w * 0.14f, T + h * 0.31f, L + w * 0.86f, T + h - in);
                c.drawRoundRect(tank, sw, sw, bg);
                c.drawRoundRect(tank, sw, sw, p);
                c.drawOval(bowl, bg);
                c.drawOval(bowl, p);
                break;
            }
            case BASIN: {
                c.drawRoundRect(box, h * 0.15f, h * 0.15f, bg);
                c.drawRoundRect(box, h * 0.15f, h * 0.15f, p);
                c.drawOval(L + w * 0.16f, T + h * 0.22f, L + w * 0.84f, T + h * 0.84f, p);
                c.drawCircle(L + w * 0.5f, T + h * 0.53f, sw * 0.9f, f);
                break;
            }
            case SINK: {
                c.drawRect(box, bg);
                c.drawRect(box, p);
                c.drawRoundRect(L + w * 0.07f, T + h * 0.14f, L + w * 0.47f, T + h * 0.86f, sw, sw, p);
                c.drawRoundRect(L + w * 0.53f, T + h * 0.14f, L + w * 0.93f, T + h * 0.86f, sw, sw, p);
                break;
            }
            case SHOWER: {
                c.drawRect(box, bg);
                c.drawRect(box, p);
                c.drawLine(box.left, box.top, box.right, box.bottom, p);
                c.drawLine(box.right, box.top, box.left, box.bottom, p);
                c.drawCircle(L + w / 2, T + h / 2, Math.min(w, h) * 0.12f, bg);
                c.drawCircle(L + w / 2, T + h / 2, Math.min(w, h) * 0.12f, p);
                break;
            }
            case FD: {
                float rr = Math.min(w, h) / 2 - in;
                c.drawCircle(L + w / 2, T + h / 2, rr, bg);
                c.drawCircle(L + w / 2, T + h / 2, rr, p);
                float k = rr * 0.6f;
                c.drawLine(L + w / 2 - k, T + h / 2, L + w / 2 + k, T + h / 2, p);
                c.drawLine(L + w / 2, T + h / 2 - k, L + w / 2, T + h / 2 + k, p);
                break;
            }
            case WH: {
                float rr = Math.min(w, h) / 2 - in;
                c.drawCircle(L + w / 2, T + h / 2, rr, bg);
                c.drawCircle(L + w / 2, T + h / 2, rr, p);
                inner(c, "WH", r, color, 0.36f);
                break;
            }
            case AC: {
                c.drawRoundRect(box, h * 0.2f, h * 0.2f, bg);
                c.drawRoundRect(box, h * 0.2f, h * 0.2f, p);
                c.drawLine(L + w * 0.08f, T + h * 0.72f, L + w * 0.92f, T + h * 0.72f, p);
                inner(c, "AC", new RectF(L, T, L + w, T + h * 0.7f), color, 0.55f);
                break;
            }
            case FCU: {
                c.drawRect(box, bg);
                c.drawRect(box, p);
                inner(c, "FCU", r, color, 0.42f);
                break;
            }
            case DIFF: {
                c.drawRect(box, bg);
                c.drawRect(box, p);
                RectF ir = new RectF(L + w * 0.3f, T + h * 0.3f, L + w * 0.7f, T + h * 0.7f);
                c.drawRect(ir, p);
                c.drawLine(box.left, box.top, ir.left, ir.top, p);
                c.drawLine(box.right, box.top, ir.right, ir.top, p);
                c.drawLine(box.left, box.bottom, ir.left, ir.bottom, p);
                c.drawLine(box.right, box.bottom, ir.right, ir.bottom, p);
                break;
            }
            case GRILLE: {
                c.drawRect(box, bg);
                c.drawRect(box, p);
                for (int i = 1; i <= 4; i++) {
                    float y = T + h * i / 5f;
                    c.drawLine(L + w * 0.1f, y, L + w * 0.9f, y, p);
                }
                break;
            }
            case EXFAN: {
                float rr = Math.min(w, h) / 2 - in, cx = L + w / 2, cy = T + h / 2;
                c.drawCircle(cx, cy, rr, bg);
                c.drawCircle(cx, cy, rr, p);
                float k = rr * 0.7071f;
                c.drawLine(cx - k, cy - k, cx + k, cy + k, p);
                c.drawLine(cx + k, cy - k, cx - k, cy + k, p);
                c.drawCircle(cx, cy, rr * 0.22f, f);
                break;
            }
            case THERMO: {
                c.drawRoundRect(box, sw, sw, bg);
                c.drawRoundRect(box, sw, sw, p);
                inner(c, "T", r, color, 0.6f);
                break;
            }
            case VALVE: {
                Path v = new Path();
                v.moveTo(box.left, box.top);
                v.lineTo(L + w / 2, T + h / 2);
                v.lineTo(box.left, box.bottom);
                v.close();
                v.moveTo(box.right, box.top);
                v.lineTo(L + w / 2, T + h / 2);
                v.lineTo(box.right, box.bottom);
                v.close();
                c.drawPath(v, bg);
                c.drawPath(v, p);
                break;
            }
            case PUMP: {
                float rr = Math.min(w, h) / 2 - in, cx = L + w / 2, cy = T + h / 2;
                c.drawCircle(cx, cy, rr, bg);
                c.drawCircle(cx, cy, rr, p);
                Path t = new Path();
                t.moveTo(cx - rr * 0.45f, cy - rr * 0.55f);
                t.lineTo(cx + rr * 0.6f, cy);
                t.lineTo(cx - rr * 0.45f, cy + rr * 0.55f);
                t.close();
                c.drawPath(t, f);
                break;
            }
            case PANEL: {
                c.drawRect(box, bg);
                Path t = new Path();
                t.moveTo(box.right, box.top);
                t.lineTo(box.right, box.bottom);
                t.lineTo(box.left, box.bottom);
                t.close();
                c.drawPath(t, f);
                c.drawRect(box, p);
                break;
            }
            case LIGHT: {
                float rr = Math.min(w, h) / 2 - in, cx = L + w / 2, cy = T + h / 2;
                c.drawCircle(cx, cy, rr, bg);
                c.drawCircle(cx, cy, rr, p);
                float k = rr * 0.7071f;
                c.drawLine(cx - k, cy - k, cx + k, cy + k, p);
                c.drawLine(cx + k, cy - k, cx - k, cy + k, p);
                break;
            }
            default:
                drawPlan(c, sym, r, color, p, f, bg, sw, rev);
                break;
        }
        // air terminals: which way the air goes
        int fd = flowOf(sym);
        if (fd != 0 && sym != 58) {
            if (rev) fd = -fd;
            flowArrows(c, box, fd > 0, color);
        }
    }

    /** Plan (top-view) symbols added later: 16 onward. */
    /** A valve body: two triangles point to point between x0 and x1 at height cy (half = half height). */
    private static void bowtie(Canvas c, float x0, float x1, float cy, float half, Paint p, Paint bg, Paint fill) {
        float mx = (x0 + x1) / 2;
        Path v = new Path();
        v.moveTo(x0, cy - half);
        v.lineTo(mx, cy);
        v.lineTo(x0, cy + half);
        v.close();
        v.moveTo(x1, cy - half);
        v.lineTo(mx, cy);
        v.lineTo(x1, cy + half);
        v.close();
        c.drawPath(v, bg);
        if (fill != null) c.drawPath(v, fill);
        c.drawPath(v, p);
    }

    /** A letter (or two) in a small box: actuators, switches, pump types. */
    private static void badge(Canvas c, RectF b, String t, int color, Paint p, Paint bg) {
        c.drawRect(b, bg);
        c.drawRect(b, p);
        Paint tx = new Paint(Paint.ANTI_ALIAS_FLAG);
        tx.setColor(color);
        tx.setTextAlign(Paint.Align.CENTER);
        tx.setTypeface(Typeface.DEFAULT_BOLD);
        tx.setTextSize(b.height() * 0.72f);
        while (tx.measureText(t) > b.width() * 0.9f && tx.getTextSize() > 1) tx.setTextSize(tx.getTextSize() * 0.9f);
        c.drawText(t, b.centerX(), b.centerY() + tx.getTextSize() * 0.36f, tx);
    }

    /** A pump: circle with the outlet triangle; letter inside for the type. */
    private static void pump(Canvas c, float cx, float cy, float rad, String t, int color, Paint p, Paint f, Paint bg) {
        c.drawCircle(cx, cy, rad, bg);
        c.drawCircle(cx, cy, rad, p);
        Path tri = new Path();
        tri.moveTo(cx - rad * 0.55f, cy - rad * 0.6f);
        tri.lineTo(cx + rad * 0.75f, cy);
        tri.lineTo(cx - rad * 0.55f, cy + rad * 0.6f);
        tri.close();
        if (t == null) {
            c.drawPath(tri, f);
            return;
        }
        c.drawPath(tri, p);
        Paint tx = new Paint(Paint.ANTI_ALIAS_FLAG);
        tx.setColor(color);
        tx.setTextAlign(Paint.Align.CENTER);
        tx.setTypeface(Typeface.DEFAULT_BOLD);
        tx.setTextSize(rad * 0.8f);
        c.drawText(t, cx - rad * 0.05f, cy + rad * 0.28f, tx);
    }

    /** Valves, pumps and fire fighting items added later (72 on). */
    private static void drawMore(Canvas c, int sym, RectF box, float cx, float cy, float w, float h, float T,
                                 float in, int color, Paint p, Paint f, Paint bg) {
        float half = h * 0.3f;
        switch (sym) {
            case 72: { // angle valve: body turned 90 degrees, handwheel
                Path v = new Path();
                v.moveTo(box.left, cy - half); v.lineTo(cx, cy); v.lineTo(box.left, cy + half); v.close();
                v.moveTo(cx - half, box.bottom); v.lineTo(cx, cy); v.lineTo(cx + half, box.bottom); v.close();
                c.drawPath(v, bg);
                c.drawPath(v, p);
                c.drawLine(cx, cy, cx, box.top + h * 0.12f, p);
                c.drawLine(cx - half * 0.6f, box.top + h * 0.12f, cx + half * 0.6f, box.top + h * 0.12f, p);
                break;
            }
            case 73: // needle: body with a sharp stem
                bowtie(c, box.left, box.right, cy + h * 0.1f, half, p, bg, null);
                c.drawLine(cx, cy + h * 0.1f, cx, box.top, p);
                c.drawLine(cx - half * 0.3f, box.top + h * 0.15f, cx, cy + h * 0.1f, p);
                c.drawLine(cx + half * 0.3f, box.top + h * 0.15f, cx, cy + h * 0.1f, p);
                break;
            case 74: // plug: body with a square in the middle
                bowtie(c, box.left, box.right, cy, half, p, bg, null);
                c.drawRect(cx - half * 0.35f, cy - half * 0.35f, cx + half * 0.35f, cy + half * 0.35f, f);
                break;
            case 75: { // diaphragm: body with an arc over it
                bowtie(c, box.left, box.right, cy + h * 0.1f, half, p, bg, null);
                RectF arc = new RectF(cx - half, box.top + h * 0.05f, cx + half, cy + h * 0.1f);
                c.drawArc(arc, 180, 180, false, p);
                break;
            }
            case 76: // PICV: body + actuator "P"
                bowtie(c, box.left, box.right, cy + h * 0.18f, half * 0.85f, p, bg, null);
                c.drawLine(cx, cy + h * 0.18f, cx, box.top + h * 0.38f, p);
                badge(c, new RectF(cx - w * 0.22f, box.top, cx + w * 0.22f, box.top + h * 0.38f), "PI", color, p, bg);
                break;
            case 77: { // thermostatic mixing: three-way body with a "T"
                Path v = new Path();
                v.moveTo(box.left, cy - half); v.lineTo(cx, cy); v.lineTo(box.left, cy + half); v.close();
                v.moveTo(box.right, cy - half); v.lineTo(cx, cy); v.lineTo(box.right, cy + half); v.close();
                v.moveTo(cx - half, box.bottom); v.lineTo(cx, cy); v.lineTo(cx + half, box.bottom); v.close();
                c.drawPath(v, bg);
                c.drawPath(v, p);
                badge(c, new RectF(cx - half * 0.7f, box.top, cx + half * 0.7f, box.top + half * 1.2f), "T", color, p, bg);
                c.drawLine(cx, cy, cx, box.top + half * 1.2f, p);
                break;
            }
            case 78: { // double check: two check valves in a row
                float mid = box.left + (box.right - box.left) / 2;
                for (int i = 0; i < 2; i++) {
                    float x0 = i == 0 ? box.left : mid, x1 = i == 0 ? mid : box.right;
                    bowtie(c, x0, x1, cy, half, p, bg, null);
                    c.drawLine(x1 - (x1 - x0) * 0.15f, cy - half, x1 - (x1 - x0) * 0.15f, cy + half, p);
                }
                break;
            }
            case 79: { // RPZ: two checks with a relief port below
                float mid = box.left + (box.right - box.left) / 2;
                bowtie(c, box.left, mid, cy - h * 0.08f, half * 0.85f, p, bg, null);
                bowtie(c, mid, box.right, cy - h * 0.08f, half * 0.85f, p, bg, null);
                c.drawLine(mid, cy - h * 0.08f, mid, box.bottom, p);
                c.drawLine(mid - half * 0.4f, box.bottom - half * 0.4f, mid, box.bottom, p);
                c.drawLine(mid + half * 0.4f, box.bottom - half * 0.4f, mid, box.bottom, p);
                break;
            }
            case 80: { // foot valve: check body with a strainer basket below
                bowtie(c, box.left, box.right, cy - h * 0.15f, half * 0.8f, p, bg, null);
                RectF bs = new RectF(cx - w * 0.25f, cy + h * 0.05f, cx + w * 0.25f, box.bottom);
                c.drawRect(bs, bg);
                c.drawRect(bs, p);
                for (int i = 1; i < 4; i++) {
                    float x = bs.left + bs.width() * i / 4f;
                    c.drawLine(x, bs.top, x, bs.bottom, p);
                }
                break;
            }
            case 81: // T&P relief: body, stem, arrow out + "T"
                bowtie(c, box.left, box.right, cy + h * 0.2f, half * 0.8f, p, bg, null);
                c.drawLine(cx, cy + h * 0.2f, cx, box.top, p);
                c.drawLine(cx, box.top, cx - half * 0.4f, box.top + half * 0.6f, p);
                c.drawLine(cx, box.top, cx + half * 0.4f, box.top + half * 0.6f, p);
                badge(c, new RectF(box.right - w * 0.3f, box.top, box.right, box.top + h * 0.3f), "TP", color, p, bg);
                break;
            case 82: // gas valve: body, handle bar, "G"
                bowtie(c, box.left, box.right, cy + h * 0.1f, half, p, bg, null);
                c.drawLine(cx, cy + h * 0.1f, cx + w * 0.35f, box.top + h * 0.1f, p);
                badge(c, new RectF(box.left, box.top, box.left + w * 0.3f, box.top + h * 0.3f), "G", color, p, bg);
                break;
            case 83: pump(c, cx, cy, Math.min(w, h) * 0.45f, null, color, p, f, bg); // circulator
                c.drawLine(box.left, cy, cx - Math.min(w, h) * 0.45f, cy, p);
                c.drawLine(cx + Math.min(w, h) * 0.45f, cy, box.right, cy, p);
                break;
            case 84: { // end-suction: pump on a base
                float rad = Math.min(w * 0.38f, h * 0.38f);
                pump(c, cx - w * 0.1f, cy - h * 0.05f, rad, null, color, p, f, bg);
                c.drawRect(box.left, box.bottom - h * 0.12f, box.right, box.bottom, p);
                RectF mot = new RectF(cx + rad * 0.7f, cy - rad * 0.55f, box.right, cy + rad * 0.45f);
                c.drawRect(mot, bg);
                c.drawRect(mot, p);
                break;
            }
            case 85: { // booster set: two pumps on a skid with a vessel
                float rad = Math.min(w * 0.18f, h * 0.34f);
                pump(c, box.left + w * 0.22f, cy, rad, null, color, p, f, bg);
                pump(c, box.left + w * 0.52f, cy, rad, null, color, p, f, bg);
                c.drawRoundRect(new RectF(box.right - w * 0.2f, box.top + h * 0.1f, box.right, box.bottom - h * 0.1f), w * 0.08f, w * 0.08f, p);
                c.drawRect(box, p);
                break;
            }
            case 86: { // submersible: pump in a pit
                c.drawRect(box, bg);
                c.drawRect(box, p);
                pump(c, cx, cy + h * 0.08f, Math.min(w, h) * 0.3f, "S", color, p, f, bg);
                c.drawLine(cx, box.top, cx, cy - Math.min(w, h) * 0.22f, p);
                break;
            }
            case 87: pump(c, cx, cy, Math.min(w, h) * 0.45f, "C", color, p, f, bg); // condensate pump
                break;
            case 88: // OS&Y: gate valve with the yoke and rising stem
                bowtie(c, box.left, box.right, cy + h * 0.18f, half * 0.85f, p, bg, null);
                c.drawRect(cx - half * 0.5f, box.top + h * 0.12f, cx + half * 0.5f, cy + h * 0.18f, p);
                c.drawLine(cx, box.top, cx, cy + h * 0.18f, p);
                c.drawLine(cx - half * 0.8f, box.top + h * 0.05f, cx + half * 0.8f, box.top + h * 0.05f, p);
                break;
            case 89: // butterfly with tamper switch
                bowtie(c, box.left, box.right, cy + h * 0.18f, half * 0.85f, p, bg, null);
                c.drawLine(cx, cy + h * 0.18f - half, cx, cy + h * 0.18f + half, p);
                badge(c, new RectF(cx - w * 0.16f, box.top, cx + w * 0.16f, box.top + h * 0.3f), "TS", color, p, bg);
                break;
            case 90: { // zone control valve assembly: valve + flow switch + test/drain
                float mid = box.left + w * 0.42f;
                bowtie(c, box.left, mid, cy + h * 0.15f, half * 0.75f, p, bg, null);
                c.drawLine(mid, cy + h * 0.15f, box.right, cy + h * 0.15f, p);
                badge(c, new RectF(mid + w * 0.08f, box.top, mid + w * 0.33f, box.top + h * 0.34f), "FS", color, p, bg);
                c.drawLine(mid + w * 0.2f, box.top + h * 0.34f, mid + w * 0.2f, cy + h * 0.15f, p);
                badge(c, new RectF(box.left + w * 0.06f, box.top, box.left + w * 0.3f, box.top + h * 0.34f), "TS", color, p, bg);
                break;
            }
            case 91: // flow switch: pipe with paddle box "FS"
                c.drawLine(box.left, cy + h * 0.2f, box.right, cy + h * 0.2f, p);
                badge(c, new RectF(cx - w * 0.28f, box.top, cx + w * 0.28f, cy), "FS", color, p, bg);
                c.drawLine(cx, cy, cx, cy + h * 0.2f, p);
                break;
            case 92: // tamper switch
                c.drawLine(box.left, cy + h * 0.2f, box.right, cy + h * 0.2f, p);
                badge(c, new RectF(cx - w * 0.28f, box.top, cx + w * 0.28f, cy), "TS", color, p, bg);
                c.drawLine(cx, cy, cx, cy + h * 0.2f, p);
                break;
            case 93: { // landing valve: angle valve with outlet coupling
                Path v = new Path();
                v.moveTo(box.left, cy - half); v.lineTo(cx, cy); v.lineTo(box.left, cy + half); v.close();
                v.moveTo(cx - half, box.top); v.lineTo(cx, cy); v.lineTo(cx + half, box.top); v.close();
                c.drawPath(v, bg);
                c.drawPath(v, f);
                c.drawPath(v, p);
                c.drawCircle(cx + w * 0.25f, cy + h * 0.25f, Math.min(w, h) * 0.12f, p);
                break;
            }
            case 94: // deluge valve: body in a box, "D"
            case 95: { // pre-action: "PA"
                bowtie(c, box.left, box.right, cy + h * 0.15f, half * 0.85f, p, bg, null);
                badge(c, new RectF(cx - w * 0.2f, box.top, cx + w * 0.2f, box.top + h * 0.32f), sym == 94 ? "D" : "PA", color, p, bg);
                c.drawLine(cx, box.top + h * 0.32f, cx, cy + h * 0.15f, p);
                break;
            }
            case 96: { // fire hydrant: barrel with two outlets
                float rad = Math.min(w, h) * 0.3f;
                c.drawCircle(cx, cy, rad, bg);
                c.drawCircle(cx, cy, rad, f);
                c.drawLine(box.left, cy, cx - rad, cy, p);
                c.drawLine(cx + rad, cy, box.right, cy, p);
                c.drawLine(cx, cy + rad, cx, box.bottom, p);
                break;
            }
            case 97: // test & drain: valve with sight glass and an arrow down
                bowtie(c, box.left, box.right, cy - h * 0.12f, half * 0.75f, p, bg, null);
                c.drawCircle(cx, cy - h * 0.12f, half * 0.25f, f);
                c.drawLine(cx, cy - h * 0.12f, cx, box.bottom, p);
                c.drawLine(cx - half * 0.35f, box.bottom - half * 0.5f, cx, box.bottom, p);
                c.drawLine(cx + half * 0.35f, box.bottom - half * 0.5f, cx, box.bottom, p);
                break;
            case 98: case 99: case 100: { // fire pumps: E (electric), D (diesel), J (jockey)
                float rad = Math.min(w * 0.36f, h * 0.42f);
                pump(c, cx - w * 0.08f, cy, rad, sym == 98 ? "E" : sym == 99 ? "D" : "J", color, p, f, bg);
                c.drawLine(box.left, cy, cx - w * 0.08f - rad, cy, p);
                c.drawLine(cx - w * 0.08f + rad, cy, box.right, cy, p);
                break;
            }
            default:
                c.drawCircle(cx, cy, Math.min(w, h) / 2 - in, p);
        }
    }

    private static void drawPlan(Canvas c, int sym, RectF r, int color, Paint p, Paint f, Paint bg, float sw, boolean rev) {
        float w = r.width(), h = r.height(), L = r.left, T = r.top, in = sw / 2f;
        float cx = L + w / 2, cy = T + h / 2, rr = Math.min(w, h) / 2 - in;
        RectF box = new RectF(L + in, T + in, L + w - in, T + h - in);
        if (sym >= 72) {
            drawMore(c, sym, box, cx, cy, w, h, T, in, color, p, f, bg);
            return;
        }
        switch (sym) {
            case 59: case 60: case 61: case 62: case 63: case 64: case 66: case 68: case 69: case 70: {
                // valves: the two-triangle body, then what marks each kind
                float bt = T + h * (sym == 66 || sym == 68 ? 0.45f : 0.2f), bb = T + h * (sym == 66 || sym == 68 ? 0.95f : 0.8f);
                float bcy = (bt + bb) / 2, bh = (bb - bt) / 2;
                Path v = new Path();
                v.moveTo(box.left, bt);
                v.lineTo(cx, bcy);
                v.lineTo(box.left, bb);
                v.close();
                v.moveTo(box.right, bt);
                v.lineTo(cx, bcy);
                v.lineTo(box.right, bb);
                v.close();
                c.drawPath(v, bg);
                if (sym == 61) c.drawPath(v, f); // ball valve: solid body
                c.drawPath(v, p);
                switch (sym) {
                    case 60: // globe: solid ball in the middle
                        c.drawCircle(cx, bcy, bh * 0.35f, f);
                        break;
                    case 61:
                        c.drawCircle(cx, bcy, bh * 0.3f, bg);
                        break;
                    case 62: // butterfly: disc across
                        c.drawLine(cx, bt - bh * 0.15f, cx, bb + bh * 0.15f, p);
                        c.drawCircle(cx, bcy, bh * 0.22f, f);
                        break;
                    case 63: { // balancing: an arrow through it
                        float ax = box.left + w * 0.15f, ay = bb + bh * 0.1f, bx2 = box.right - w * 0.15f, by2 = bt - bh * 0.1f;
                        c.drawLine(ax, ay, bx2, by2, p);
                        float ang = (float) Math.atan2(by2 - ay, bx2 - ax), hl = bh * 0.45f;
                        c.drawLine(bx2, by2, bx2 - hl * (float) Math.cos(ang - 0.5f), by2 - hl * (float) Math.sin(ang - 0.5f), p);
                        c.drawLine(bx2, by2, bx2 - hl * (float) Math.cos(ang + 0.5f), by2 - hl * (float) Math.sin(ang + 0.5f), p);
                        break;
                    }
                    case 64: // PRV: a stem with a spring on top
                        c.drawLine(cx, bcy, cx, T + in, p);
                        for (int i = 0; i < 3; i++) {
                            float yy = T + in + (bt - T - in) * (0.2f + 0.25f * i);
                            c.drawLine(cx - bh * 0.4f, yy, cx + bh * 0.4f, yy + (bt - T) * 0.12f, p);
                        }
                        break;
                    case 66: case 68: { // motorized / solenoid: stem up to a box with M / S
                        c.drawLine(cx, bcy, cx, T + h * 0.38f, p);
                        float bw = Math.min(w * 0.42f, h * 0.36f);
                        RectF act = new RectF(cx - bw / 2, T + in, cx + bw / 2, T + in + bw * 0.8f);
                        c.drawRect(act, bg);
                        c.drawRect(act, p);
                        Paint tx = new Paint(Paint.ANTI_ALIAS_FLAG);
                        tx.setColor(color);
                        tx.setTextAlign(Paint.Align.CENTER);
                        tx.setTypeface(Typeface.DEFAULT_BOLD);
                        tx.setTextSize(act.height() * 0.75f);
                        c.drawText(sym == 66 ? "M" : "S", act.centerX(), act.bottom - act.height() * 0.2f, tx);
                        break;
                    }
                    case 69: // float valve: lever with a ball
                        c.drawLine(cx, bcy, box.right - w * 0.05f, T + in + h * 0.05f, p);
                        c.drawCircle(box.right - w * 0.08f, T + in + h * 0.08f, h * 0.09f, bg);
                        c.drawCircle(box.right - w * 0.08f, T + in + h * 0.08f, h * 0.09f, p);
                        break;
                    case 70: { // safety / relief: stem with an arrow out of the top
                        c.drawLine(cx, bcy, cx, T + in, p);
                        float hl = bh * 0.5f;
                        c.drawLine(cx, T + in, cx - hl * 0.6f, T + in + hl, p);
                        c.drawLine(cx, T + in, cx + hl * 0.6f, T + in + hl, p);
                        break;
                    }
                    default: // gate: a bar on top
                        c.drawLine(cx, bcy, cx, T + in + h * 0.05f, p);
                        c.drawLine(cx - bh * 0.5f, T + in + h * 0.05f, cx + bh * 0.5f, T + in + h * 0.05f, p);
                }
                break;
            }
            case 65: { // Y-strainer: pipe line with a slanted screen leg
                c.drawLine(box.left, cy - h * 0.12f, box.right, cy - h * 0.12f, p);
                RectF body = new RectF(box.left + w * 0.15f, cy - h * 0.3f, box.right - w * 0.15f, cy + h * 0.06f);
                c.drawRect(body, bg);
                c.drawRect(body, p);
                Path leg = new Path();
                leg.moveTo(cx - w * 0.1f, cy + h * 0.06f);
                leg.lineTo(cx + w * 0.12f, box.bottom);
                leg.lineTo(cx + w * 0.3f, box.bottom - h * 0.08f);
                leg.lineTo(cx + w * 0.12f, cy + h * 0.06f);
                c.drawPath(leg, bg);
                c.drawPath(leg, p);
                c.drawLine(cx + w * 0.01f, cy + h * 0.18f, cx + w * 0.2f, box.bottom - h * 0.1f, p);
                break;
            }
            case 67: { // motorized 3-way: three triangles meeting, actuator on top
                float s3 = Math.min(w, h) * 0.32f, my = cy + h * 0.12f;
                Path v = new Path();
                v.moveTo(box.left, my - s3 * 0.6f); v.lineTo(cx, my); v.lineTo(box.left, my + s3 * 0.6f); v.close();
                v.moveTo(box.right, my - s3 * 0.6f); v.lineTo(cx, my); v.lineTo(box.right, my + s3 * 0.6f); v.close();
                v.moveTo(cx - s3 * 0.6f, box.bottom); v.lineTo(cx, my); v.lineTo(cx + s3 * 0.6f, box.bottom); v.close();
                c.drawPath(v, bg);
                c.drawPath(v, p);
                c.drawLine(cx, my, cx, T + h * 0.3f, p);
                RectF act = new RectF(cx - s3 * 0.6f, T + in, cx + s3 * 0.6f, T + h * 0.3f);
                c.drawRect(act, bg);
                c.drawRect(act, p);
                Paint tx = new Paint(Paint.ANTI_ALIAS_FLAG);
                tx.setColor(color);
                tx.setTextAlign(Paint.Align.CENTER);
                tx.setTypeface(Typeface.DEFAULT_BOLD);
                tx.setTextSize(act.height() * 0.75f);
                c.drawText("M", act.centerX(), act.bottom - act.height() * 0.2f, tx);
                break;
            }
            case 71: { // automatic air vent: small body on a stem with a cap
                RectF body = new RectF(cx - w * 0.3f, T + h * 0.25f, cx + w * 0.3f, T + h * 0.75f);
                c.drawLine(cx, box.bottom, cx, body.bottom, p);
                c.drawRoundRect(body, w * 0.12f, w * 0.12f, bg);
                c.drawRoundRect(body, w * 0.12f, w * 0.12f, p);
                c.drawLine(cx, body.top, cx, T + in, p);
                c.drawLine(cx - w * 0.15f, T + in, cx + w * 0.15f, T + in, p);
                break;
            }
            case 16: { // floor trap: square body, round grating with bars, inlet stubs
                c.drawRect(box, bg);
                c.drawRect(box, p);
                float gr = rr * 0.62f;
                c.drawCircle(cx, cy, gr, p);
                for (int i = -1; i <= 1; i++) {
                    float y = cy + i * gr * 0.5f, half = (float) Math.sqrt(Math.max(0, gr * gr - (i * gr * 0.5f) * (i * gr * 0.5f)));
                    c.drawLine(cx - half * 0.85f, y, cx + half * 0.85f, y, p);
                }
                break;
            }
            case 17: { // urinal: wall line with a D-shaped bowl
                c.drawLine(L, T + in, L + w, T + in, p);
                RectF bowl = new RectF(L + w * 0.12f, T - h * 0.35f, L + w * 0.88f, T + h - in);
                c.drawArc(bowl, 0, 180, true, bg);
                c.drawArc(bowl, 0, 180, false, p);
                c.drawCircle(cx, T + h * 0.55f, sw * 0.9f, f);
                break;
            }
            case 18: { // bathtub: outer rim, inner basin, drain at one end
                c.drawRoundRect(box, sw * 2, sw * 2, bg);
                c.drawRoundRect(box, sw * 2, sw * 2, p);
                RectF basin = new RectF(L + w * 0.07f, T + h * 0.14f, L + w * 0.93f, T + h * 0.86f);
                c.drawRoundRect(basin, h * 0.32f, h * 0.32f, p);
                c.drawCircle(L + w * 0.82f, cy, sw * 1.1f, f);
                break;
            }
            case 19: { // bidet: oval bowl with tap at the back
                RectF bowl = new RectF(L + w * 0.1f, T + h * 0.12f, L + w * 0.9f, T + h - in);
                c.drawOval(bowl, bg);
                c.drawOval(bowl, p);
                c.drawCircle(cx, T + h * 0.08f + in, sw * 1.3f, f);
                c.drawCircle(cx, T + h * 0.6f, sw * 0.9f, f);
                break;
            }
            case 20: { // hose tap: wall line, tap body and spout
                c.drawLine(L, T + in, L + w, T + in, p);
                c.drawLine(cx, T + in, cx, cy, p);
                c.drawCircle(cx, cy + rr * 0.15f, rr * 0.45f, bg);
                c.drawCircle(cx, cy + rr * 0.15f, rr * 0.45f, p);
                c.drawLine(cx - rr * 0.6f, cy + rr * 0.15f, cx + rr * 0.6f, cy + rr * 0.15f, p);
                break;
            }
            case 21: { // clean out: round cover with square plug
                c.drawCircle(cx, cy, rr, bg);
                c.drawCircle(cx, cy, rr, p);
                float k = rr * 0.38f;
                c.drawRect(cx - k, cy - k, cx + k, cy + k, f);
                break;
            }
            case 22: { // manhole: square frame with cover and lifting keys
                c.drawRect(box, bg);
                c.drawRect(box, p);
                RectF cov = new RectF(L + w * 0.16f, T + h * 0.16f, L + w * 0.84f, T + h * 0.84f);
                c.drawRect(cov, p);
                c.drawLine(cov.left, cov.top, cov.right, cov.bottom, p);
                c.drawLine(cov.right, cov.top, cov.left, cov.bottom, p);
                break;
            }
            case 23: { // gully trap: square grating with a grid
                c.drawRect(box, bg);
                c.drawRect(box, p);
                for (int i = 1; i <= 3; i++) {
                    float x = L + w * i / 4f, y = T + h * i / 4f;
                    c.drawLine(x, T + h * 0.15f, x, T + h * 0.85f, p);
                    c.drawLine(L + w * 0.15f, y, L + w * 0.85f, y, p);
                }
                break;
            }
            case 24: // water meter
                c.drawCircle(cx, cy, rr, bg);
                c.drawCircle(cx, cy, rr, p);
                inner(c, "M", r, color, 0.55f);
                break;
            case 25: { // water tank: tank outline with access cover
                c.drawRect(box, bg);
                c.drawRect(box, p);
                c.drawCircle(L + w * 0.8f, T + h * 0.3f, Math.min(w, h) * 0.13f, p);
                inner(c, "TANK", new RectF(L, T + h * 0.35f, L + w * 0.75f, T + h), color, 0.4f);
                break;
            }
            case 26: { // cassette: square panel, centre grille, four slots
                c.drawRect(box, bg);
                c.drawRect(box, p);
                RectF g = new RectF(L + w * 0.32f, T + h * 0.32f, L + w * 0.68f, T + h * 0.68f);
                c.drawRect(g, p);
                float a = 0.14f, b = 0.24f;
                c.drawRect(L + w * b, T + h * a, L + w * (1 - b), T + h * (a + 0.08f), p);
                c.drawRect(L + w * b, T + h * (1 - a - 0.08f), L + w * (1 - b), T + h * (1 - a), p);
                c.drawRect(L + w * a, T + h * b, L + w * (a + 0.08f), T + h * (1 - b), p);
                c.drawRect(L + w * (1 - a - 0.08f), T + h * b, L + w * (1 - a), T + h * (1 - b), p);
                break;
            }
            case 27: { // ducted unit: body with supply and return collars
                RectF body = new RectF(L + w * 0.14f, T + in, L + w * 0.86f, T + h - in);
                c.drawRect(body, bg);
                c.drawRect(body, p);
                c.drawRect(L + in, T + h * 0.25f, L + w * 0.14f, T + h * 0.75f, p);
                c.drawRect(L + w * 0.86f, T + h * 0.25f, L + w - in, T + h * 0.75f, p);
                inner(c, "DU", body, color, 0.45f);
                break;
            }
            case 28: { // wall-mounted unit: long slim body with louver line
                c.drawRoundRect(box, h * 0.3f, h * 0.3f, bg);
                c.drawRoundRect(box, h * 0.3f, h * 0.3f, p);
                c.drawLine(L + w * 0.05f, T + h * 0.68f, L + w * 0.95f, T + h * 0.68f, p);
                break;
            }
            case 29: { // floor-standing unit: cabinet with top grille
                c.drawRect(box, bg);
                c.drawRect(box, p);
                for (int i = 1; i <= 3; i++) {
                    float x = L + w * (0.15f + 0.2f * i);
                    c.drawLine(x, T + h * 0.18f, x, T + h * 0.82f, p);
                }
                break;
            }
            case 30: { // VRF outdoor unit: casing with two fans seen from above
                c.drawRect(box, bg);
                c.drawRect(box, p);
                float fr = Math.min(w / 4.4f, h / 2.4f);
                for (int i = 0; i < 2; i++) {
                    float fx = L + w * (i == 0 ? 0.28f : 0.72f);
                    c.drawCircle(fx, cy, fr, p);
                    float k = fr * 0.7071f;
                    c.drawLine(fx - k, cy - k, fx + k, cy + k, p);
                    c.drawLine(fx + k, cy - k, fx - k, cy + k, p);
                }
                break;
            }
            case 31: { // refrigerant branch joint: one pipe in, two out
                float jx = L + w * 0.45f;
                c.drawLine(L + in, cy, jx, cy, p);
                c.drawLine(jx, cy, L + w - in, T + h * 0.18f, p);
                c.drawLine(jx, cy, L + w - in, T + h * 0.82f, p);
                c.drawCircle(jx, cy, sw * 1.6f, f);
                break;
            }
            case 32: { // linear slot diffuser
                c.drawRect(box, bg);
                c.drawRect(box, p);
                c.drawLine(L + w * 0.06f, T + h * 0.38f, L + w * 0.94f, T + h * 0.38f, p);
                c.drawLine(L + w * 0.06f, T + h * 0.62f, L + w * 0.94f, T + h * 0.62f, p);
                break;
            }
            case 33: // round diffuser: rings
                c.drawCircle(cx, cy, rr, bg);
                c.drawCircle(cx, cy, rr, p);
                c.drawCircle(cx, cy, rr * 0.66f, p);
                c.drawCircle(cx, cy, rr * 0.33f, p);
                break;
            case 34: { // exhaust grille: square with diagonal blades
                c.drawRect(box, bg);
                c.drawRect(box, p);
                c.save();
                c.clipRect(box);
                for (int i = -2; i <= 2; i++) {
                    float o = i * w * 0.28f;
                    c.drawLine(L + o, T + h, L + w + o, T, p);
                }
                c.restore();
                break;
            }
            case 35: { // fresh air louver: frame with angled blades and an inward arrow
                c.drawRect(box, bg);
                c.drawRect(box, p);
                for (int i = 1; i <= 4; i++) {
                    float x = L + w * i / 5f;
                    c.drawLine(x - w * 0.05f, T + h * 0.2f, x + w * 0.05f, T + h * 0.8f, p);
                }
                break;
            }
            case 36: { // volume control damper: a thin frame across the duct, blades on a spindle, handle on top
                float lw = Math.max(h * 0.012f, w * 0.035f);
                p.setStrokeWidth(lw);
                float top = T + h * 0.1f, bot = T + h - lw / 2, l = L + w * 0.12f, rt = L + w * 0.88f;
                RectF fr = new RectF(l, top, rt, bot);
                c.drawRect(fr, bg);
                c.drawRect(fr, p);
                // spindle along the middle, five blades turned across it
                c.drawLine(cx, top, cx, bot, p);
                float bl = (rt - l) * 0.32f;
                for (int i = 0; i < 5; i++) {
                    float y = top + (bot - top) * (0.14f + 0.18f * i);
                    c.drawLine(cx - bl, y + bl * 0.45f, cx + bl, y - bl * 0.45f, p);
                }
                // the quadrant handle sticking out of the top
                c.drawLine(cx, top, cx, T + lw / 2, p);
                c.drawLine(cx, T + lw / 2, Math.min(L + w - lw / 2, cx + w * 0.38f), T + lw / 2, p);
                break;
            }
            case 37: { // fire damper: duct section with a cross and filled triangle
                c.drawRect(box, bg);
                c.drawRect(box, p);
                c.drawLine(box.left, box.top, box.right, box.bottom, p);
                c.drawLine(box.right, box.top, box.left, box.bottom, p);
                inner(c, "FD", new RectF(L, T, L + w * 0.42f, T + h), color, 0.35f);
                break;
            }
            case 38: // pendent sprinkler: ring with solid centre
                c.drawCircle(cx, cy, rr, bg);
                c.drawCircle(cx, cy, rr, p);
                c.drawCircle(cx, cy, rr * 0.4f, f);
                break;
            case 39: { // upright sprinkler: ring, half filled
                c.drawCircle(cx, cy, rr, bg);
                c.drawArc(new RectF(cx - rr, cy - rr, cx + rr, cy + rr), 90, 180, true, f);
                c.drawCircle(cx, cy, rr, p);
                break;
            }
            case 40: { // sidewall sprinkler: wall line with half disc spraying out
                c.drawLine(L, T + in, L + w, T + in, p);
                RectF d = new RectF(cx - h * 0.85f, T + in - h * 0.85f, cx + h * 0.85f, T + in + h * 0.85f);
                c.drawArc(d, 0, 180, true, bg);
                c.drawArc(d, 0, 180, true, p);
                c.drawCircle(cx, T + h * 0.35f, sw * 1.4f, f);
                break;
            }
            case 41: { // fire hose reel: cabinet with reel
                c.drawRect(box, bg);
                c.drawRect(box, p);
                c.drawCircle(cx, cy, rr * 0.62f, p);
                c.drawCircle(cx, cy, rr * 0.3f, p);
                c.drawCircle(cx, cy, sw, f);
                break;
            }
            case 42: { // fire extinguisher: triangle marker
                Path t = new Path();
                t.moveTo(cx, T + in);
                t.lineTo(L + w - in, T + h - in);
                t.lineTo(L + in, T + h - in);
                t.close();
                c.drawPath(t, bg);
                c.drawPath(t, p);
                inner(c, "E", new RectF(L, T + h * 0.35f, L + w, T + h), color, 0.5f);
                break;
            }
            case 43: // smoke detector
                c.drawCircle(cx, cy, rr, bg);
                c.drawCircle(cx, cy, rr, p);
                inner(c, "S", r, color, 0.55f);
                break;
            case 44: // heat detector
                c.drawCircle(cx, cy, rr, bg);
                c.drawCircle(cx, cy, rr, p);
                inner(c, "H", r, color, 0.55f);
                break;
            case 45: // manual call point: square with solid circle
                c.drawRect(box, bg);
                c.drawRect(box, p);
                c.drawCircle(cx, cy, rr * 0.45f, f);
                break;
            case 46: { // alarm bell / sounder: dome on a base
                c.drawCircle(cx, cy, rr, bg);
                RectF dome = new RectF(cx - rr * 0.75f, cy - rr * 0.75f, cx + rr * 0.75f, cy + rr * 0.75f);
                c.drawArc(dome, 180, 180, true, f);
                c.drawLine(cx - rr * 0.9f, cy + sw, cx + rr * 0.9f, cy + sw, p);
                c.drawCircle(cx, cy + rr * 0.35f, sw * 1.3f, f);
                c.drawCircle(cx, cy, rr, p);
                break;
            }
            case 47: { // alarm check valve: valve with clapper disc
                Path v = new Path();
                v.moveTo(box.left, box.top);
                v.lineTo(cx, cy);
                v.lineTo(box.left, box.bottom);
                v.close();
                v.moveTo(box.right, box.top);
                v.lineTo(cx, cy);
                v.lineTo(box.right, box.bottom);
                v.close();
                c.drawPath(v, bg);
                c.drawPath(v, p);
                c.drawCircle(cx, cy, Math.min(w, h) * 0.2f, f);
                break;
            }
            case 48: { // fire department connection: twin inlets
                c.drawRect(box, bg);
                c.drawRect(box, p);
                float ir = Math.min(w / 5f, h / 3f);
                c.drawCircle(L + w * 0.3f, cy, ir, p);
                c.drawCircle(L + w * 0.7f, cy, ir, p);
                break;
            }
            case 49: { // socket outlet: plate with two pin slots
                c.drawRoundRect(box, sw * 1.5f, sw * 1.5f, bg);
                c.drawRoundRect(box, sw * 1.5f, sw * 1.5f, p);
                c.drawLine(L + w * 0.36f, T + h * 0.3f, L + w * 0.36f, T + h * 0.7f, p);
                c.drawLine(L + w * 0.64f, T + h * 0.3f, L + w * 0.64f, T + h * 0.7f, p);
                break;
            }
            case 50: { // light switch: dot with lever
                c.drawCircle(cx - rr * 0.3f, cy + rr * 0.3f, rr * 0.45f, bg);
                c.drawCircle(cx - rr * 0.3f, cy + rr * 0.3f, rr * 0.45f, p);
                c.drawLine(cx - rr * 0.0f, cy + rr * 0.0f, cx + rr * 0.85f, cy - rr * 0.85f, p);
                c.drawLine(cx + rr * 0.85f, cy - rr * 0.85f, cx + rr * 0.85f + rr * 0.0f, cy - rr * 0.45f, p);
                break;
            }
            case 51: { // emergency light: lamp cross with half filled
                c.drawCircle(cx, cy, rr, bg);
                c.drawArc(new RectF(cx - rr, cy - rr, cx + rr, cy + rr), 0, 180, true, f);
                c.drawCircle(cx, cy, rr, p);
                float k = rr * 0.7071f;
                c.drawLine(cx - k, cy - k, cx + k, cy + k, p);
                c.drawLine(cx + k, cy - k, cx - k, cy + k, p);
                break;
            }
            case 52: // exit sign
                c.drawRect(box, bg);
                c.drawRect(box, p);
                inner(c, "EXIT", r, color, 0.52f);
                break;
            case 53: { // isolator: box with switch blade
                c.drawRect(box, bg);
                c.drawRect(box, p);
                c.drawLine(L + w * 0.2f, cy, L + w * 0.42f, cy, p);
                c.drawLine(L + w * 0.42f, cy, L + w * 0.66f, T + h * 0.25f, p);
                c.drawLine(L + w * 0.66f, cy, L + w * 0.8f, cy, p);
                break;
            }
            case 54: { // data outlet: triangle
                Path t = new Path();
                t.moveTo(cx, T + in);
                t.lineTo(L + w - in, T + h - in);
                t.lineTo(L + in, T + h - in);
                t.close();
                c.drawPath(t, bg);
                c.drawPath(t, f);
                break;
            }
            case 55: { // CCTV camera: body with lens cone
                RectF body = new RectF(L + in, T + h * 0.25f, L + w * 0.62f, T + h * 0.75f);
                c.drawRect(body, bg);
                c.drawRect(body, p);
                Path t = new Path();
                t.moveTo(L + w * 0.62f, cy);
                t.lineTo(L + w - in, T + h * 0.15f);
                t.lineTo(L + w - in, T + h * 0.85f);
                t.close();
                c.drawPath(t, p);
                break;
            }
            case 56: { // check valve: valve with one side filled (flow direction)
                Path a = new Path();
                a.moveTo(box.left, box.top);
                a.lineTo(cx, cy);
                a.lineTo(box.left, box.bottom);
                a.close();
                Path b = new Path();
                b.moveTo(box.right, box.top);
                b.lineTo(cx, cy);
                b.lineTo(box.right, box.bottom);
                b.close();
                c.drawPath(a, f);
                c.drawPath(b, bg);
                c.drawPath(a, p);
                c.drawPath(b, p);
                break;
            }
            case 58: { // fresh air outlet: short cone off the duct end (duct side on the left), flange, flow arrow
                float lw = Math.max(h * 0.012f, w * 0.012f);
                p.setStrokeWidth(lw);
                float x0 = L + lw / 2, x1 = L + w * 0.40f, x2 = L + w * 0.46f;
                float narrow = h * 0.345f, wide = h * 0.47f;
                Path t = new Path();
                t.moveTo(x0, cy - narrow);
                t.lineTo(x1, cy - wide);
                t.lineTo(x1, cy + wide);
                t.lineTo(x0, cy + narrow);
                t.close();
                c.drawPath(t, bg);
                c.drawPath(t, p);
                RectF fl = new RectF(x1, T + lw / 2, x2, T + h - lw / 2);
                c.drawRect(fl, bg);
                c.drawRect(fl, p);
                // air leaving (or, reversed, coming in)
                hollowArrow(c, L + w * 0.56f, L + w - lw, cy, h * 0.13f, !rev, p, bg);
                break;
            }
            case 57: { // pressure gauge: dial with needle
                c.drawCircle(cx, cy, rr, bg);
                c.drawCircle(cx, cy, rr, p);
                c.drawLine(cx, cy, cx + rr * 0.55f, cy - rr * 0.55f, p);
                c.drawCircle(cx, cy, sw * 1.2f, f);
                break;
            }
            default:
                c.drawCircle(cx, cy, rr, bg);
                c.drawCircle(cx, cy, rr, p);
        }
    }

    // ---- crisp text at any zoom ----

    private static final android.graphics.Matrix TMP_M = new android.graphics.Matrix();
    private static final float[] TMP_V = new float[9];

    /**
     * Draws text sized in page units so it stays sharp at every zoom: the letters are made at
     * the size they really appear on screen (or in the saved picture), not made tiny and stretched.
     */
    static void crispText(Canvas c, String s, float x, float y, Paint p) {
        float k;
        synchronized (TMP_M) {
            c.getMatrix(TMP_M);
            TMP_M.getValues(TMP_V);
            k = (float) Math.sqrt(Math.abs(TMP_V[0] * TMP_V[4] - TMP_V[1] * TMP_V[3]));
        }
        if (!(k > 0) || Math.abs(k - 1f) < 0.001f) {
            c.drawText(s, x, y, p);
            return;
        }
        float ts = p.getTextSize(), sw = p.getStrokeWidth();
        c.save();
        c.translate(x, y);
        c.scale(1f / k, 1f / k);
        p.setTextSize(ts * k);
        p.setStrokeWidth(sw * k);
        c.drawText(s, 0, 0, p);
        p.setTextSize(ts);
        p.setStrokeWidth(sw);
        c.restore();
    }

    /** Text width measured at a large size and scaled, so tiny page-unit fonts measure exactly. */
    static float measure(Paint p, String s) {
        float ts = p.getTextSize();
        if (ts <= 0) return 0;
        p.setTextSize(100);
        float w = p.measureText(s) * ts / 100f;
        p.setTextSize(ts);
        return w;
    }

    private static void inner(Canvas c, String s, RectF r, int color, float frac) {
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextAlign(Paint.Align.CENTER);
        t.setColor(color);
        float size = r.height() * frac;
        t.setTextSize(100);
        float tw = t.measureText(s) / 100f * size;
        if (tw > r.width() * 0.84f) size *= r.width() * 0.84f / tw;
        t.setTextSize(size);
        crispText(c, s, r.centerX(), r.centerY() + size * 0.36f, t);
    }

    // =====================================================================================
    // Pipes and ducts
    // =====================================================================================

    /** The two side lines of a duct, offset by half its width with mitred corners. */
    static float[][] ductEdges(float[] pts, int n, float hw) {
        int m = n / 2;
        float[] lft = new float[n], rgt = new float[n];
        for (int i = 0; i < m; i++) {
            float nx, ny, len = hw;
            float[] n0 = i > 0 ? normal(pts, i - 1, i) : null;
            float[] n1 = i < m - 1 ? normal(pts, i, i + 1) : null;
            if (n0 == null) {
                nx = n1[0];
                ny = n1[1];
            } else if (n1 == null) {
                nx = n0[0];
                ny = n0[1];
            } else {
                nx = n0[0] + n1[0];
                ny = n0[1] + n1[1];
                float l = (float) Math.hypot(nx, ny);
                if (l < 1e-4f) {
                    nx = n1[0];
                    ny = n1[1];
                } else {
                    nx /= l;
                    ny /= l;
                    float dot = nx * n1[0] + ny * n1[1];
                    len = hw / Math.max(0.35f, dot);
                }
            }
            float x = pts[2 * i], y = pts[2 * i + 1];
            lft[2 * i] = x + nx * len;
            lft[2 * i + 1] = y + ny * len;
            rgt[2 * i] = x - nx * len;
            rgt[2 * i + 1] = y - ny * len;
        }
        return new float[][]{lft, rgt};
    }

    private static float[] normal(float[] p, int a, int b) {
        float dx = p[2 * b] - p[2 * a], dy = p[2 * b + 1] - p[2 * a + 1];
        float l = (float) Math.hypot(dx, dy);
        if (l < 1e-6f) return new float[]{0, -1};
        return new float[]{-dy / l, dx / l};
    }

    static void drawRun(Canvas c, Marks.Run r, int num) {
        if (r.points() < 1) return;
        int color = r.color();
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(color);
        if (r.points() == 1) {
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(r.pts[0], r.pts[1], r.kind == Marks.Run.DUCT ? r.w / 2 : r.w, p);
            return;
        }
        if (r.kind == Marks.Run.DUCT && r.flex) {
            drawFlex(c, r, color);
        } else if (r.kind == Marks.Run.DUCT) {
            float[][] e = ductEdges(r.pts, r.n, r.w / 2);
            Path body = new Path();
            body.moveTo(e[0][0], e[0][1]);
            for (int i = 2; i < r.n; i += 2) body.lineTo(e[0][i], e[0][i + 1]);
            for (int i = r.n - 2; i >= 0; i -= 2) body.lineTo(e[1][i], e[1][i + 1]);
            body.close();
            Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
            fill.setColor((color & 0x00FFFFFF) | 0x33000000);
            c.drawPath(body, fill);
            p.setStrokeWidth(Math.max(r.w * 0.1f, r.th * 0.12f));
            p.setStrokeJoin(Paint.Join.MITER);
            c.drawPath(body, p);
        } else {
            // a pipe: two lines, its outside diameter apart, lightly filled between
            float[][] e = ductEdges(r.pts, r.n, r.w / 2);
            Path body = new Path();
            body.moveTo(e[0][0], e[0][1]);
            for (int i = 2; i < r.n; i += 2) body.lineTo(e[0][i], e[0][i + 1]);
            for (int i = r.n - 2; i >= 0; i -= 2) body.lineTo(e[1][i], e[1][i + 1]);
            body.close();
            Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
            fill.setColor((color & 0x00FFFFFF) | 0x26000000);
            c.drawPath(body, fill);
            float lw = Math.max(r.w * 0.14f, r.th * 0.06f);
            p.setStrokeWidth(lw);
            p.setStrokeCap(Paint.Cap.BUTT);
            p.setStrokeJoin(Paint.Join.MITER);
            if (Mep.PIPE_DASH[r.clampSys()]) {
                float d = Math.max(r.w * 1.6f, lw * 6);
                p.setPathEffect(new DashPathEffect(new float[]{d, d * 0.6f}, 0));
            }
            for (int s = 0; s < 2; s++) {
                Path side = new Path();
                side.moveTo(e[s][0], e[s][1]);
                for (int i = 2; i < r.n; i += 2) side.lineTo(e[s][i], e[s][i + 1]);
                c.drawPath(side, p);
            }
            p.setPathEffect(null);
        }
        float[] lp = runLabelPos(r, num);
        if (lp != null) {
            c.save();
            c.translate(lp[0], lp[1]);
            c.rotate((float) Math.toDegrees(lp[2]));
            drawLabel(c, r.label(), color, r.th, num);
            c.restore();
        }
    }

    // ---- revision clouds and notes with arrows ----

    /** The outline of a revision cloud around r: scallops bulging outward, as many points. */
    static float[] cloudPoints(RectF r) {
        float w = r.width(), h = r.height();
        float arc = Math.max(Math.min(w, h) * 0.16f, Math.max(w, h) * 0.035f);
        java.util.ArrayList<Float> out = new java.util.ArrayList<>();
        float[][] c = {{r.left, r.top}, {r.right, r.top}, {r.right, r.bottom}, {r.left, r.bottom}};
        for (int s = 0; s < 4; s++) {
            float ax = c[s][0], ay = c[s][1], bx = c[(s + 1) % 4][0], by = c[(s + 1) % 4][1];
            float len = (float) Math.hypot(bx - ax, by - ay);
            int n = Math.max(1, Math.round(len / arc));
            float ux = (bx - ax) / len, uy = (by - ay) / len;
            float nx = uy, ny = -ux; // outward for a clockwise (screen) rectangle
            for (int k = 0; k < n; k++) {
                float sx = ax + (bx - ax) * k / n, sy = ay + (by - ay) * k / n;
                float ex = ax + (bx - ax) * (k + 1) / n, ey = ay + (by - ay) * (k + 1) / n;
                float mx = (sx + ex) / 2, my = (sy + ey) / 2, rad = (float) Math.hypot(ex - sx, ey - sy) / 2;
                for (int i = 0; i <= 10; i++) {
                    double t = Math.PI * i / 10.0;
                    // from the scallop's start round the outside to its end
                    float px = mx - ux * rad * (float) Math.cos(t) + nx * rad * 0.75f * (float) Math.sin(t);
                    float py = my - uy * rad * (float) Math.cos(t) + ny * rad * 0.75f * (float) Math.sin(t);
                    out.add(px);
                    out.add(py);
                }
            }
        }
        float[] o = new float[out.size()];
        for (int i = 0; i < o.length; i++) o[i] = out.get(i);
        return o;
    }

    /**
     * A note's arrow, like a drafting leader: from the middle of the note's side a short level
     * shoulder, then straight to the tip, ending in an open arrow head.
     * {fromX, fromY, kneeX, kneeY, tipX, tipY, head1X, head1Y, head2X, head2Y};
     * null when there's no arrow (or the tip is inside the note).
     */
    static float[] leader(Marks.Stamp s) {
        if (Float.isNaN(s.lx)) return null;
        RectF r = s.rect;
        if (r.contains(s.lx, s.ly)) return null;
        boolean left = s.lx < r.centerX();
        float dir = left ? -1 : 1;
        float fx = left ? r.left : r.right, fy = r.centerY();
        float out = (s.lx - fx) * dir; // how far the tip is past that side
        float sh = Math.min(r.height() * 1.4f, Math.max(r.height() * 0.6f, out * 0.45f));
        float kx = fx + dir * sh, ky = fy;
        float dx = s.lx - kx, dy = s.ly - ky, l = (float) Math.hypot(dx, dy);
        if (l < 0.01f) {
            // the tip is on the shoulder: just a level arrow
            kx = fx;
            dx = s.lx - kx;
            dy = s.ly - ky;
            l = (float) Math.hypot(dx, dy);
            if (l < 0.01f) return null;
        }
        float ux = dx / l, uy = dy / l, hl = Math.min(l * 0.4f, r.height() * 0.55f), hw = hl * 0.55f;
        float bx = s.lx - ux * hl, by = s.ly - uy * hl;
        return new float[]{fx, fy, kx, ky, s.lx, s.ly, bx - uy * hw, by + ux * hw, bx + uy * hw, by - ux * hw};
    }

    // ---- flexible ducts: always a smooth curve, corrugated ----

    /**
     * The centre line of a flexible duct as many points: a smooth curve through its points
     * (and for just two points a gentle S, so it never looks like a rigid straight duct).
     */
    static float[] flexCentre(Marks.Run r) {
        int pn = r.points();
        java.util.ArrayList<Float> out = new java.util.ArrayList<>();
        float step = Math.max(0.3f, r.w * 0.08f);
        boolean tA = !Float.isNaN(r.t0), tB = !Float.isNaN(r.t1);
        if (pn == 2 && (tA || tB)) {
            // a Bezier that leaves a rigid duct's end straight on, then bends to where it goes
            float ax = r.pts[0], ay = r.pts[1], bx = r.pts[2], by = r.pts[3];
            float len = (float) Math.hypot(bx - ax, by - ay);
            if (len == 0) return new float[]{ax, ay, bx, by};
            float cdx = (bx - ax) / len, cdy = (by - ay) / len;
            float d0x = tA ? (float) Math.cos(Math.toRadians(r.t0)) : cdx, d0y = tA ? (float) Math.sin(Math.toRadians(r.t0)) : cdy;
            float d1x = tB ? (float) Math.cos(Math.toRadians(r.t1)) : cdx, d1y = tB ? (float) Math.sin(Math.toRadians(r.t1)) : cdy;
            float k = len * 0.5f;
            float p1x = ax + d0x * k, p1y = ay + d0y * k, p2x = bx - d1x * k, p2y = by - d1y * k;
            int steps = Math.max(24, Math.min(400, (int) (len * 1.4f / step)));
            for (int i = 0; i <= steps; i++) {
                float t = i / (float) steps, u = 1 - t;
                out.add(u * u * u * ax + 3 * u * u * t * p1x + 3 * u * t * t * p2x + t * t * t * bx);
                out.add(u * u * u * ay + 3 * u * u * t * p1y + 3 * u * t * t * p2y + t * t * t * by);
            }
        } else if (pn == 2) {
            float ax = r.pts[0], ay = r.pts[1], bx = r.pts[2], by = r.pts[3];
            float dx = bx - ax, dy = by - ay, len = (float) Math.hypot(dx, dy);
            if (len == 0) return new float[]{ax, ay, bx, by};
            float nx = -dy / len, ny = dx / len;
            float amp = Math.min(len * 0.09f, r.flexBow());
            int steps = Math.max(24, Math.min(400, (int) (len / step)));
            for (int i = 0; i <= steps; i++) {
                float t = i / (float) steps;
                // eased so both ends leave straight, the middle swings gently
                float o = amp * (float) Math.sin(2 * Math.PI * t) * (float) Math.sin(Math.PI * t);
                out.add(ax + dx * t + nx * o);
                out.add(ay + dy * t + ny * o);
            }
        } else {
            // Catmull-Rom through every point; a phantom point before / after steers the ends
            float[] q = new float[(pn + 2) * 2];
            System.arraycopy(r.pts, 0, q, 2, pn * 2);
            float l0 = (float) Math.hypot(r.pts[2] - r.pts[0], r.pts[3] - r.pts[1]);
            float l1 = (float) Math.hypot(r.pts[pn * 2 - 2] - r.pts[pn * 2 - 4], r.pts[pn * 2 - 1] - r.pts[pn * 2 - 3]);
            if (tA) {
                q[0] = r.pts[0] - (float) Math.cos(Math.toRadians(r.t0)) * l0;
                q[1] = r.pts[1] - (float) Math.sin(Math.toRadians(r.t0)) * l0;
            } else {
                q[0] = r.pts[0];
                q[1] = r.pts[1];
            }
            int e = (pn + 1) * 2;
            if (tB) {
                q[e] = r.pts[pn * 2 - 2] + (float) Math.cos(Math.toRadians(r.t1)) * l1;
                q[e + 1] = r.pts[pn * 2 - 1] + (float) Math.sin(Math.toRadians(r.t1)) * l1;
            } else {
                q[e] = r.pts[pn * 2 - 2];
                q[e + 1] = r.pts[pn * 2 - 1];
            }
            for (int s = 1; s < pn; s++) {
                float x0 = q[(s - 1) * 2], y0 = q[(s - 1) * 2 + 1], x1 = q[s * 2], y1 = q[s * 2 + 1];
                float x2 = q[(s + 1) * 2], y2 = q[(s + 1) * 2 + 1], x3 = q[(s + 2) * 2], y3 = q[(s + 2) * 2 + 1];
                float seg = (float) Math.hypot(x2 - x1, y2 - y1);
                int steps = Math.max(10, Math.min(300, (int) (seg / step)));
                for (int k = s == 1 ? 0 : 1; k <= steps; k++) {
                    float t = k / (float) steps, t2 = t * t, t3 = t2 * t;
                    out.add(0.5f * (2 * x1 + (-x0 + x2) * t + (2 * x0 - 5 * x1 + 4 * x2 - x3) * t2 + (-x0 + 3 * x1 - 3 * x2 + x3) * t3));
                    out.add(0.5f * (2 * y1 + (-y0 + y2) * t + (2 * y0 - 5 * y1 + 4 * y2 - y3) * t2 + (-y0 + 3 * y1 - 3 * y2 + y3) * t3));
                }
            }
        }
        float[] o = new float[out.size()];
        for (int i = 0; i < o.length; i++) o[i] = out.get(i);
        return o;
    }

    /**
     * A flexible duct's drawing: [0] its outline (one side, then the other back), [1] side A,
     * [2] side B, then one 4-float line across for each corrugation.
     */
    static java.util.List<float[]> flexGeometry(Marks.Run r) {
        float[] c = flexCentre(r);
        int m = c.length / 2;
        float[] a = new float[c.length], b = new float[c.length];
        float pitch = Math.max(0.3f, r.w * 0.32f), half = r.w / 2;
        java.util.ArrayList<float[]> out = new java.util.ArrayList<>();
        java.util.ArrayList<float[]> ribs = new java.util.ArrayList<>();
        float along = 0, nextRib = pitch * 0.5f;
        for (int i = 0; i < m; i++) {
            int p = Math.max(0, i - 2), q = Math.min(m - 1, i + 2);
            float tx = c[q * 2] - c[p * 2], ty = c[q * 2 + 1] - c[p * 2 + 1];
            float tl = (float) Math.hypot(tx, ty);
            float nx = tl == 0 ? 0 : -ty / tl, ny = tl == 0 ? 1 : tx / tl;
            if (i > 0) along += (float) Math.hypot(c[i * 2] - c[i * 2 - 2], c[i * 2 + 1] - c[i * 2 - 1]);
            // smooth sides; the corrugations are the lines across
            float wob = half;
            a[i * 2] = c[i * 2] + nx * wob;
            a[i * 2 + 1] = c[i * 2 + 1] + ny * wob;
            b[i * 2] = c[i * 2] - nx * wob;
            b[i * 2 + 1] = c[i * 2 + 1] - ny * wob;
            if (along >= nextRib && i > 0 && i < m - 1) {
                ribs.add(new float[]{a[i * 2], a[i * 2 + 1], b[i * 2], b[i * 2 + 1]});
                nextRib += pitch;
            }
        }
        float[] outline = new float[c.length * 2];
        System.arraycopy(a, 0, outline, 0, a.length);
        for (int i = 0; i < m; i++) {
            outline[a.length + i * 2] = b[(m - 1 - i) * 2];
            outline[a.length + i * 2 + 1] = b[(m - 1 - i) * 2 + 1];
        }
        out.add(outline);
        out.add(a);
        out.add(b);
        // no corrugations inside the end collars
        float keep = r.w * 0.5f;
        for (float[] rb : ribs) {
            float mx = (rb[0] + rb[2]) / 2, my = (rb[1] + rb[3]) / 2;
            if (Math.hypot(mx - c[0], my - c[1]) < keep) continue;
            if (Math.hypot(mx - c[c.length - 2], my - c[c.length - 1]) < keep) continue;
            out.add(rb);
        }
        return out;
    }

    /**
     * The two end collars of a flexible duct: {4 corners..., clamp from, clamp to} each — a short
     * straight sleeve a touch wider than the flexible, square to its end, where it joins the duct
     * at one end and the diffuser's neck at the other.
     */
    static java.util.List<float[]> flexCollars(Marks.Run r) {
        float[] c = flexCentre(r);
        java.util.ArrayList<float[]> out = new java.util.ArrayList<>();
        int m = c.length / 2;
        if (m < 2) return out;
        float len = r.w * 0.45f, half = r.w * 0.56f;
        for (int e = 0; e < 2; e++) {
            int i = e == 0 ? 0 : m - 1;
            // inward along the curve: a few samples in, for a steady direction
            int j = e == 0 ? Math.min(m - 1, 3) : Math.max(0, m - 4);
            float ex = c[i * 2], ey = c[i * 2 + 1];
            float dx = c[j * 2] - ex, dy = c[j * 2 + 1] - ey, dl = (float) Math.hypot(dx, dy);
            if (dl == 0) continue;
            dx /= dl;
            dy /= dl;
            float nx = -dy, ny = dx;
            float fx = ex + dx * len, fy = ey + dy * len;
            float kx = ex + dx * len * 0.62f, ky = ey + dy * len * 0.62f;
            out.add(new float[]{ex + nx * half, ey + ny * half, fx + nx * half, fy + ny * half,
                    fx - nx * half, fy - ny * half, ex - nx * half, ey - ny * half,
                    kx + nx * half * 1.12f, ky + ny * half * 1.12f, kx - nx * half * 1.12f, ky - ny * half * 1.12f});
        }
        return out;
    }

    private static void drawFlex(Canvas c, Marks.Run r, int color) {
        java.util.List<float[]> g = flexGeometry(r);
        float[] ol = g.get(0);
        Path body = new Path();
        body.moveTo(ol[0], ol[1]);
        for (int i = 2; i + 1 < ol.length; i += 2) body.lineTo(ol[i], ol[i + 1]);
        body.close();
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor((color & 0x00FFFFFF) | 0x2A000000);
        c.drawPath(body, fill);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(color);
        float lw = Math.max(r.w * 0.07f, r.th * 0.09f);
        p.setStrokeWidth(lw);
        for (int s = 1; s <= 2; s++) {
            float[] e = g.get(s);
            Path side = new Path();
            side.moveTo(e[0], e[1]);
            for (int i = 2; i + 1 < e.length; i += 2) side.lineTo(e[i], e[i + 1]);
            c.drawPath(side, p);
        }
        // a proper connection at both ends: a short rigid collar with its clamp band
        Paint cf = new Paint(Paint.ANTI_ALIAS_FLAG);
        cf.setColor(0xFFFFFFFF);
        Paint ct = new Paint(Paint.ANTI_ALIAS_FLAG);
        ct.setColor((color & 0x00FFFFFF) | 0x55000000);
        Paint cl = new Paint(p);
        cl.setPathEffect(null);
        for (float[] col : flexCollars(r)) {
            Path cp = new Path();
            cp.moveTo(col[0], col[1]);
            cp.lineTo(col[2], col[3]);
            cp.lineTo(col[4], col[5]);
            cp.lineTo(col[6], col[7]);
            cp.close();
            c.drawPath(cp, cf);
            c.drawPath(cp, ct);
            c.drawPath(cp, cl);
            c.drawLine(col[8], col[9], col[10], col[11], cl); // the clamp
        }
        p.setStrokeWidth(lw * 0.6f);
        p.setColor((color & 0x00FFFFFF) | 0xAA000000);
        for (int i = 3; i < g.size(); i++) {
            float[] l = g.get(i);
            c.drawLine(l[0], l[1], l[2], l[3], p);
        }
    }

    /** Points along an elbow's centre line (or at radius rr), for drawing and saving. */
    static float[] arcPts(Marks.Fit f, float rr) {
        int n = Math.max(6, (int) Math.ceil(Math.abs(f.sw) / 6f));
        float[] o = new float[(n + 1) * 2];
        for (int i = 0; i <= n; i++) {
            double a = Math.toRadians(f.a1 + f.sw * i / n);
            o[2 * i] = f.cx + (float) (Math.cos(a) * rr);
            o[2 * i + 1] = f.cy + (float) (Math.sin(a) * rr);
        }
        return o;
    }

    /**
     * The two ends of an elbow, where it meets its pipes: for a pipe a solid socket band standing
     * a little proud of the pipe each side, for a duct a flange line across. Each {x0,y0 .. x3,y3}.
     */
    static java.util.List<float[]> elbowEnds(Marks.Fit f) {
        java.util.ArrayList<float[]> out = new java.util.ArrayList<>();
        boolean pipe = f.kind == Marks.Run.PIPE;
        float proud = pipe ? f.w * 0.28f : f.w * 0.08f;
        float band = pipe ? Math.max(f.w * 0.45f, 0.4f) : Math.max(f.w * 0.06f, 0.25f);
        float ri = Math.max(0.01f, f.r - f.w / 2 - proud), ro = f.r + f.w / 2 + proud;
        float dA = (float) Math.toDegrees(band / Math.max(f.r, 0.01f)) * Math.signum(f.sw == 0 ? 1 : f.sw);
        for (int e = 0; e < 2; e++) {
            double a0 = Math.toRadians(e == 0 ? f.a1 : f.a1 + f.sw);
            double a1 = Math.toRadians(e == 0 ? f.a1 + dA : f.a1 + f.sw - dA);
            out.add(new float[]{
                    f.cx + (float) (Math.cos(a0) * ri), f.cy + (float) (Math.sin(a0) * ri),
                    f.cx + (float) (Math.cos(a0) * ro), f.cy + (float) (Math.sin(a0) * ro),
                    f.cx + (float) (Math.cos(a1) * ro), f.cy + (float) (Math.sin(a1) * ro),
                    f.cx + (float) (Math.cos(a1) * ri), f.cy + (float) (Math.sin(a1) * ri)});
        }
        return out;
    }

    /** The outline of a duct elbow: outer bend, then the inner bend back. */
    static float[] ductElbowOutline(Marks.Fit f) {
        float[] out = arcPts(f, f.r + f.w / 2), in = arcPts(f, Math.max(0.01f, f.r - f.w / 2));
        float[] o = new float[out.length + in.length];
        System.arraycopy(out, 0, o, 0, out.length);
        for (int i = 0; i < in.length; i += 2) {
            o[out.length + i] = in[in.length - 2 - i];
            o[out.length + i + 1] = in[in.length - 1 - i];
        }
        return o;
    }

    /**
     * A reducer: a tapered piece centred on (cx, cy), r long, along a1 (from the big end to
     * the small end); w is the big end's width, mw the small end's.
     */
    static float[] reducerOutline(Marks.Fit f) {
        double a = Math.toRadians(f.a1);
        float dx = (float) Math.cos(a), dy = (float) Math.sin(a), nx = -dy, ny = dx;
        float h = f.r / 2, bw = f.w / 2, sw = f.mw / 2;
        float ax = f.cx - dx * h, ay = f.cy - dy * h, bx = f.cx + dx * h, by = f.cy + dy * h;
        return new float[]{ax + nx * bw, ay + ny * bw, bx + nx * sw, by + ny * sw,
                bx - nx * sw, by - ny * sw, ax - nx * bw, ay - ny * bw};
    }

    /** The plan width (mm) in a size like "600x400", "Ø250", "Ø50" or 1-1/4"; 0 if none. */
    static float sizeMm(String s) {
        if (s == null) return 0;
        s = s.trim();
        java.util.regex.Matcher m;
        if (s.contains("\"")) {
            m = java.util.regex.Pattern.compile("(?:(\\d+)[- ])?(\\d+)(?:/(\\d+))?").matcher(s);
            if (!m.find()) return 0;
            float v;
            if (m.group(3) != null) {
                v = Float.parseFloat(m.group(2)) / Float.parseFloat(m.group(3));
                if (m.group(1) != null) v += Float.parseFloat(m.group(1));
            } else {
                v = Float.parseFloat(m.group(2));
            }
            return v * 25.4f;
        }
        m = java.util.regex.Pattern.compile("(\\d+(?:\\.\\d+)?)").matcher(s);
        return m.find() ? Float.parseFloat(m.group(1)) : 0;
    }

    /**
     * A pipe tee's outline: a piece of the main (as wide as it) with the branch's stub (as wide as
     * the branch) coming off the side at the branch's angle. 8 corners, x, y.
     */
    static float[] teeOutline(Marks.Fit f) {
        double b = Math.toRadians(f.a1), m = Math.toRadians(f.sw);
        float bx = (float) Math.cos(b), by = (float) Math.sin(b);
        float mx = (float) Math.cos(m), my = (float) Math.sin(m);
        float mw = f.mw > 0 ? f.mw : f.w;
        float hm = mw / 2, hb = f.w / 2;
        // the side of the main the branch leaves from
        float nx = -my, ny = mx;
        if (nx * bx + ny * by < 0) {
            nx = -nx;
            ny = -ny;
        }
        float sin = Math.max(0.2f, Math.abs(nx * bx + ny * by));
        float hl = hb / sin + Math.max(hb, hm) * 0.8f; // half the main piece's length
        float wall = hm / sin, stub = wall + Math.max(f.w * 0.9f, hm * 0.6f);
        // the branch's two edges where they meet the near wall and at the stub's end
        float pbx = -by, pby = bx; // across the branch
        float s1 = pbx * mx + pby * my >= 0 ? 1 : -1; // which edge is "ahead" along the main
        float[] o = new float[16];
        int k = 0;
        // far wall, back to front
        o[k++] = f.cx - mx * hl - nx * hm; o[k++] = f.cy - my * hl - ny * hm;
        o[k++] = f.cx + mx * hl - nx * hm; o[k++] = f.cy + my * hl - ny * hm;
        // near wall, front end
        o[k++] = f.cx + mx * hl + nx * hm; o[k++] = f.cy + my * hl + ny * hm;
        // front edge of the branch: meets the wall, then out to the stub's end
        float fx = f.cx + pbx * s1 * hb, fy = f.cy + pby * s1 * hb;
        float tW = wallHit(fx, fy, bx, by, f.cx + nx * hm, f.cy + ny * hm, nx, ny);
        o[k++] = fx + bx * tW; o[k++] = fy + by * tW;
        o[k++] = fx + bx * stub; o[k++] = fy + by * stub;
        float gx = f.cx - pbx * s1 * hb, gy = f.cy - pby * s1 * hb;
        o[k++] = gx + bx * stub; o[k++] = gy + by * stub;
        float tG = wallHit(gx, gy, bx, by, f.cx + nx * hm, f.cy + ny * hm, nx, ny);
        o[k++] = gx + bx * tG; o[k++] = gy + by * tG;
        // near wall, back end
        o[k++] = f.cx - mx * hl + nx * hm; o[k++] = f.cy - my * hl + ny * hm;
        return o;
    }

    private static Path poly(float[] q) {
        Path p = new Path();
        p.moveTo(q[0], q[1]);
        for (int i = 2; i + 1 < q.length; i += 2) p.lineTo(q[i], q[i + 1]);
        p.close();
        return p;
    }

    /** Where two lines (point p, direction d) cross: {x, y}. */
    private static float[] cross2(float p1x, float p1y, float d1x, float d1y, float p2x, float p2y, float d2x, float d2y) {
        float den = d1x * d2y - d1y * d2x;
        if (Math.abs(den) < 1e-5f) return new float[]{p1x, p1y};
        float t = ((p2x - p1x) * d2y - (p2y - p1y) * d2x) / den;
        return new float[]{p1x + d1x * t, p1y + d1y * t};
    }

    /** Tee / cross frame: {bx, by, mx, my, nx, ny, pbx, pby, hm, hb, sin, bt, leg} (n: main's side the branch is on). */
    private static float[] fitFrame(Marks.Fit f) {
        double b = Math.toRadians(f.a1), m = Math.toRadians(f.sw);
        float bx = (float) Math.cos(b), by = (float) Math.sin(b);
        float mx = (float) Math.cos(m), my = (float) Math.sin(m);
        float nx = -my, ny = mx;
        if (nx * bx + ny * by < 0) {
            nx = -nx;
            ny = -ny;
        }
        float hm = (f.mw > 0 ? f.mw : f.w) / 2, hb = f.w / 2;
        float sin = Math.max(0.2f, Math.abs(nx * bx + ny * by));
        boolean duct = f.kind == Marks.Run.DUCT;
        float big = Math.max(hm, hb) * 2;
        float bt = duct ? big * 0.1f : big * 0.32f;   // socket block thickness
        float leg = duct ? big * 0.3f : big * 0.75f;   // how far each block runs along the pipe
        return new float[]{bx, by, mx, my, nx, ny, -by, bx, hm, hb, sin, bt, leg};
    }

    /** One L block at the corner where main wall sm (+1 branch side) meets branch wall sb. */
    private static float[] lBlock(Marks.Fit f, float[] F, int sm, int sb) {
        float bx = F[0], by = F[1], mx = F[2], my = F[3], nx = F[4], ny = F[5], px = F[6], py = F[7];
        float hm = F[8], hb = F[9], bt = F[11], leg = F[12];
        // this corner's branch runs off this main wall: its direction from the main
        float bdx = sm * bx, bdy = sm * by;
        if ((bdx * nx + bdy * ny) * sm < 0) {
            bdx = -bdx;
            bdy = -bdy;
        }
        float wx = f.cx + sm * nx * hm, wy = f.cy + sm * ny * hm;          // on the main wall
        float ex = f.cx + sb * px * hb, ey = f.cy + sb * py * hb;          // on the branch wall
        float[] k = cross2(wx, wy, mx, my, ex, ey, bx, by);
        // along the main, away from the branch
        float s = Math.signum((sb * px) * mx + (sb * py) * my);
        if (s == 0) s = 1;
        float omx = sm * nx * bt, omy = sm * ny * bt, obx = sb * px * bt, oby = sb * py * bt;
        float[] ko = cross2(k[0] + omx, k[1] + omy, mx, my, k[0] + obx, k[1] + oby, bx, by);
        float ax = k[0] + mx * s * leg, ay = k[1] + my * s * leg;
        float cx2 = k[0] + bdx * leg, cy2 = k[1] + bdy * leg;
        return new float[]{k[0], k[1], ax, ay, ax + omx, ay + omy, ko[0], ko[1], cx2 + obx, cy2 + oby, cx2, cy2};
    }

    /** The solid blocks of a tee (far bar + 2 L's) or a cross (4 L's). */
    static java.util.List<float[]> fitBlocks(Marks.Fit f) {
        float[] F = fitFrame(f);
        java.util.ArrayList<float[]> out = new java.util.ArrayList<>();
        out.add(lBlock(f, F, 1, 1));
        out.add(lBlock(f, F, 1, -1));
        if (f.type == Marks.Fit.CROSS) {
            out.add(lBlock(f, F, -1, 1));
            out.add(lBlock(f, F, -1, -1));
        } else {
            float mx = F[2], my = F[3], nx = F[4], ny = F[5], hm = F[8], hb = F[9], sin = F[10], bt = F[11], leg = F[12];
            float hl = hb / sin + leg;
            float wx = f.cx - nx * hm, wy = f.cy - ny * hm;
            out.add(new float[]{wx - mx * hl, wy - my * hl, wx + mx * hl, wy + my * hl,
                    wx + mx * hl - nx * bt, wy + my * hl - ny * bt, wx - mx * hl - nx * bt, wy - my * hl - ny * bt});
        }
        return out;
    }

    /** What a tee / cross clears inside it (so the pipes' lines don't cross the joint). */
    static java.util.List<float[]> fitClear(Marks.Fit f) {
        float[] F = fitFrame(f);
        float bx = F[0], by = F[1], mx = F[2], my = F[3], nx = F[4], ny = F[5], px = F[6], py = F[7];
        float hm = F[8], hb = F[9], sin = F[10], bt = F[11], leg = F[12];
        float g = bt * 0.45f; // a little past the walls, under the blocks
        float hl = hb / sin + leg, reach = hm / sin + leg;
        float back = f.type == Marks.Fit.CROSS ? reach : 0;
        java.util.ArrayList<float[]> out = new java.util.ArrayList<>();
        float am = hm + g, ab = hb + g;
        out.add(new float[]{f.cx - mx * hl - nx * am, f.cy - my * hl - ny * am, f.cx + mx * hl - nx * am, f.cy + my * hl - ny * am,
                f.cx + mx * hl + nx * am, f.cy + my * hl + ny * am, f.cx - mx * hl + nx * am, f.cy - my * hl + ny * am});
        float sx = f.cx - bx * back, sy = f.cy - by * back, tx = f.cx + bx * reach, ty = f.cy + by * reach;
        out.add(new float[]{sx - px * ab, sy - py * ab, tx - px * ab, ty - py * ab,
                tx + px * ab, ty + py * ab, sx + px * ab, sy + py * ab});
        return out;
    }

    /** A tee's heavy wall lines, from its outline: the far wall, and the two L's beside the branch. */
    static float[][] teeWalls(float[] o) {
        return new float[][]{
                {o[0], o[1], o[2], o[3]},                       // far wall
                {o[4], o[5], o[6], o[7], o[8], o[9]},           // near wall (front) turning up the branch
                {o[14], o[15], o[12], o[13], o[10], o[11]}};    // near wall (back) turning up the branch
    }

    /** How far along (dx, dy) from (px, py) the line through (wx, wy) with normal (nx, ny) is. */
    private static float wallHit(float px, float py, float dx, float dy, float wx, float wy, float nx, float ny) {
        float den = dx * nx + dy * ny;
        if (Math.abs(den) < 1e-4f) return 0;
        return ((wx - px) * nx + (wy - py) * ny) / den;
    }

    /** How far from the main's centre line a take-off shoe's outer end is, along the branch. */
    static float shoeReach(Marks.Fit f) {
        return shoeBase(f) + shoeLen(f);
    }

    private static float shoeLen(Marks.Fit f) {
        return Math.max(f.w * 0.6f, f.mw * 0.15f);
    }

    /** Along the branch, from the main's centre line to its side wall. */
    private static float shoeBase(Marks.Fit f) {
        double b = Math.toRadians(f.a1), m = Math.toRadians(f.sw);
        float sin = (float) Math.abs(Math.sin(b - m));
        return f.mw / 2 / Math.max(0.2f, sin);
    }

    /**
     * A duct take-off shoe: its base sits along the main duct's side wall, flared on the
     * upstream side; its outer end is square to the branch and as wide as it.
     * Returns 4 corners {x, y, ...}: downstream base, upstream base, upstream outer, downstream outer.
     */
    static float[] shoeOutline(Marks.Fit f) {
        double b = Math.toRadians(f.a1), m = Math.toRadians(f.sw);
        float bx = (float) Math.cos(b), by = (float) Math.sin(b);
        float mx = (float) Math.cos(m), my = (float) Math.sin(m);
        // main direction pointing upstream (away from where the branch leans)
        if (bx * mx + by * my > 0) {
            mx = -mx;
            my = -my;
        }
        if (f.flip) {
            mx = -mx;
            my = -my;
        }
        float sin = Math.max(0.2f, Math.abs(bx * my - by * mx));
        float half = f.w / 2, flare = f.w * 0.5f;
        float base = shoeBase(f), len = shoeLen(f);
        // where the branch centre line meets the side wall, and the shoe's outer end
        float ex = f.cx + bx * base, ey = f.cy + by * base;
        float ox = ex + bx * len, oy = ey + by * len;
        // along the wall, the branch is half / sin wide each way; flare upstream
        float along = half / sin;
        // across the branch, the side that faces upstream
        float nx = -by, ny = bx;
        float s = nx * mx + ny * my >= 0 ? 1 : -1;
        return new float[]{
                ex - mx * along, ey - my * along,
                ex + mx * (along + flare), ey + my * (along + flare),
                ox + nx * s * half, oy + ny * s * half,
                ox - nx * s * half, oy - ny * s * half};
    }

    static void drawFit(Canvas c, Marks.Fit f) {
        int color = f.color();
        if (f.type == Marks.Fit.TEE || f.type == Marks.Fit.CROSS) {
            // Like the hand sketch: the inside cleared, then solid socket blocks on the walls —
            // a tee: a bar on the far wall and an L each side of the branch; a cross: four L's.
            Paint wf = new Paint(Paint.ANTI_ALIAS_FLAG);
            wf.setColor(0xFFFFFFFF);
            for (float[] q : fitClear(f)) c.drawPath(poly(q), wf);
            // then the same light tint the pipes / ducts have, so it reads as one with them
            wf.setColor((color & 0x00FFFFFF) | (f.kind == Marks.Run.DUCT ? 0x33000000 : 0x26000000));
            for (float[] q : fitClear(f)) c.drawPath(poly(q), wf);
            Paint e = new Paint(Paint.ANTI_ALIAS_FLAG);
            e.setColor(color);
            for (float[] q : fitBlocks(f)) c.drawPath(poly(q), e);
            return;
        }
        if (f.type == Marks.Fit.TAKEOFF || f.type == Marks.Fit.REDUCER) {
            float[] o = f.type == Marks.Fit.REDUCER ? reducerOutline(f) : shoeOutline(f);
            Path s = new Path();
            s.moveTo(o[0], o[1]);
            for (int i = 2; i < o.length; i += 2) s.lineTo(o[i], o[i + 1]);
            s.close();
            Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
            fill.setColor((color & 0x00FFFFFF) | 0x55000000);
            c.drawPath(s, fill);
            Paint e = new Paint(Paint.ANTI_ALIAS_FLAG);
            e.setStyle(Paint.Style.STROKE);
            e.setStrokeJoin(Paint.Join.ROUND);
            e.setColor(color);
            e.setStrokeWidth(Math.max(f.w * 0.1f, f.th * 0.12f));
            c.drawPath(s, e);
            return;
        }
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setColor(color);
        if (f.kind == Marks.Run.DUCT || f.kind == Marks.Run.PIPE) {
            float[] o = ductElbowOutline(f);
            Path body = new Path();
            body.moveTo(o[0], o[1]);
            for (int i = 2; i < o.length; i += 2) body.lineTo(o[i], o[i + 1]);
            body.close();
            Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
            fill.setColor((color & 0x00FFFFFF) | (f.kind == Marks.Run.PIPE ? 0x26000000 : 0x33000000));
            c.drawPath(body, fill);
            p.setStrokeWidth(f.kind == Marks.Run.PIPE ? Math.max(f.w * 0.14f, f.th * 0.06f) : Math.max(f.w * 0.1f, f.th * 0.12f));
            // only the two curved sides: the ends join the ducts
            float[] out = arcPts(f, f.r + f.w / 2), in = arcPts(f, Math.max(0.01f, f.r - f.w / 2));
            for (float[] a : new float[][]{out, in}) {
                Path e = new Path();
                e.moveTo(a[0], a[1]);
                for (int i = 2; i < a.length; i += 2) e.lineTo(a[i], a[i + 1]);
                c.drawPath(e, p);
            }
            // its two ends, so it reads as a fitting, not as the pipe going on
            Paint sock = new Paint(Paint.ANTI_ALIAS_FLAG);
            sock.setColor(color);
            for (float[] q : elbowEnds(f)) c.drawPath(poly(q), sock);
        } else {
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(f.w);
            if (PIPE_DASH[f.clampSys()]) {
                p.setPathEffect(new DashPathEffect(new float[]{f.w * 4f, f.w * 2.5f}, 0));
            }
            c.drawArc(f.cx - f.r, f.cy - f.r, f.cx + f.r, f.cy + f.r, f.a1, f.sw, false, p);
        }
    }

    /** Where a run's label goes: {centre x, centre y, angle (radians), width, height}. */
    static float[] runLabelPos(Marks.Run r, int num) {
        if (r.points() < 2) return null;
        int best = 1;
        float bestL = -1;
        for (int i = 1; i < r.points(); i++) {
            float l = (float) Math.hypot(r.pts[2 * i] - r.pts[2 * i - 2], r.pts[2 * i + 1] - r.pts[2 * i - 1]);
            if (l > bestL) {
                bestL = l;
                best = i;
            }
        }
        float ax = r.pts[2 * best - 2], ay = r.pts[2 * best - 1], bx = r.pts[2 * best], by = r.pts[2 * best + 1];
        float ang = (float) Math.atan2(by - ay, bx - ax);
        // Keep the words readable: never upside down.
        if (ang > Math.PI / 2 + 0.01) ang -= (float) Math.PI;
        else if (ang < -Math.PI / 2 - 0.01) ang += (float) Math.PI;
        float[] sz = labelSize(r.label(), r.th, num);
        float off = (r.kind == Marks.Run.DUCT ? r.w / 2 : r.w / 2) + sz[1] / 2 + r.th * 0.15f;
        // "Above" the line in the label's own direction.
        float nx = (float) Math.sin(ang), ny = (float) -Math.cos(ang);
        float cx = (ax + bx) / 2 + nx * off, cy = (ay + by) / 2 + ny * off;
        return new float[]{cx, cy, ang, sz[0], sz[1]};
    }

    // =====================================================================================
    // Labels (text with a white halo, plus a numbered bubble when there is a note)
    // =====================================================================================

    private static TextPaint labelPaint(float th) {
        TextPaint t = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextSize(th);
        return t;
    }

    /** Width and height of a label, in the same units as th. */
    static float[] labelSize(String text, float th, int num) {
        float w = text.isEmpty() ? 0 : measure(labelPaint(th), text);
        float h = th * 1.35f;
        if (num > 0) {
            float bd = th * 1.3f;
            w += (text.isEmpty() ? 0 : th * 0.35f) + bd;
            h = Math.max(h, bd);
        }
        return new float[]{Math.max(w, th * 0.5f) + th * 0.3f, h};
    }

    /** Draws a label centred on (0, 0). */
    static void drawLabel(Canvas c, String text, int color, float th, int num) {
        float[] sz = labelSize(text, th, num);
        float x = -sz[0] / 2 + th * 0.15f;
        if (!text.isEmpty()) {
            TextPaint t = labelPaint(th);
            float base = th * 0.36f;
            t.setStyle(Paint.Style.STROKE);
            t.setStrokeWidth(th * 0.28f);
            t.setStrokeJoin(Paint.Join.ROUND);
            t.setColor(0xF2FFFFFF);
            crispText(c, text, x, base, t);
            t.setStyle(Paint.Style.FILL);
            t.setColor(color);
            crispText(c, text, x, base, t);
            x += measure(t, text) + th * 0.35f;
        }
        if (num > 0) {
            float rr = th * 0.65f, cx = x + rr;
            Paint b = new Paint(Paint.ANTI_ALIAS_FLAG);
            b.setColor(0xFFFFFFFF);
            c.drawCircle(cx, 0, rr, b);
            b.setStyle(Paint.Style.STROKE);
            b.setStrokeWidth(th * 0.12f);
            b.setColor(color);
            c.drawCircle(cx, 0, rr, b);
            Paint n = new Paint(Paint.ANTI_ALIAS_FLAG);
            n.setTypeface(Typeface.DEFAULT_BOLD);
            n.setTextAlign(Paint.Align.CENTER);
            n.setColor(color);
            String s = String.valueOf(num);
            n.setTextSize(th * (s.length() > 2 ? 0.6f : 0.8f));
            crispText(c, s, cx, n.getTextSize() * 0.36f, n);
        }
    }

    /** The text written under a fixture or piece of equipment: its tag, or else its name. */
    static String symLabel(Marks.Stamp s) {
        StringBuilder sb = new StringBuilder();
        if (!s.tag.trim().isEmpty()) sb.append(s.tag.trim());
        else sb.append(SYM_SHORT[Math.max(0, Math.min(SYM_SHORT.length - 1, s.sym))]);
        if (!s.size.trim().isEmpty()) {
            if (sb.length() > 0) sb.append("  ");
            sb.append(s.size.trim());
        }
        return sb.toString();
    }

    /** Draws a placed fixture/equipment: the symbol and, under it, its tag, size and number. */
    static void drawSym(Canvas c, Marks.Stamp s, int num) {
        drawSymbol(c, s.sym, s.rect, s.color, s.flow == 1);
        String lab = symLabel(s);
        if (lab.isEmpty() && num == 0) return;
        float[] sz = labelSize(lab, s.th, num);
        c.save();
        // the canvas is turned with the item: turn back, so the name reads level under it
        if (s.rot != 0) c.rotate(-s.rot, s.rect.centerX(), s.rect.centerY());
        c.translate(s.rect.centerX(), s.rect.centerY() + turnedHalfHeight(s) + s.th * 0.15f + sz[1] / 2);
        drawLabel(c, lab, s.color, s.th, num);
        c.restore();
    }

    /** Half the height the item takes up on the page once turned. */
    static float turnedHalfHeight(Marks.Stamp s) {
        double a = Math.toRadians(s.rot);
        return (float) (Math.abs(s.rect.width() / 2 * Math.sin(a)) + Math.abs(s.rect.height() / 2 * Math.cos(a)));
    }

    /** A label drawn into a picture (for saving into a PDF), k pixels per page unit. */
    static Bitmap labelBitmap(String text, int color, float th, int num, float[] sz) {
        float k = Math.min(8f, Math.max(2f, 64f / th));
        int w = Math.max(1, (int) Math.ceil(sz[0] * k)), h = Math.max(1, (int) Math.ceil(sz[1] * k));
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.scale(k, k);
        c.translate(sz[0] / 2, sz[1] / 2);
        drawLabel(c, text, color, th, num);
        return b;
    }

    /** A symbol drawn into a picture (for saving into a PDF). */
    static Bitmap symbolBitmap(Marks.Stamp s) {
        float w = s.rect.width(), h = s.rect.height();
        float k = Math.min(6f, 900f / Math.max(w, h));
        int bw = Math.max(1, (int) Math.ceil(w * k)), bh = Math.max(1, (int) Math.ceil(h * k));
        Bitmap b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        drawSymbol(c, s.sym, new RectF(0, 0, bw, bh), s.color, s.flow == 1);
        return b;
    }

    // =====================================================================================
    // "Site notes" schedule pages (A4, drawn as pictures so any language shows correctly)
    // =====================================================================================

    static String describe(Marks.Item it) {
        if (it instanceof Marks.Run) return ((Marks.Run) it).describe();
        if (it instanceof Marks.Fit) return ((Marks.Fit) it).describe();
        Marks.Stamp s = (Marks.Stamp) it;
        return SYM_NAMES[Math.max(0, Math.min(SYM_NAMES.length - 1, s.sym))];
    }

    /** "\nL 12.40 m" for a pipe/duct on a page with a scale, else "". */
    static String lengthOf(Marks.Item it, Marks marks, int page, boolean metres) {
        if (!(it instanceof Marks.Run) || marks == null) return "";
        float mm = marks.scaleOf(page);
        if (mm <= 0) return "";
        String s = Marks.fmtLen(((Marks.Run) it).lengthPage() * mm, metres);
        return "\nL " + s + (metres ? "" : " mm");
    }

    static String sizeOf(Marks.Item it) {
        if (it instanceof Marks.Fit) return ((Marks.Fit) it).size;
        return it instanceof Marks.Run ? ((Marks.Run) it).size : ((Marks.Stamp) it).size;
    }

    static String tagOf(Marks.Item it) {
        if (it instanceof Marks.Fit) return ((Marks.Fit) it).tag;
        return it instanceof Marks.Run ? ((Marks.Run) it).tag : ((Marks.Stamp) it).tag;
    }

    static String noteOf(Marks.Item it) {
        if (it instanceof Marks.Fit) return ((Marks.Fit) it).note;
        return it instanceof Marks.Run ? ((Marks.Run) it).note : ((Marks.Stamp) it).note;
    }

    static int colorOf(Marks.Item it) {
        if (it instanceof Marks.Fit) return ((Marks.Fit) it).color();
        return it instanceof Marks.Run ? ((Marks.Run) it).color() : ((Marks.Stamp) it).color;
    }

    /** One A4 picture per page of the schedule (1240 x 1754 px, 150 dpi). */
    static ArrayList<Bitmap> schedulePages(ArrayList<Object[]> items, String fileName,
                                           boolean multiPage, Marks marks, boolean metres) {
        final int W = 1240, H = 1754, M = 80;
        final int[] colX = {M, M + 70, M + 150, M + 450, M + 610, M + 770};
        final int[] colW = {64, 74, 290, 150, 150, W - M - (M + 770)};
        String[] heads = {"No.", multiPage ? "Page" : "", "Item", "Size", "Tag", "Note"};
        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        tp.setTextSize(24);
        tp.setColor(0xFF202124);
        TextPaint hp = new TextPaint(tp);
        hp.setTypeface(Typeface.DEFAULT_BOLD);
        hp.setColor(0xFF5F6368);
        hp.setTextSize(21);
        Paint rule = new Paint();
        rule.setColor(0xFFDADCE0);
        rule.setStrokeWidth(2);
        String date = new java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.ENGLISH)
                .format(new java.util.Date());

        ArrayList<Bitmap> out = new ArrayList<>();
        Bitmap bmp = null;
        Canvas c = null;
        int y = 0;
        for (int idx = 0; idx <= items.size(); idx++) {
            if (bmp == null) {
                bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
                bmp.eraseColor(0xFFFFFFFF);
                c = new Canvas(bmp);
                TextPaint title = new TextPaint(Paint.ANTI_ALIAS_FLAG);
                title.setTypeface(Typeface.DEFAULT_BOLD);
                title.setTextSize(44);
                title.setColor(0xFF202124);
                c.drawText("Site notes", M, M + 40, title);
                TextPaint sub = new TextPaint(tp);
                sub.setColor(0xFF5F6368);
                c.drawText(fileName + "   ·   " + date + (out.isEmpty() ? "" : "   ·   continued"),
                        M, M + 84, sub);
                y = M + 130;
                for (int k = 0; k < heads.length; k++) c.drawText(heads[k], colX[k], y, hp);
                y += 16;
                c.drawLine(M, y, W - M, y, rule);
                y += 14;
            }
            if (idx == items.size()) break;
            Object[] row = items.get(idx);
            Marks.Item it = (Marks.Item) row[1];
            int num = (Integer) row[2];
            String[] cells = {num > 0 ? String.valueOf(num) : "", multiPage ? String.valueOf((Integer) row[0] + 1) : "",
                    describe(it), sizeOf(it) + lengthOf(it, marks, (Integer) row[0], metres), tagOf(it), noteOf(it)};
            StaticLayout[] ls = new StaticLayout[cells.length];
            int rowH = 0;
            for (int k = 0; k < cells.length; k++) {
                TextPaint p = k == 2 ? new TextPaint(tp) : tp;
                if (k == 2) p.setColor(colorOf(it));
                ls[k] = StaticLayout.Builder.obtain(cells[k], 0, cells[k].length(), p, colW[k])
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL).build();
                rowH = Math.max(rowH, ls[k].getHeight());
            }
            if (y + rowH + 20 > H - M && y > M + 160) {
                out.add(bmp);
                bmp = null;
                idx--; // draw this row on the next page
                continue;
            }
            for (int k = 0; k < cells.length; k++) {
                c.save();
                c.translate(colX[k], y);
                ls[k].draw(c);
                c.restore();
            }
            y += rowH + 12;
            c.drawLine(M, y, W - M, y, rule);
            y += 12;
        }
        if (bmp != null) out.add(bmp);
        return out;
    }
}
