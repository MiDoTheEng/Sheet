package com.sheet.viewer;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;

/** Small things the app remembers: recent files, saved stamps, last page of each file. */
final class Store {
    private Store() {}

    private static SharedPreferences p(Context c) {
        return c.getSharedPreferences("sheet", Context.MODE_PRIVATE);
    }

    // ---- recent files: each entry is {uri, name} ----

    static ArrayList<String[]> recents(Context c) {
        ArrayList<String[]> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p(c).getString("recents", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new String[]{o.getString("u"), o.getString("n")});
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static void saveRecents(Context c, ArrayList<String[]> list) {
        JSONArray a = new JSONArray();
        try {
            for (String[] r : list) {
                JSONObject o = new JSONObject();
                o.put("u", r[0]);
                o.put("n", r[1]);
                a.put(o);
            }
        } catch (Exception ignored) {
        }
        p(c).edit().putString("recents", a.toString()).apply();
    }

    static void addRecent(Context c, String uri, String name) {
        ArrayList<String[]> list = recents(c);
        for (int i = list.size() - 1; i >= 0; i--) if (list.get(i)[0].equals(uri)) list.remove(i);
        list.add(0, new String[]{uri, name});
        while (list.size() > 15) list.remove(list.size() - 1);
        saveRecents(c, list);
    }

    static void removeRecent(Context c, String uri) {
        ArrayList<String[]> list = recents(c);
        for (int i = list.size() - 1; i >= 0; i--) if (list.get(i)[0].equals(uri)) list.remove(i);
        saveRecents(c, list);
    }

    // ---- saved stamps ----

    static final class SavedStamp {
        String text;
        int color;
        boolean boxed;
        boolean date;
        int tick; // 0 none, 1 green check, 2 red check, 3 red cross
    }

    static ArrayList<SavedStamp> stamps(Context c) {
        ArrayList<SavedStamp> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p(c).getString("stamps", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                SavedStamp s = new SavedStamp();
                s.text = o.getString("t");
                s.color = o.getInt("c");
                s.boxed = o.optBoolean("b", true);
                s.date = o.optBoolean("d", false);
                s.tick = o.optInt("tk", 0);
                out.add(s);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    static void saveStamps(Context c, ArrayList<SavedStamp> list) {
        JSONArray a = new JSONArray();
        try {
            for (SavedStamp s : list) {
                JSONObject o = new JSONObject();
                o.put("t", s.text);
                o.put("c", s.color);
                o.put("b", s.boxed);
                o.put("d", s.date);
                o.put("tk", s.tick);
                a.put(o);
            }
        } catch (Exception ignored) {
        }
        p(c).edit().putString("stamps", a.toString()).apply();
    }

    // ---- last page and last stamp colour ----

    static int lastPage(Context c, String key) {
        return p(c).getInt("page_" + key, 0);
    }

    static void setLastPage(Context c, String key, int page) {
        p(c).edit().putInt("page_" + key, page).apply();
    }

    /** Where the toolbar sits: 0 bottom, 1 top, 2 left, 3 right. */
    static int barPos(Context c) {
        return p(c).getInt("barPos", 0);
    }

    static void setBarPos(Context c, int pos) {
        p(c).edit().putInt("barPos", pos).apply();
    }

    static boolean tickBoxed(Context c) {
        return p(c).getBoolean("tickBoxed", true);
    }

    static void setTickBoxed(Context c, boolean v) {
        p(c).edit().putBoolean("tickBoxed", v).apply();
    }

    // ---- CAD drawings: hidden layers per file, and the black & white look ----

    /** Names of hidden layers for this drawing, or null if never chosen. */
    static ArrayList<String> cadHiddenLayers(Context c, String key) {
        String s = p(c).getString("cadLayers_" + key, null);
        if (s == null) return null;
        ArrayList<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(s);
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (Exception ignored) {
        }
        return out;
    }

    static void setCadHiddenLayers(Context c, String key, ArrayList<String> names) {
        JSONArray a = new JSONArray();
        for (String n : names) a.put(n);
        p(c).edit().putString("cadLayers_" + key, a.toString()).apply();
    }

    static boolean cadMono(Context c) {
        return p(c).getBoolean("cadMono", false);
    }

    static void setCadMono(Context c, boolean v) {
        p(c).edit().putBoolean("cadMono", v).apply();
    }

    /** Thickness level for shapes: 0 thin, 1 medium, 2 thick, 3 extra thick. */
    static int shapeLevel(Context c) {
        return p(c).getInt("shapeLevel", 1);
    }

    static void setShapeLevel(Context c, int v) {
        p(c).edit().putInt("shapeLevel", v).apply();
    }

    /** Dimensions in metres (true) or millimetres (false). */
    static boolean dimMetres(Context c) {
        return p(c).getBoolean("dimMetres", false);
    }

    static void setDimMetres(Context c, boolean v) {
        p(c).edit().putBoolean("dimMetres", v).apply();
    }

    static boolean ortho(Context c) {
        return p(c).getBoolean("ortho", false);
    }

    /** A system's chosen colour (kind 0 pipe, 1 duct); 0 = default. */
    static int sysColor(Context c, int kind, int sys) {
        return p(c).getInt("syscol_" + kind + "_" + sys, 0);
    }

    static void setSysColor(Context c, int kind, int sys, int color) {
        p(c).edit().putInt("syscol_" + kind + "_" + sys, color).apply();
    }

    /** Design: a public building (not a villa / private use), for fixture units. */
    static boolean designPublic(Context c) {
        return p(c).getBoolean("design_pub", false);
    }

    static void setDesignPublic(Context c, boolean v) {
        p(c).edit().putBoolean("design_pub", v).apply();
    }

    /** Design: wall thickness (mm) for the Walls tool; rooms by tapping inside walls (true) or dragging; spaces bounded by the drawing's lines too. */
    static int wallMm(Context c) {
        return p(c).getInt("wall_mm", 200);
    }

    static void setWallMm(Context c, int v) {
        p(c).edit().putInt("wall_mm", v).apply();
    }

    static int wallColor(Context c) {
        return p(c).getInt("wall_col", 0xFF37474F);
    }

    static void setWallColor(Context c, int v) {
        p(c).edit().putInt("wall_col", v).apply();
    }

    static boolean wallChain(Context c) {
        return p(c).getBoolean("wall_chain", true);
    }

    static void setWallChain(Context c, boolean v) {
        p(c).edit().putBoolean("wall_chain", v).apply();
    }

    static boolean wallBox(Context c) {
        return p(c).getBoolean("wall_box", false);
    }

    static void setWallBox(Context c, boolean v) {
        p(c).edit().putBoolean("wall_box", v).apply();
    }

    /** Design: a space closed by walls becomes a room by itself. */
    static boolean autoRooms(Context c) {
        return p(c).getBoolean("auto_rooms", true);
    }

    static void setAutoRooms(Context c, boolean v) {
        p(c).edit().putBoolean("auto_rooms", v).apply();
    }

    static boolean roomTap(Context c) {
        return p(c).getBoolean("room_tap", true);
    }

    static void setRoomTap(Context c, boolean v) {
        p(c).edit().putBoolean("room_tap", v).apply();
    }

    static boolean spaceLines(Context c) {
        return p(c).getBoolean("space_lines", false);
    }

    static void setSpaceLines(Context c, boolean v) {
        p(c).edit().putBoolean("space_lines", v).apply();
    }

    static int roomType(Context c) {
        return p(c).getInt("room_type", 0);
    }

    static void setRoomType(Context c, int v) {
        p(c).edit().putInt("room_type", v).apply();
    }

    /** Which kind of indoor unit the AC route puts in each room: 0 ducted, 1 cassette, 2 wall. */
    static int unitKind(Context c) {
        return p(c).getInt("unit_kind", 0);
    }

    static void setUnitKind(Context c, int v) {
        p(c).edit().putInt("unit_kind", v).apply();
    }

    /** The mode last chosen on the start screen: 0 draw, 1 design, -1 not yet. */
    static int homeMode(Context c) {
        return p(c).getInt("home_mode", -1);
    }

    static void setHomeMode(Context c, int v) {
        p(c).edit().putInt("home_mode", v).apply();
    }

    /** Review: the consultant's drawing paired with this file, its page and how it's laid over. */
    static String[] reviewRef(Context c, String fileKey) {
        String u = p(c).getString("ref_" + fileKey, null);
        if (u == null) return null;
        return new String[]{u, String.valueOf(p(c).getInt("refp_" + fileKey, 0)), p(c).getString("refm_" + fileKey, "")};
    }

    static void setReviewRef(Context c, String fileKey, String uri, int page, String matrix) {
        p(c).edit().putString("ref_" + fileKey, uri).putInt("refp_" + fileKey, page)
                .putString("refm_" + fileKey, matrix == null ? "" : matrix).apply();
    }

    static boolean ortho45(Context c) {
        return p(c).getBoolean("ortho45", false);
    }

    static void setOrtho45(Context c, boolean v) {
        p(c).edit().putBoolean("ortho45", v).apply();
    }

    static void setOrtho(Context c, boolean v) {
        p(c).edit().putBoolean("ortho", v).apply();
    }

    /** A pen has been used on this device (then fingers only move the drawing). */
    static boolean penSeen(Context c) {
        return p(c).getBoolean("penSeen", false);
    }

    static void setPenSeen(Context c, boolean v) {
        p(c).edit().putBoolean("penSeen", v).apply();
    }

    /** New pipes get a dimension automatically. */
    static boolean autoDim(Context c) {
        return p(c).getBoolean("autoDim", false);
    }

    static void setAutoDim(Context c, boolean v) {
        p(c).edit().putBoolean("autoDim", v).apply();
    }

    static int dimColor(Context c) {
        return p(c).getInt("dimColor", 0xFF1E88E5);
    }

    static void setDimColor(Context c, int v) {
        p(c).edit().putInt("dimColor", v).apply();
    }

    static int dimHead(Context c) {
        return p(c).getInt("dimHead", 0);
    }

    static void setDimHead(Context c, int v) {
        p(c).edit().putInt("dimHead", v).apply();
    }

    static int dateFormat(Context c) {
        return p(c).getInt("dateFormat", 0);
    }

    static void setDateFormat(Context c, int i) {
        p(c).edit().putInt("dateFormat", i).apply();
    }

    static boolean dateBoxed(Context c) {
        return p(c).getBoolean("dateBoxed", true);
    }

    static void setDateBoxed(Context c, boolean v) {
        p(c).edit().putBoolean("dateBoxed", v).apply();
    }

    static float[] toolPanelPos(Context c) {
        if (!p(c).contains("toolX")) return null;
        return new float[]{p(c).getFloat("toolX", 0), p(c).getFloat("toolY", 0)};
    }

    static void setToolPanelPos(Context c, float x, float y) {
        p(c).edit().putFloat("toolX", x).putFloat("toolY", y).apply();
    }

    static float[] panelPos(Context c) {
        if (!p(c).contains("panelX")) return null;
        return new float[]{p(c).getFloat("panelX", 0), p(c).getFloat("panelY", 0)};
    }

    static void setPanelPos(Context c, float x, float y) {
        p(c).edit().putFloat("panelX", x).putFloat("panelY", y).apply();
    }

    static boolean siteHintShown(Context c) {
        return p(c).getBoolean("siteHint2", false);
    }

    static void setSiteHintShown(Context c) {
        p(c).edit().putBoolean("siteHint2", true).apply();
    }

    static int stampColor(Context c) {
        return p(c).getInt("stampColor", 0xFFE53935);
    }

    static void setStampColor(Context c, int color) {
        p(c).edit().putInt("stampColor", color).apply();
    }
}
