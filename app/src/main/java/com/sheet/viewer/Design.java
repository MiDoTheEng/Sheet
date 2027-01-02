package com.sheet.viewer;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;

import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Design mode: rooms drawn on the plan, their quick cooling loads (W/m\u00B2 by room type plus
 * people), fresh air and exhaust, the VRF indoor unit each needs, and the water supply and
 * drainage that follow from their fixtures.
 */
final class Design {
    private Design() {}

    // ---- room types ----
    static final String[] TYPES = {"Bedroom", "Living / family", "Majlis", "Dining", "Kitchen",
            "Maid room", "Office", "Meeting room", "Classroom", "Corridor / lobby", "Shop / retail",
            "Restaurant", "Prayer room", "Gym", "Clinic", "Toilet", "Bathroom", "Laundry", "Store",
            "Electrical / IT room"};
    /** Walls, glass, roof, lights and equipment, W/m\u00B2 (people are added on top). UAE summer, quick method. */
    static final float[] WPM2 = {110, 130, 130, 120, 180, 110, 120, 120, 110, 90, 150, 150, 110, 140, 130,
            0, 0, 0, 0, 350};
    /** Floor area per person, m\u00B2 (0: a bedroom has 2, a maid room 1, the rest none). */
    static final float[] M2PP = {0, 6, 3, 3, 10, 0, 10, 2, 2, 0, 7, 1.5f, 1, 10, 5, 0, 0, 0, 0, 0};
    /** Heat from each person, W (sensible + latent). */
    static final float[] HEAT_PP = {130, 130, 130, 130, 150, 130, 130, 130, 130, 130, 130, 150, 120, 250,
            130, 0, 0, 0, 0, 0};
    /** ASHRAE 62.1 outdoor air: L/s per person, L/s per m\u00B2. */
    static final float[] RP = {2.5f, 2.5f, 2.5f, 3.8f, 2.5f, 2.5f, 2.5f, 2.5f, 5f, 0, 3.8f, 3.8f, 2.5f,
            10f, 2.5f, 0, 0, 0, 0, 0};
    static final float[] RA = {0.3f, 0.3f, 0.3f, 0.9f, 0.6f, 0.3f, 0.3f, 0.3f, 0.6f, 0.3f, 0.6f, 0.9f,
            0.3f, 0.3f, 0.6f, 0, 0, 0, 0, 0.3f};
    static final int[] TYPE_COLOR = {0xFF5C6BC0, 0xFF26A69A, 0xFF8D6E63, 0xFFFFA726, 0xFFEF5350,
            0xFF7E57C2, 0xFF42A5F5, 0xFF29B6F6, 0xFF66BB6A, 0xFF9E9E9E, 0xFFEC407A, 0xFFFF7043,
            0xFF9CCC65, 0xFFAB47BC, 0xFF26C6DA, 0xFF1E88E5, 0xFF1565C0, 0xFF00897B, 0xFF795548,
            0xFFF9A825};

    // ---- fixtures (water supply and drainage) ----
    static final String[] FIX = {"WC", "Wash basin", "Shower", "Kitchen sink", "Urinal", "Bathtub",
            "Floor drain", "Washing machine"};
    /** Water supply fixture units (IPC, flush tanks): private use, public use. */
    static final float[] WSFU_PRI = {2.2f, 0.7f, 1.4f, 1.4f, 3f, 1.4f, 0, 1.4f};
    static final float[] WSFU_PUB = {5f, 2f, 4f, 4f, 3f, 4f, 0, 4f};
    /** Drainage fixture units (IPC): private, public. */
    static final float[] DFU_PRI = {3, 1, 2, 2, 4, 2, 2, 2};
    static final float[] DFU_PUB = {4, 1, 2, 2, 4, 2, 2, 3};
    /** The standard values, kept so the user's own can be set back (table k: 0..3 as above). */
    private static final float[][] STD = {WSFU_PRI.clone(), WSFU_PUB.clone(), DFU_PRI.clone(), DFU_PUB.clone()};
    private static final float[][] CUR = {WSFU_PRI, WSFU_PUB, DFU_PRI, DFU_PUB};

    static float stdUnit(int k, int f) {
        return STD[k][f];
    }

    static float unit(int k, int f) {
        return CUR[k][f];
    }

    private static android.content.SharedPreferences unitPrefs(android.content.Context c) {
        return c.getSharedPreferences("fixture_units", android.content.Context.MODE_PRIVATE);
    }

    /** The user's value for fixture f in table k (NaN = back to the standard). */
    static void setUnit(android.content.Context c, int k, int f, float v) {
        String key = "u" + k + "_" + f;
        if (Float.isNaN(v)) {
            unitPrefs(c).edit().remove(key).apply();
            CUR[k][f] = STD[k][f];
        } else {
            unitPrefs(c).edit().putFloat(key, v).apply();
            CUR[k][f] = v;
        }
    }

    /** Puts the user's own fixture units (where set) in place of the standard ones. */
    static void loadUnits(android.content.Context c) {
        android.content.SharedPreferences p = unitPrefs(c);
        for (int k = 0; k < 4; k++)
            for (int f = 0; f < FIX.length; f++) CUR[k][f] = p.getFloat("u" + k + "_" + f, STD[k][f]);
    }
    /** Fixtures each room type starts with. */
    static int[] defaultFix(int type) {
        int[] f = new int[FIX.length];
        switch (type) {
            case 4: // kitchen
                f[3] = 1;
                f[6] = 1;
                break;
            case 15: // toilet
                f[0] = 1;
                f[1] = 1;
                f[6] = 1;
                break;
            case 16: // bathroom
                f[0] = 1;
                f[1] = 1;
                f[2] = 1;
                f[6] = 1;
                break;
            case 17: // laundry
                f[6] = 1;
                f[7] = 1;
                break;
            default:
                break;
        }
        return f;
    }

    /** Words on plans and the room type each means (English and Arabic); longest first matters. */
    private static final String[][] LABELS = {
            {"MASTER BED", "0"}, {"BEDROOM", "0"}, {"BED ROOM", "0"}, {"GUEST ROOM", "0"}, {"BED", "0"}, {"\u0646\u0648\u0645", "0"},
            {"MAID", "5"}, {"DRIVER", "5"}, {"\u062E\u0627\u062F\u0645", "5"}, {"\u0633\u0627\u0626\u0642", "5"},
            {"HALLWAY", "9"}, {"MAJLIS", "2"}, {"MAJLES", "2"}, {"\u0645\u062C\u0644\u0633", "2"},
            {"LIVING", "1"}, {"FAMILY", "1"}, {"SITTING", "1"}, {"LOUNGE", "1"}, {"HALL", "1"}, {"\u0645\u0639\u064A\u0634", "1"}, {"\u0635\u0627\u0644", "1"},
            {"DINING", "3"}, {"\u0637\u0639\u0627\u0645", "3"},
            {"KITCHEN", "4"}, {"PANTRY", "4"}, {"\u0645\u0637\u0628\u062E", "4"},
            {"MEETING", "7"}, {"CONFERENCE", "7"}, {"BOARD", "7"},
            {"CLASS", "8"}, {"LAB", "8"}, {"LIBRARY", "8"}, {"\u0641\u0635\u0644", "8"},
            {"OFFICE", "6"}, {"ADMIN", "6"}, {"MANAGER", "6"}, {"STAFF", "6"}, {"\u0645\u0643\u062A\u0628", "6"}, {"\u0625\u062F\u0627\u0631", "6"},
            {"CORRIDOR", "9"}, {"HALLWAY", "9"}, {"LANDING", "9"}, {"LOBBY", "9"}, {"PASSAGE", "9"}, {"ENTRANCE", "9"}, {"RECEPTION", "9"}, {"FOYER", "9"}, {"STAIR", "9"},
            {"\u0645\u0645\u0631", "9"}, {"\u0645\u062F\u062E\u0644", "9"}, {"\u0627\u0633\u062A\u0642\u0628\u0627\u0644", "9"},
            {"SHOP", "10"}, {"RETAIL", "10"}, {"SHOWROOM", "10"}, {"\u0645\u062D\u0644", "10"},
            {"RESTAURANT", "11"}, {"CAFE", "11"}, {"CAFETERIA", "11"}, {"CANTEEN", "11"}, {"\u0645\u0637\u0639\u0645", "11"},
            {"PRAYER", "12"}, {"MOSQUE", "12"}, {"MUSALLA", "12"}, {"\u0645\u0635\u0644", "12"}, {"\u0645\u0633\u062C\u062F", "12"},
            {"GYM", "13"}, {"FITNESS", "13"}, {"SPORT", "13"},
            {"CLINIC", "14"}, {"NURSE", "14"}, {"MEDICAL", "14"}, {"\u0639\u064A\u0627\u062F", "14"},
            {"WASH ROOM", "15"}, {"WASHROOM", "15"}, {"TOILET", "15"}, {"W.C", "15"}, {"WC", "15"}, {"LAV", "15"}, {"POWDER", "15"}, {"\u062F\u0648\u0631\u0629", "15"},
            {"BATH", "16"}, {"SHOWER", "16"}, {"\u062D\u0645\u0627\u0645", "16"},
            {"LAUNDRY", "17"}, {"WASH", "17"}, {"\u063A\u0633\u064A\u0644", "17"},
            {"STORE", "18"}, {"STORAGE", "18"}, {"JANITOR", "18"}, {"\u0645\u062E\u0632\u0646", "18"}, {"\u0645\u0633\u062A\u0648\u062F\u0639", "18"},
            {"ELEC", "19"}, {"SERVER", "19"}, {"IT ROOM", "19"}, {"MDB", "19"}, {"LV ROOM", "19"}, {"TELECOM", "19"}, {"\u0643\u0647\u0631\u0628", "19"}};

    /** The room type a label on the plan names, or -1. */
    static int typeFromLabel(String text) {
        String u = " " + text.toUpperCase(java.util.Locale.ROOT).replace('\n', ' ') + " ";
        for (String[] l : LABELS) {
            String k = l[0];
            boolean latin = k.charAt(0) < 0x0600;
            int at = u.indexOf(k);
            if (at < 0) continue;
            // whole words for the short English ones (so "LAB" isn't found in "LABEL")
            if (latin && k.length() <= 4) {
                char before = u.charAt(at - 1 < 0 ? 0 : at - 1), after = at + k.length() < u.length() ? u.charAt(at + k.length()) : ' ';
                if (Character.isLetter(before) || Character.isLetter(after)) continue;
            }
            return Integer.parseInt(l[1]);
        }
        return -1;
    }

    /** The fixture (index into FIX) a placed symbol is, or -1. */
    static int fixOfSym(int sym) {
        switch (sym) {
            case 0: return 0;   // WC
            case 1: return 1;   // wash basin
            case 2: return 3;   // kitchen sink
            case 3: return 2;   // shower
            case 4: case 16: return 6; // floor drain / floor trap
            case 17: return 4;  // urinal
            case 18: return 5;  // bathtub
            case 19: return 1;  // bidet (as a basin)
            default: return -1;
        }
    }

    static boolean isIndoorUnit(int sym) {
        return sym == 6 || sym == 7 || (sym >= 26 && sym <= 29);
    }

    static String typeName(int t) {
        return TYPES[clampType(t)];
    }

    static int clampType(int t) {
        return Math.max(0, Math.min(TYPES.length - 1, t));
    }

    static int[] fixOf(Marks.Stamp s) {
        return s.fix != null ? s.fix : defaultFix(s.sym);
    }

    // ---- the numbers for one room ----

    static final class R {
        boolean scaled, cooled;
        float area, vol, watts, fa, sa, ex, unitKw, wsfu, dfu, lps;
        int people, units, unitsDrain;
        boolean hasWc;
        String cw = "", dr = "", cu = "";

        float kw() {
            return watts / 1000f;
        }

        float tr() {
            return watts / 3517f;
        }
    }

    /** mm: real millimetres per page unit (0 = no scale). pub: public building (not a villa). */
    static R calc(Marks.Stamp s, float mm, boolean pub) {
        R r = new R();
        int t = clampType(s.sym);
        r.scaled = mm > 0;
        if (r.scaled) r.area = areaU(s) * mm * mm / 1e6f;
        r.vol = r.area * s.rh;
        if (s.ppl >= 0) r.people = s.ppl;
        else if (t == 0) r.people = 2;
        else if (t == 5) r.people = 1;
        else if (M2PP[t] > 0 && r.area > 0) r.people = Math.max(1, (int) Math.ceil(r.area / M2PP[t]));
        float q = s.qo > 0 ? s.qo : WPM2[t];
        r.cooled = q > 0;
        if (r.cooled) {
            r.watts = r.area * q + r.people * (HEAT_PP[t] > 0 ? HEAT_PP[t] : 130);
            r.sa = r.tr() * 189f; // 400 cfm per TR
            r.fa = RP[t] * r.people + RA[t] * r.area;
            float kw = r.kw();
            if (kw > 0) {
                r.units = (int) Math.max(1, Math.ceil(kw / 22.4f));
                r.unitKw = unitSize(kw / r.units);
                r.cu = branchCu(r.unitKw);
            }
        }
        float ach10 = r.vol * 10f / 3.6f;
        int[] f = fixOf(s);
        if (t == 15 || t == 16) r.ex = Math.max(ach10, 25f * (f[0] + f[4]));
        else if (t == 4) r.ex = Math.max(ach10, 50f);
        else if (t == 17) r.ex = ach10;
        for (int i = 0; i < FIX.length; i++) {
            r.wsfu += f[i] * (pub ? WSFU_PUB[i] : WSFU_PRI[i]);
            r.dfu += f[i] * (pub ? DFU_PUB[i] : DFU_PRI[i]);
        }
        r.hasWc = f[0] > 0;
        if (r.wsfu > 0) {
            r.lps = flowLps(r.wsfu);
            r.cw = waterPipe(r.lps, 20);
        }
        if (r.dfu > 0) r.dr = drainBranch(r.dfu, r.hasWc);
        return r;
    }

    // ---- VRF ----
    static final float[] VRF_KW = {2.2f, 2.8f, 3.6f, 4.5f, 5.6f, 7.1f, 8.0f, 9.0f, 11.2f, 14.0f, 16.0f, 22.4f};

    static float unitSize(float kw) {
        for (float v : VRF_KW) if (v >= kw * 0.98f) return v;
        return VRF_KW[VRF_KW.length - 1];
    }

    /** Liquid + gas copper to one indoor unit. */
    static String branchCu(float kw) {
        if (kw <= 5.6f) return "1/4\"+1/2\"";
        if (kw <= 16f) return "3/8\"+5/8\"";
        return "3/8\"+3/4\"";
    }

    /** Liquid + gas copper for a main carrying this much indoor capacity. */
    static String mainCu(float kw) {
        if (kw < 15f) return "3/8\"+5/8\"";
        if (kw < 22.4f) return "3/8\"+3/4\"";
        if (kw < 29f) return "3/8\"+7/8\"";
        if (kw < 47f) return "1/2\"+1-1/8\"";
        if (kw < 71f) return "5/8\"+1-1/8\"";
        if (kw < 104f) return "5/8\"+1-3/8\"";
        if (kw < 140f) return "3/4\"+1-5/8\"";
        return "7/8\"+1-5/8\"";
    }

    /** Outdoor unit, HP, for this much indoor capacity. */
    static int outdoorHp(float kw) {
        float hp = kw / 2.8f;
        int[] std = {4, 5, 6, 8, 10, 12, 14, 16, 18, 20, 22, 24, 26, 28, 30, 32, 34, 36, 38, 40, 42, 44, 46, 48};
        for (int v : std) if (v >= hp * 0.98f) return v;
        return (int) Math.ceil(hp / 2f) * 2;
    }

    /** AC condensate drain for this many units. */
    static String cdp(int units) {
        if (units <= 1) return "\u00D820";
        if (units <= 3) return "\u00D825";
        if (units <= 8) return "\u00D832";
        if (units <= 15) return "\u00D840";
        return "\u00D850";
    }

    /** A rectangular duct for this much supply air (L/s): main ≤ 6 m/s, branch ≤ 4 m/s, ≤ 300 mm deep. */
    static String ductSize(float lps, boolean branch) {
        float a = Math.max(lps, 1) / 1000f / (branch ? 4f : 6f); // m²
        int h = a < 0.03f ? 150 : a < 0.06f ? 200 : a < 0.12f ? 250 : 300;
        int w = (int) Math.ceil(a / (h / 1000f) * 1000f / 50f) * 50;
        w = Math.max(w, Math.max(150, h));
        return w + "x" + h;
    }

    // ---- water supply ----
    private static final float[][] HUNTER = {{0, 0}, {1, 3}, {2, 5}, {3, 6.5f}, {4, 8}, {5, 9.4f}, {6, 10.7f},
            {7, 11.8f}, {8, 12.8f}, {9, 13.7f}, {10, 14.6f}, {12, 16}, {15, 17.5f}, {20, 19.6f}, {25, 21.5f},
            {30, 23.3f}, {40, 26.3f}, {50, 29.1f}, {60, 32}, {80, 38}, {100, 43.5f}, {120, 48}, {140, 52.5f},
            {160, 57}, {200, 65}, {250, 75}, {300, 85}, {400, 105}, {500, 124}, {750, 170}, {1000, 208},
            {2000, 325}, {3000, 435}};

    /** Peak flow (L/s) for these fixture units: Hunter's curve, flush tanks. */
    static float flowLps(float wsfu) {
        if (wsfu <= 0) return 0;
        for (int i = 1; i < HUNTER.length; i++) {
            if (wsfu <= HUNTER[i][0]) {
                float a = HUNTER[i - 1][0], b = HUNTER[i][0];
                float g = HUNTER[i - 1][1] + (HUNTER[i][1] - HUNTER[i - 1][1]) * (wsfu - a) / (b - a);
                return g * 0.0631f;
            }
        }
        return HUNTER[HUNTER.length - 1][1] * 0.0631f;
    }

    private static final int[] DN = {15, 20, 25, 32, 40, 50, 65, 80, 100, 125, 150};
    private static final float[] ID = {15.8f, 20.9f, 26.6f, 35.1f, 40.9f, 52.5f, 62.7f, 77.9f, 102.3f, 128.2f, 154.1f};

    /** Smallest pipe that keeps this flow at or under 1.5 m/s (2 m/s from \u00D865), not under minDn. */
    static String waterPipe(float lps, int minDn) {
        for (int i = 0; i < DN.length; i++) {
            if (DN[i] < minDn) continue;
            float a = (float) (Math.PI * Math.pow(ID[i] / 1000f, 2) / 4);
            float v = lps / 1000f / a;
            if (v <= (DN[i] >= 65 ? 2.0f : 1.5f)) return "\u00D8" + DN[i];
        }
        return "\u00D8" + DN[DN.length - 1];
    }

    // ---- drainage ----
    private static final int[] BR_DN = {40, 50, 65, 80, 100, 125, 150};
    private static final float[] BR_DFU = {3, 6, 12, 20, 160, 360, 620};
    private static final int[] MAIN_DN = {50, 65, 80, 100, 125, 150, 200, 250};
    private static final float[] MAIN_DFU = {21, 24, 42, 216, 480, 840, 1920, 3500};

    /** A horizontal fixture branch (IPC 710.1(2)); a WC needs \u00D8100. */
    static String drainBranch(float dfu, boolean wc) {
        for (int i = 0; i < BR_DN.length; i++) {
            if (wc && BR_DN[i] < 100) continue;
            if (dfu <= BR_DFU[i]) return "\u00D8" + BR_DN[i];
        }
        return "\u00D8150";
    }

    /** A building drain at 2% (IPC 710.1(1)). */
    static String drainMain(float dfu, boolean wc) {
        for (int i = 0; i < MAIN_DN.length; i++) {
            if (wc && MAIN_DN[i] < 100) continue;
            if (dfu <= MAIN_DFU[i]) return "\u00D8" + MAIN_DN[i];
        }
        return "\u00D8250";
    }

    // ---- the whole floor ----

    static final class Total {
        float area, watts, fa, ex, wsfu, dfu, unitKw;
        int people, rooms, units;
        boolean wc;

        float kw() {
            return watts / 1000f;
        }

        float tr() {
            return watts / 3517f;
        }
    }

    /** mm: the scale of each room's page, room by room. */
    static Total total(List<Marks.Stamp> rooms, float[] mm, boolean pub) {
        Total t = new Total();
        for (int i = 0; i < rooms.size(); i++) {
            Marks.Stamp s = rooms.get(i);
            R r = calc(s, mm[i], pub);
            t.rooms++;
            t.area += r.area;
            t.watts += r.watts;
            t.fa += r.fa;
            t.ex += r.ex;
            t.wsfu += r.wsfu;
            t.dfu += r.dfu;
            t.people += r.people;
            t.units += r.units;
            t.unitKw += r.unitKw * r.units;
            t.wc |= r.hasWc;
        }
        return t;
    }

    static String f1(float v) {
        return String.format(Locale.US, "%.1f", v);
    }

    static String f2(float v) {
        return String.format(Locale.US, "%.2f", v);
    }

    static String f0(float v) {
        return String.format(Locale.US, "%.0f", v);
    }

    /** What is written in the middle of a room on the drawing. */
    static String[] labelLines(Marks.Stamp s, float mm, boolean pub) {
        R r = calc(s, mm, pub);
        String name = s.text == null || s.text.trim().isEmpty() ? typeName(s.sym) : s.text.trim();
        ArrayList<String> l = new ArrayList<>();
        l.add(name);
        if (!r.scaled) {
            l.add("set the scale");
        } else {
            l.add(f1(r.area) + " m\u00B2");
            if (r.cooled) l.add(f1(r.kw()) + " kW \u00B7 " + f2(r.tr()) + " TR");
            else if (r.ex > 0) l.add("Exhaust " + f0(r.ex) + " L/s");
        }
        return l.toArray(new String[0]);
    }

    // ---- groups: rooms served together (one AC system, one water riser, one soil stack) ----

    static final int G_AC = 1, G_WS = 2, G_DR = 3;
    static final String[] G_NAMES = {"", "AC", "Water supply", "Drainage"};
    static final String[] G_PREFIX = {"", "AC-", "WS-", "D-"};
    private static final int[] G_COLORS = {0xFF1E88E5, 0xFFE53935, 0xFF43A047, 0xFFFB8C00, 0xFF8E24AA, 0xFF00ACC1,
            0xFF6D4C41, 0xFFD81B60, 0xFF3949AB, 0xFF7CB342, 0xFFF4511E, 0xFF00897B};

    static String group(Marks.Stamp s, int sys) {
        return sys == G_AC ? s.gAc : sys == G_WS ? s.gWs : sys == G_DR ? s.gDr : "";
    }

    static void setGroup(Marks.Stamp s, int sys, String g) {
        if (g == null) g = "";
        if (sys == G_AC) s.gAc = g;
        else if (sys == G_WS) s.gWs = g;
        else if (sys == G_DR) s.gDr = g;
    }

    /** Does this room take part in that system at all? */
    static boolean serves(Marks.Stamp s, int sys, R r) {
        if (sys == G_AC) return r.cooled;
        if (sys == G_WS) return r.wsfu > 0;
        return r.dfu > 0;
    }

    static int groupColor(String g) {
        if (g == null || g.isEmpty()) return 0xFF9E9E9E;
        int n = 0;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)$").matcher(g);
        if (m.find()) n = Integer.parseInt(m.group(1)) - 1;
        else n = Math.abs(g.hashCode());
        return G_COLORS[Math.floorMod(n, G_COLORS.length)];
    }

    /** The group names in use for a system, in natural order (AC-2 before AC-10). */
    static List<String> groups(List<Marks.Stamp> rooms, int sys) {
        java.util.TreeSet<String> t = new java.util.TreeSet<>((a, b) -> {
            java.util.regex.Matcher ma = java.util.regex.Pattern.compile("^(.*?)(\\d+)$").matcher(a);
            java.util.regex.Matcher mb = java.util.regex.Pattern.compile("^(.*?)(\\d+)$").matcher(b);
            if (ma.find() && mb.find() && ma.group(1).equals(mb.group(1))) {
                return Integer.compare(Integer.parseInt(ma.group(2)), Integer.parseInt(mb.group(2)));
            }
            return a.compareTo(b);
        });
        for (Marks.Stamp s : rooms) {
            String g = group(s, sys);
            if (!g.isEmpty()) t.add(g);
        }
        return new ArrayList<>(t);
    }

    static String nextGroup(List<Marks.Stamp> rooms, int sys) {
        int n = 1;
        java.util.HashSet<String> used = new java.util.HashSet<>(groups(rooms, sys));
        while (used.contains(G_PREFIX[sys] + n)) n++;
        return G_PREFIX[sys] + n;
    }

    /** One line of totals for a group. mm: each room's page scale (same order as rooms). */
    static String groupSummary(List<Marks.Stamp> rooms, float[] mm, boolean pub, int sys, String g) {
        int n = 0, units = 0;
        float kw = 0, ukw = 0, fa = 0, wsfu = 0, dfu = 0;
        boolean wc = false;
        for (int i = 0; i < rooms.size(); i++) {
            Marks.Stamp s = rooms.get(i);
            if (!g.equals(group(s, sys))) continue;
            R r = calc(s, mm[i], pub);
            n++;
            kw += r.kw();
            ukw += r.unitKw * r.units;
            units += r.units;
            fa += r.fa;
            wsfu += r.wsfu;
            dfu += r.dfu;
            wc |= r.hasWc;
        }
        String head = g + " \u00B7 " + n + (n == 1 ? " room" : " rooms");
        if (sys == G_AC) {
            return head + "\n" + f1(kw) + " kW \u00B7 " + f2(kw / 3.517f) + " TR \u00B7 " + units + " indoor units (" + f1(ukw)
                    + " kW) \u00B7 outdoor \u2248 " + outdoorHp(ukw) + " HP \u00B7 main " + mainCu(ukw) + " \u00B7 FA " + f0(fa) + " L/s";
        }
        if (sys == G_WS) {
            float q = flowLps(wsfu);
            return head + "\n" + f1(wsfu) + " WSFU \u00B7 " + f2(q) + " L/s \u00B7 riser / main " + waterPipe(q, 25);
        }
        return head + "\n" + f0(dfu) + " DFU \u00B7 stack / main " + drainMain(dfu, wc);
    }

    /**
     * Groups the rooms that take part in a system by how close they are: rooms whose middles are
     * within reach (page units) join one group; for AC a group also stops growing at capKw.
     */
    static int autoGroup(List<Marks.Stamp> rooms, float mm, boolean pub, int sys, float reach, float capKw) {
        ArrayList<Marks.Stamp> todo = new ArrayList<>();
        ArrayList<R> rs = new ArrayList<>();
        for (Marks.Stamp s : rooms) {
            R r = calc(s, mm, pub);
            setGroup(s, sys, "");
            if (serves(s, sys, r)) {
                todo.add(s);
                rs.add(r);
            }
        }
        boolean[] done = new boolean[todo.size()];
        int made = 0;
        for (int i = 0; i < todo.size(); i++) {
            if (done[i]) continue;
            String g = G_PREFIX[sys] + (++made);
            ArrayList<Integer> grp = new ArrayList<>();
            grp.add(i);
            done[i] = true;
            float load = rs.get(i).unitKw * rs.get(i).units;
            for (int q = 0; q < grp.size(); q++) {
                float[] a = centre(todo.get(grp.get(q)));
                // nearest first, so a capped group takes its neighbours
                ArrayList<Integer> cand = new ArrayList<>();
                for (int j = 0; j < todo.size(); j++) if (!done[j]) cand.add(j);
                final float ax = a[0], ay = a[1];
                final ArrayList<Marks.Stamp> tt = todo;
                java.util.Collections.sort(cand, (x, y) -> {
                    float[] cx = centre(tt.get(x)), cy = centre(tt.get(y));
                    return Float.compare((float) Math.hypot(cx[0] - ax, cx[1] - ay), (float) Math.hypot(cy[0] - ax, cy[1] - ay));
                });
                for (int j : cand) {
                    float[] b = centre(todo.get(j));
                    if (Math.hypot(b[0] - a[0], b[1] - a[1]) > reach) break;
                    float add = rs.get(j).unitKw * rs.get(j).units;
                    if (sys == G_AC && capKw > 0 && load + add > capKw) continue;
                    done[j] = true;
                    load += add;
                    grp.add(j);
                }
            }
            for (int q : grp) setGroup(todo.get(q), sys, g);
        }
        return made;
    }

    // ---- a room's shape ----

    /** Its outline on the page (x, y pairs), or null for a plain rectangle. */
    static float[] outline(Marks.Stamp s) {
        if (s.poly == null) return null;
        float[] p = new float[s.poly.length];
        for (int i = 0; i + 1 < p.length; i += 2) {
            p[i] = s.rect.left + s.poly[i] * s.rect.width();
            p[i + 1] = s.rect.top + s.poly[i + 1] * s.rect.height();
        }
        return p;
    }

    /** Floor area in page units squared. */
    static float areaU(Marks.Stamp s) {
        float[] p = outline(s);
        if (p == null) return Math.abs(s.rect.width() * s.rect.height());
        double a = 0;
        for (int i = 0, n = p.length; i < n; i += 2) {
            int j = (i + 2) % n;
            a += p[i] * p[j + 1] - p[j] * p[i + 1];
        }
        return (float) Math.abs(a / 2);
    }

    /** Where its label goes (inside it, even when it is L-shaped). */
    static float[] centre(Marks.Stamp s) {
        if (s.poly != null && !Float.isNaN(s.pcx)) {
            return new float[]{s.rect.left + s.pcx * s.rect.width(), s.rect.top + s.pcy * s.rect.height()};
        }
        return new float[]{s.rect.centerX(), s.rect.centerY()};
    }

    static boolean contains(Marks.Stamp s, float x, float y) {
        float[] p = outline(s);
        if (p == null) return s.rect.contains(x, y);
        boolean in = false;
        for (int i = 0, n = p.length, j = n - 2; i < n; j = i, i += 2) {
            if ((p[i + 1] > y) != (p[j + 1] > y) && x < (p[j] - p[i]) * (y - p[i + 1]) / (p[j + 1] - p[i + 1]) + p[i]) in = !in;
        }
        return in;
    }

    static android.graphics.Path path(Marks.Stamp s) {
        android.graphics.Path pa = new android.graphics.Path();
        float[] p = outline(s);
        if (p == null) {
            pa.addRect(s.rect, android.graphics.Path.Direction.CW);
            return pa;
        }
        pa.moveTo(p[0], p[1]);
        for (int i = 2; i + 1 < p.length; i += 2) pa.lineTo(p[i], p[i + 1]);
        pa.close();
        return pa;
    }

    /** A spot inside the room, toward its top (fy 0.22) or bottom (0.78), for a unit or diffuser. */
    static float[] spot(Marks.Stamp s, float fy) {
        float[] c = centre(s);
        float x = c[0], y = s.rect.top + s.rect.height() * fy;
        if (contains(s, x, y)) return new float[]{x, y};
        float y2 = c[1] + (fy < 0.5f ? -1 : 1) * s.th * 3;
        if (contains(s, x, y2)) return new float[]{x, y2};
        return c;
    }

    private static float segDist(float px, float py, float ax, float ay, float bx, float by) {
        float dx = bx - ax, dy = by - ay, l2 = dx * dx + dy * dy;
        float t = l2 == 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy) / l2));
        return (float) Math.hypot(px - (ax + t * dx), py - (ay + t * dy));
    }

    // ---- drawing a room ----

    private static final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);

    static int color(Marks.Stamp s) {
        return TYPE_COLOR[clampType(s.sym)];
    }

    static float edgeWidth(Marks.Stamp s) {
        return Math.max(s.th * 0.14f, 0.4f);
    }

    /** The room in page units: a light wash of its type's colour, a dashed edge and its label. */
    static void drawRoom(Canvas c, Marks.Stamp s, float mm, boolean pub) {
        drawRoom(c, s, mm, pub, 0);
    }

    /** groupView: 0 rooms by type; G_AC / G_WS / G_DR coloured by their group in that system. */
    static void drawRoom(Canvas c, Marks.Stamp s, float mm, boolean pub, int groupView) {
        String g = groupView > 0 ? group(s, groupView) : "";
        int col = groupView > 0 ? groupColor(g) : color(s);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor((col & 0x00FFFFFF) | 0x1F000000);
        android.graphics.Path pa = path(s);
        c.drawPath(pa, fill);
        edge.setStyle(Paint.Style.STROKE);
        edge.setColor(col);
        float ew = edgeWidth(s);
        edge.setStrokeWidth(ew);
        edge.setPathEffect(new DashPathEffect(new float[]{ew * 6, ew * 3}, 0));
        if (s.poly == null) {
            c.drawRect(s.rect.left + ew / 2, s.rect.top + ew / 2, s.rect.right - ew / 2, s.rect.bottom - ew / 2, edge);
        } else {
            c.save();
            c.clipPath(pa);
            edge.setStrokeWidth(ew * 2); // half of it inside the room
            c.drawPath(pa, edge);
            c.restore();
        }
        float[] ce = centre(s);
        String[] lines = labelLines(s, mm, pub);
        if (groupView > 0) {
            String[] l2 = new String[lines.length + 1];
            System.arraycopy(lines, 0, l2, 1, lines.length);
            l2[0] = g.isEmpty() ? "\u2014 no " + G_NAMES[groupView].toLowerCase(java.util.Locale.ROOT) + " group" : g;
            lines = l2;
        }
        drawLabel(c, s, lines, ce[0], ce[1], col);
    }

    /** Text height used for a room's label, fitted inside it. */
    static float labelSize(Marks.Stamp s, String[] lines) {
        float th = s.th;
        txt.setTypeface(Typeface.DEFAULT_BOLD);
        txt.setTextSize(100);
        float wMax = 0;
        for (String l : lines) wMax = Math.max(wMax, txt.measureText(l));
        float bw = s.rect.width(), bh = s.rect.height();
        if (s.poly != null) {
            // an L or T: the label sits in one arm, so fit it to a square of the room's area
            float side = (float) Math.sqrt(areaU(s));
            bw = Math.min(bw, side);
            bh = Math.min(bh, side);
        }
        float fitW = bw * 0.9f / (wMax / 100f);
        float fitH = bh * 0.85f / (lines.length * 1.25f);
        return Math.max(0.5f, Math.min(th, Math.min(fitW, fitH)));
    }

    static void drawLabel(Canvas c, Marks.Stamp s, String[] lines, float cx, float cy, int col) {
        float th = labelSize(s, lines);
        float lh = th * 1.25f;
        float y = cy - lh * lines.length / 2 + th * 0.95f;
        txt.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < lines.length; i++) {
            txt.setTypeface(i == 0 ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            txt.setTextSize(i == 0 ? th : th * 0.85f);
            txt.setColor(i == 0 ? darker(col) : 0xFF37474F);
            c.drawText(lines[i], cx, y, txt);
            y += lh;
        }
    }

    private static int darker(int c) {
        int r = (int) (((c >> 16) & 0xff) * 0.7f), g = (int) (((c >> 8) & 0xff) * 0.7f), b = (int) ((c & 0xff) * 0.7f);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** The label as a picture, for the PDF: the bitmap and its size in page units. */
    static Bitmap labelBitmap(Marks.Stamp s, float mm, boolean pub, float[] outSize) {
        String[] lines = labelLines(s, mm, pub);
        float th = labelSize(s, lines);
        txt.setTypeface(Typeface.DEFAULT_BOLD);
        txt.setTextSize(th);
        float w = 0;
        for (String l : lines) w = Math.max(w, txt.measureText(l));
        w *= 1.08f;
        float h = th * 1.25f * lines.length + th * 0.3f;
        float k = Math.min(8f, 1400f / Math.max(w, 1f));
        Bitmap b = Bitmap.createBitmap(Math.max(1, (int) (w * k)), Math.max(1, (int) (h * k)), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.scale(k, k);
        drawLabel(c, s, lines, w / 2, h / 2, color(s));
        outSize[0] = w;
        outSize[1] = h;
        return b;
    }

    /** Is (px, py) on a room's edge or its label (so the drawing inside stays free to work on)? */
    static boolean grab(Marks.Stamp s, float px, float py, float tol, boolean whole) {
        android.graphics.RectF r = s.rect;
        if (px < r.left - tol || px > r.right + tol || py < r.top - tol || py > r.bottom + tol) return false;
        float[] p = outline(s);
        if (p != null) {
            boolean near = false;
            for (int i = 0, n = p.length; i < n; i += 2) {
                int j = (i + 2) % n;
                if (segDist(px, py, p[i], p[i + 1], p[j], p[j + 1]) < tol) near = true;
            }
            if (near) return true;
            if (!contains(s, px, py)) return false;
            if (whole) return true;
        } else {
            if (whole) return true;
            boolean nearEdge = px < r.left + tol || px > r.right - tol || py < r.top + tol || py > r.bottom - tol;
            if (nearEdge) return true;
        }
        String[] lines = {typeName(s.sym), "000.0 m\u00B2", "00.0 kW"};
        float th = labelSize(s, lines);
        float[] ce = centre(s);
        return Math.abs(px - ce[0]) < Math.max(th * 4, tol) && Math.abs(py - ce[1]) < Math.max(th * 2.2f, tol);
    }

    // ---- the schedule (PDF / Excel) ----

    static final String[] HEADS = {"Room", "Type", "Area m\u00B2", "People", "Load kW", "TR", "Supply L/s",
            "Fresh air L/s", "Exhaust L/s", "Indoor unit", "Copper", "WSFU", "CW", "DFU", "Drain", "Groups"};

    /** where: what goes before each room's name (its floor / page), or null. */
    static List<String[]> table(List<Marks.Stamp> rooms, float[] mm, String[] where, boolean pub) {
        ArrayList<String[]> out = new ArrayList<>();
        for (int i = 0; i < rooms.size(); i++) {
            Marks.Stamp s = rooms.get(i);
            R r = calc(s, mm[i], pub);
            String name = s.text == null || s.text.trim().isEmpty() ? typeName(s.sym) : s.text.trim();
            if (where != null && where[i] != null) name = where[i] + " \u00B7 " + name;
            out.add(new String[]{name, typeName(s.sym), f1(r.area), String.valueOf(r.people),
                    r.cooled ? f2(r.kw()) : "", r.cooled ? f2(r.tr()) : "", r.cooled ? f0(r.sa) : "",
                    r.fa > 0 ? f0(r.fa) : "", r.ex > 0 ? f0(r.ex) : "",
                    r.units > 0 ? (r.units > 1 ? r.units + " \u00D7 " : "") + f1(r.unitKw) + " kW" : "",
                    r.cu, r.wsfu > 0 ? f1(r.wsfu) : "", r.cw, r.dfu > 0 ? f0(r.dfu) : "", r.dr, groupsOf(s)});
        }
        return out;
    }

    static String groupsOf(Marks.Stamp s) {
        StringBuilder b = new StringBuilder();
        for (String g : new String[]{s.gAc, s.gWs, s.gDr}) if (!g.isEmpty()) b.append(b.length() > 0 ? " " : "").append(g);
        return b.toString();
    }

    /** Every group's totals, system by system: {group, summary}. */
    static List<String[]> groupTotals(List<Marks.Stamp> rooms, float[] mm, boolean pub) {
        ArrayList<String[]> out = new ArrayList<>();
        for (int sys = G_AC; sys <= G_DR; sys++) {
            for (String g : groups(rooms, sys)) {
                String[] two = groupSummary(rooms, mm, pub, sys, g).split("\n");
                out.add(new String[]{two[0], two.length > 1 ? two[1] : ""});
            }
        }
        return out;
    }

    static List<String[]> totals(List<Marks.Stamp> rooms, float[] mm, boolean pub) {
        Total t = total(rooms, mm, pub);
        ArrayList<String[]> l = new ArrayList<>();
        l.add(new String[]{"Rooms", String.valueOf(t.rooms)});
        l.add(new String[]{"Floor area", f1(t.area) + " m\u00B2"});
        l.add(new String[]{"People", String.valueOf(t.people)});
        l.add(new String[]{"Cooling load", f1(t.kw()) + " kW  \u00B7  " + f1(t.tr()) + " TR  \u00B7  "
                + f0(t.watts * 3.412f) + " BTU/h"});
        if (t.units > 0) {
            l.add(new String[]{"Indoor units", t.units + "  (" + f1(t.unitKw) + " kW in total)"});
            l.add(new String[]{"VRF outdoor", "\u2248 " + outdoorHp(t.unitKw) + " HP  (main copper " + mainCu(t.unitKw) + ")"});
            l.add(new String[]{"AC condensate main", cdp(t.units)});
        }
        l.add(new String[]{"Fresh air", f0(t.fa) + " L/s"});
        if (t.ex > 0) l.add(new String[]{"Exhaust", f0(t.ex) + " L/s"});
        if (t.wsfu > 0) {
            float q = flowLps(t.wsfu);
            l.add(new String[]{"Cold water", f1(t.wsfu) + " WSFU  \u00B7  " + f2(q) + " L/s  \u00B7  main " + waterPipe(q, 25)});
        }
        if (t.dfu > 0) l.add(new String[]{"Drainage", f0(t.dfu) + " DFU  \u00B7  main " + drainMain(t.dfu, t.wc)});
        return l;
    }

    static final String METHOD = "Quick method: W/m\u00B2 by room type (UAE summer) + people; supply air 400 cfm/TR; "
            + "fresh air ASHRAE 62.1; water Hunter's curve (IPC, flush tanks), \u2264 1.5 m/s; drainage IPC DFU tables. "
            + "Preliminary figures \u2014 check against a full load calculation.";

    static void writePdf(OutputStream os, List<Marks.Stamp> rooms, String title, float[] mm, String[] where, boolean pub) throws Exception {
        PdfDocument doc = new PdfDocument();
        final int W = 842, H = 595, M = 30;
        float[] cw = {86, 64, 36, 32, 36, 28, 40, 42, 40, 52, 58, 32, 30, 28, 34, 44};
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setTextSize(7.5f);
        tp.setColor(0xFF202124);
        Paint bold = new Paint(tp);
        bold.setTypeface(Typeface.DEFAULT_BOLD);
        Paint head = new Paint(bold);
        head.setColor(0xFF5F6368);
        Paint rule = new Paint();
        rule.setColor(0xFFDADCE0);
        rule.setStrokeWidth(0.5f);
        String date = new java.text.SimpleDateFormat("dd MMM yyyy", Locale.ENGLISH).format(new java.util.Date());
        List<String[]> rows = table(rooms, mm, where, pub);
        int pageNo = 0;
        float y = 0;
        PdfDocument.Page page = null;
        Canvas c = null;
        for (int i = 0; i <= rows.size(); i++) {
            if (page == null || y > H - M - 20) {
                if (page != null) doc.finishPage(page);
                page = doc.startPage(new PdfDocument.PageInfo.Builder(W, H, ++pageNo).create());
                c = page.getCanvas();
                Paint t = new Paint(bold);
                t.setTextSize(16);
                c.drawText("Loads & services schedule", M, M + 12, t);
                Paint sub = new Paint(tp);
                sub.setColor(0xFF5F6368);
                sub.setTextSize(8.5f);
                c.drawText(title + "   \u00B7   " + (pub ? "public building" : "villa / private") + "   \u00B7   " + date
                        + (pageNo > 1 ? "   \u00B7   continued" : ""), M, M + 28, sub);
                y = M + 48;
                float x = M;
                for (int k = 0; k < HEADS.length; k++) {
                    c.drawText(HEADS[k], x, y, head);
                    x += cw[k];
                }
                y += 5;
                c.drawLine(M, y, W - M, y, rule);
                y += 11;
            }
            if (i == rows.size()) break;
            String[] r = rows.get(i);
            float x = M;
            for (int k = 0; k < r.length; k++) {
                c.drawText(fit(r[k], tp, cw[k] - 4), x, y, k == 0 ? bold : tp);
                x += cw[k];
            }
            y += 4;
            c.drawLine(M, y, W - M, y, rule);
            y += 10;
        }
        // totals
        List<String[]> tot = totals(rooms, mm, pub);
        if (y + tot.size() * 13 + 50 > H - M) {
            doc.finishPage(page);
            page = doc.startPage(new PdfDocument.PageInfo.Builder(W, H, ++pageNo).create());
            c = page.getCanvas();
            y = M + 10;
        }
        y += 10;
        Paint t2 = new Paint(bold);
        t2.setTextSize(11);
        c.drawText("Totals", M, y, t2);
        y += 16;
        Paint tv = new Paint(tp);
        tv.setTextSize(9);
        Paint tb = new Paint(tv);
        tb.setTypeface(Typeface.DEFAULT_BOLD);
        for (String[] r : tot) {
            c.drawText(r[0], M, y, tb);
            c.drawText(r[1], M + 130, y, tv);
            y += 13;
        }
        List<String[]> gt = groupTotals(rooms, mm, pub);
        if (!gt.isEmpty()) {
            if (y + gt.size() * 24 + 40 > H - M) {
                doc.finishPage(page);
                page = doc.startPage(new PdfDocument.PageInfo.Builder(W, H, ++pageNo).create());
                c = page.getCanvas();
                y = M + 10;
            }
            y += 10;
            c.drawText("Groups", M, y, t2);
            y += 16;
            for (String[] r : gt) {
                c.drawText(r[0], M, y, tb);
                c.drawText(fit(r[1], tv, W - 2 * M - 130), M + 130, y, tv);
                y += 14;
            }
        }
        y += 8;
        Paint n = new Paint(tp);
        n.setColor(0xFF5F6368);
        c.drawText(fit(METHOD, n, W - 2 * M), M, y, n);
        if (unscaled(mm)) {
            Paint w = new Paint(tp);
            w.setColor(0xFFB3261E);
            c.drawText("A page has no scale: areas and loads need it (Scale tool).", M, y + 12, w);
        }
        doc.finishPage(page);
        doc.writeTo(os);
        doc.close();
    }

    private static String fit(String s, Paint p, float w) {
        if (s == null) return "";
        if (p.measureText(s) <= w) return s;
        while (s.length() > 1 && p.measureText(s + "\u2026") > w) s = s.substring(0, s.length() - 1);
        return s + "\u2026";
    }

    static boolean unscaled(float[] mm) {
        for (float v : mm) if (v <= 0) return true;
        return false;
    }

    static void writeXlsx(OutputStream os, List<Marks.Stamp> rooms, String title, float[] mm, String[] where, boolean pub) throws Exception {
        ArrayList<String[]> all = new ArrayList<>();
        all.add(new String[]{"Loads & services schedule \u2013 " + title + " (" + (pub ? "public building" : "villa / private") + ")"});
        if (unscaled(mm)) all.add(new String[]{"A page has no scale: areas and loads need it (Scale tool)."});
        all.add(new String[0]);
        all.add(HEADS);
        all.addAll(table(rooms, mm, where, pub));
        all.add(new String[0]);
        all.add(new String[]{"Totals"});
        all.addAll(totals(rooms, mm, pub));
        List<String[]> gt = groupTotals(rooms, mm, pub);
        if (!gt.isEmpty()) {
            all.add(new String[0]);
            all.add(new String[]{"Groups"});
            all.addAll(gt);
        }
        all.add(new String[0]);
        all.add(new String[]{METHOD});
        Qs.writeTable(os, "Loads", all, 3);
    }
}
