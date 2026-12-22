package com.sheet.viewer;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import com.tom_roush.pdfbox.text.TextPosition;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Review: the contractor's drawing against the consultant's, all on the device.
 * <ul>
 * <li>the two laid over each other: lines only the contractor has in red, lines only the
 * consultant has in blue, and the areas where they differ;</li>
 * <li>the writing compared: sizes, capacities and tags that changed, went or came;</li>
 * <li>a check against the Design rooms: unit capacities shown in each room against its load;</li>
 * <li>review comments (red clouds) and the comment sheet.</li>
 * </ul>
 */
final class Review {
    private Review() {}

    static final int RED = 0xFFE53935, BLUE = 0xFF1E88E5;
    /** Tags of review comments start with this. */
    static final String TAG = "RC-";

    static File copy(Context c, Uri u, String name) throws Exception {
        File f = new File(c.getCacheDir(), name);
        try (InputStream in = c.getContentResolver().openInputStream(u);
             FileOutputStream out = new FileOutputStream(f)) {
            if (in == null) throw new java.io.IOException("can't read the file");
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        return f;
    }

    /** Page count and the size of one page (points). */
    static float[] info(File f, int page) throws Exception {
        try (ParcelFileDescriptor pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer r = new PdfRenderer(pfd)) {
            int p = Math.max(0, Math.min(r.getPageCount() - 1, page));
            try (PdfRenderer.Page pg = r.openPage(p)) {
                return new float[]{r.getPageCount(), pg.getWidth(), pg.getHeight()};
            }
        }
    }

    /** A page drawn on white into a W x H picture, m taking page points to pixels. */
    static Bitmap render(File f, int page, int w, int h, Matrix m) throws Exception {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        b.eraseColor(Color.WHITE);
        try (ParcelFileDescriptor pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer r = new PdfRenderer(pfd);
             PdfRenderer.Page pg = r.openPage(Math.max(0, Math.min(r.getPageCount() - 1, page)))) {
            pg.render(b, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
        }
        return b;
    }

    // ---- the overlay ----

    static final class Area {
        final RectF r = new RectF();
        int add, miss;

        String what() {
            if (add > miss * 3) return "Only on the contractor's drawing (added or moved)";
            if (miss > add * 3) return "Only on the consultant's drawing (missing or moved)";
            return "Changed";
        }
    }

    static final class Diff {
        Bitmap overlay, ghost;
        /** Pixels per page unit. */
        float k;
        final ArrayList<Area> areas = new ArrayList<>();
    }

    private static boolean[] dark(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        boolean[] d = new boolean[w * h];
        int[] row = new int[w];
        for (int y = 0; y < h; y++) {
            b.getPixels(row, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x++) {
                int c = row[x];
                int lum = (((c >> 16) & 0xff) * 3 + ((c >> 8) & 0xff) * 6 + (c & 0xff)) / 10;
                d[y * w + x] = lum < 170;
            }
        }
        return d;
    }

    /** Grows the dark pixels by r in every direction (a square), so small shifts don't count. */
    private static boolean[] grow(boolean[] m, int w, int h, int r) {
        boolean[] t = new boolean[m.length];
        for (int y = 0; y < h; y++) {
            int o = y * w, cnt = 0;
            for (int x = -r; x < w + r; x++) {
                int add = x + r, rem = x - r - 1;
                if (add < w && add >= 0 && m[o + add]) cnt++;
                if (rem >= 0 && rem < w && m[o + rem]) cnt--;
                if (x >= 0 && x < w) t[o + x] = cnt > 0;
            }
        }
        boolean[] out = new boolean[m.length];
        for (int x = 0; x < w; x++) {
            int cnt = 0;
            for (int y = -r; y < h + r; y++) {
                int add = y + r, rem = y - r - 1;
                if (add < h && add >= 0 && t[add * w + x]) cnt++;
                if (rem >= 0 && rem < h && t[rem * w + x]) cnt--;
                if (y >= 0 && y < h) out[y * w + x] = cnt > 0;
            }
        }
        return out;
    }

    /**
     * Lays the consultant's page (file b, page bp; t takes its points onto the contractor's page)
     * over the contractor's (file a, page ap, cw x ch points) and finds what differs.
     */
    static Diff diff(File a, int ap, float cw, float ch, File b, int bp, Matrix t, int longSide) throws Exception {
        Diff d = new Diff();
        float k = longSide / Math.max(cw, ch);
        d.k = k;
        int w = Math.max(1, Math.round(cw * k)), h = Math.max(1, Math.round(ch * k));
        Matrix ma = new Matrix();
        ma.setScale(k, k);
        Bitmap A = render(a, ap, w, h, ma);
        boolean[] da = Spaces.dark(A, 170);
        A.recycle();
        Matrix mb = new Matrix(t);
        mb.postScale(k, k);
        Bitmap B = render(b, bp, w, h, mb);
        boolean[] db = Spaces.dark(B, 170);
        B.recycle();
        int tol = Math.max(2, Math.round(longSide / 1100f));
        boolean[] na = Spaces.grow(da, w, h, tol), nb = Spaces.grow(db, w, h, tol);
        Bitmap ov = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Bitmap gh = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        int g = Math.max(8, longSide / 160);
        int gw = (w + g - 1) / g, gh2 = (h + g - 1) / g;
        int[] add = new int[gw * gh2], miss = new int[gw * gh2];
        int[] row = new int[w], grow = new int[w];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                int c = 0;
                if (da[i] && !nb[i]) {
                    c = 0xE0E53935;
                    add[(y / g) * gw + x / g]++;
                } else if (db[i] && !na[i]) {
                    c = 0xE01E88E5;
                    miss[(y / g) * gw + x / g]++;
                }
                row[x] = c;
                grow[x] = db[i] ? 0xA01E88E5 : 0;
            }
            ov.setPixels(row, 0, w, 0, y, w, 1);
            gh.setPixels(grow, 0, w, 0, y, w, 1);
        }
        d.overlay = ov;
        d.ghost = gh;
        // areas: cells with enough differing ink, joined with their neighbours
        int min = Math.max(4, g / 2);
        boolean[] on = new boolean[gw * gh2];
        for (int i = 0; i < on.length; i++) on[i] = add[i] + miss[i] >= min;
        boolean[] seen = new boolean[on.length];
        int[] stack = new int[on.length];
        for (int s = 0; s < on.length; s++) {
            if (!on[s] || seen[s]) continue;
            int sp = 0;
            stack[sp++] = s;
            seen[s] = true;
            int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = -1, y1 = -1, sa = 0, sm = 0;
            while (sp > 0) {
                int c = stack[--sp];
                int cx = c % gw, cy = c / gw;
                x0 = Math.min(x0, cx);
                y0 = Math.min(y0, cy);
                x1 = Math.max(x1, cx);
                y1 = Math.max(y1, cy);
                sa += add[c];
                sm += miss[c];
                for (int dy = -2; dy <= 2; dy++) {
                    for (int dx = -2; dx <= 2; dx++) {
                        int nx = cx + dx, ny = cy + dy;
                        if (nx < 0 || ny < 0 || nx >= gw || ny >= gh2) continue;
                        int n = ny * gw + nx;
                        if (on[n] && !seen[n]) {
                            seen[n] = true;
                            stack[sp++] = n;
                        }
                    }
                }
            }
            if (sa + sm < min * 3) continue;
            Area ar = new Area();
            ar.r.set(x0 * g / k, y0 * g / k, (x1 + 1) * g / k, (y1 + 1) * g / k);
            ar.add = sa;
            ar.miss = sm;
            d.areas.add(ar);
        }
        java.util.Collections.sort(d.areas, (p, q) -> Integer.compare(q.add + q.miss, p.add + p.miss));
        while (d.areas.size() > 80) d.areas.remove(d.areas.size() - 1);
        return d;
    }

    /** Where the consultant's page sits at first: scaled to the contractor's page width. */
    static Matrix fit(float rw, float rh, float cw, float ch) {
        Matrix m = new Matrix();
        float s = Math.min(cw / rw, ch / rh);
        m.setScale(s, s);
        return m;
    }

    /** The move, turn and scale that take b1 to a1 and b2 to a2. */
    static Matrix twoPoints(float[] a1, float[] a2, float[] b1, float[] b2) {
        double vax = a2[0] - a1[0], vay = a2[1] - a1[1], vbx = b2[0] - b1[0], vby = b2[1] - b1[1];
        double lb = Math.hypot(vbx, vby);
        if (lb < 1e-3) return null;
        float s = (float) (Math.hypot(vax, vay) / lb);
        float deg = (float) Math.toDegrees(Math.atan2(vay, vax) - Math.atan2(vby, vbx));
        Matrix m = new Matrix();
        m.setTranslate(-b1[0], -b1[1]);
        m.postRotate(deg);
        m.postScale(s, s);
        m.postTranslate(a1[0], a1[1]);
        return m;
    }

    // ---- the writing ----

    static final int T_SIZE = 0, T_CAP = 1, T_TAG = 2, T_OTHER = 3;

    static final class Tok {
        String s, n;
        final RectF r = new RectF();
        int cls;
        boolean used;
    }

    private static final Pattern SIZE = Pattern.compile("(?i)(\u00D8|\u2300|\u2205|DN|DIA)\\s*\\d+|\\d+(\\.\\d+)?\\s*MM|\\d+(-\\d+)?/\\d+\"|\\d+\\s*[xX\u00D7]\\s*\\d+");
    private static final Pattern CAP = Pattern.compile("(?i)\\d+(\\.\\d+)?\\s*(KW|BTU(/H(R)?)?|TR|HP|CFM|L/S|LPS|GPM)\\b");
    private static final Pattern TAGP = Pattern.compile("(?i)^[A-Z]{1,5}[-.]?\\d{1,4}[A-Z]?$");

    static int classify(String n) {
        if (CAP.matcher(n).find()) return T_CAP;
        if (SIZE.matcher(n).find()) return T_SIZE;
        if (TAGP.matcher(n).matches()) return T_TAG;
        return T_OTHER;
    }

    static String norm(String s) {
        return s.toUpperCase(Locale.ROOT).replace(" ", "").replace("\u2300", "\u00D8").replace("\u2205", "\u00D8")
                .replace("DIA", "\u00D8");
    }

    /** The words on one PDF page with where they are (page points, y down). */
    static List<Tok> words(Context ctx, File f, int page) throws Exception {
        PDFBoxResourceLoader.init(ctx.getApplicationContext());
        final ArrayList<Tok> out = new ArrayList<>();
        try (PDDocument doc = PDDocument.load(f)) {
            PDFTextStripper st = new PDFTextStripper() {
                @Override
                protected void writeString(String text, List<TextPosition> tp) {
                    int start = -1;
                    for (int i = 0; i <= tp.size(); i++) {
                        boolean sp = i == tp.size() || tp.get(i).getUnicode() == null
                                || tp.get(i).getUnicode().trim().isEmpty();
                        if (!sp && start < 0) start = i;
                        if (sp && start >= 0) {
                            StringBuilder b = new StringBuilder();
                            Tok t = new Tok();
                            float x0 = Float.MAX_VALUE, y0 = Float.MAX_VALUE, x1 = -Float.MAX_VALUE, y1 = -Float.MAX_VALUE;
                            for (int j = start; j < i; j++) {
                                TextPosition p = tp.get(j);
                                b.append(p.getUnicode());
                                float x = p.getXDirAdj(), y = p.getYDirAdj();
                                x0 = Math.min(x0, x);
                                x1 = Math.max(x1, x + p.getWidthDirAdj());
                                y0 = Math.min(y0, y - p.getHeightDir());
                                y1 = Math.max(y1, y);
                            }
                            t.s = b.toString();
                            t.n = norm(t.s);
                            t.cls = classify(t.n);
                            t.r.set(x0, y0, x1, y1);
                            if (t.n.length() <= 24) out.add(t);
                            start = -1;
                        }
                    }
                }
            };
            st.setSortByPosition(true);
            st.setStartPage(page + 1);
            st.setEndPage(page + 1);
            st.getText(doc);
        }
        return out;
    }

    static final class Finding {
        String text;
        final RectF r = new RectF();
        int kind; // 0 drawing, 1 writing, 2 calculation

        Finding(String t, RectF at, int k) {
            text = t;
            r.set(at);
            kind = k;
        }
    }

    /** Sizes, capacities and tags that differ between the two (the consultant's moved by t). */
    static List<Finding> compareText(List<Tok> con, List<Tok> ref, Matrix t, float radius) {
        ArrayList<Finding> out = new ArrayList<>();
        for (Tok c : con) c.used = false;
        float[] p = new float[4];
        ArrayList<Tok> moved = new ArrayList<>();
        for (Tok r : ref) {
            if (r.cls == T_OTHER) continue;
            Tok m = new Tok();
            m.s = r.s;
            m.n = r.n;
            m.cls = r.cls;
            p[0] = r.r.left;
            p[1] = r.r.top;
            p[2] = r.r.right;
            p[3] = r.r.bottom;
            t.mapPoints(p);
            m.r.set(Math.min(p[0], p[2]), Math.min(p[1], p[3]), Math.max(p[0], p[2]), Math.max(p[1], p[3]));
            moved.add(m);
        }
        // the same words in the same place first
        for (Tok r : moved) {
            Tok best = nearest(con, r, radius, true);
            if (best != null) {
                best.used = true;
                r.used = true;
            }
        }
        for (Tok r : moved) {
            if (r.used) continue;
            Tok best = nearest(con, r, radius, false);
            RectF at = new RectF(r.r);
            if (best != null) {
                best.used = true;
                at.union(best.r);
                out.add(new Finding(kindName(r.cls) + ": consultant " + r.s + "  \u2192  contractor " + best.s, at, 1));
            } else {
                out.add(new Finding(kindName(r.cls) + " missing: " + r.s + " (on the consultant's drawing)", at, 1));
            }
        }
        for (Tok c : con) {
            if (c.used || c.cls == T_OTHER) continue;
            out.add(new Finding(kindName(c.cls) + " added: " + c.s + " (not on the consultant's drawing)", c.r, 1));
        }
        return out;
    }

    private static String kindName(int cls) {
        return cls == T_SIZE ? "Size" : cls == T_CAP ? "Capacity" : "Tag";
    }

    private static Tok nearest(List<Tok> in, Tok r, float radius, boolean same) {
        Tok best = null;
        float bd = radius;
        for (Tok c : in) {
            if (c.used || c.cls != r.cls) continue;
            if (same && !c.n.equals(r.n)) continue;
            float d = (float) Math.hypot(c.r.centerX() - r.r.centerX(), c.r.centerY() - r.r.centerY());
            if (d <= bd) {
                bd = d;
                best = c;
            }
        }
        return best;
    }

    // ---- against the Design rooms ----

    private static final Pattern CAPV = Pattern.compile("(?i)(\\d+(\\.\\d+)?)\\s*(KW|BTU(/H(R)?)?|TR|HP)\\b");

    /** A capacity written on the drawing, in kW (0 = not one). */
    static float kw(String n) {
        Matcher m = CAPV.matcher(n);
        if (!m.find()) return 0;
        float v;
        try {
            v = Float.parseFloat(m.group(1));
        } catch (Exception e) {
            return 0;
        }
        String u = m.group(3).toUpperCase(Locale.ROOT);
        if (u.startsWith("BTU")) return v / 3412f;
        if (u.equals("TR")) return v * 3.517f;
        if (u.equals("HP")) return v * 2.8f;
        return v;
    }

    static List<Finding> check(List<Marks.Stamp> rooms, List<Tok> con, float mm, boolean pub) {
        ArrayList<Finding> out = new ArrayList<>();
        for (Marks.Stamp s : rooms) {
            Design.R r = Design.calc(s, mm, pub);
            String name = s.text == null || s.text.trim().isEmpty() ? Design.typeName(s.sym) : s.text.trim();
            if (r.cooled && r.kw() > 0) {
                float got = 0;
                for (Tok t : con) {
                    if (t.cls == T_CAP && Design.contains(s, t.r.centerX(), t.r.centerY())) got += kw(t.n);
                }
                if (got <= 0) {
                    out.add(new Finding(name + ": needs " + Design.f1(r.kw()) + " kW, no unit capacity written in the room", s.rect, 2));
                } else if (got < r.kw() * 0.95f) {
                    out.add(new Finding(name + ": needs " + Design.f1(r.kw()) + " kW, the drawing gives " + Design.f1(got)
                            + " kW (" + Design.f0((1 - got / r.kw()) * 100) + "% short)", s.rect, 2));
                } else if (got > r.kw() * 1.6f) {
                    out.add(new Finding(name + ": " + Design.f1(got) + " kW for a " + Design.f1(r.kw())
                            + " kW load \u2014 oversized? (improvement)", s.rect, 2));
                }
            }
            if (r.hasWc) {
                for (Tok t : con) {
                    if (t.cls != T_SIZE || !Design.contains(s, t.r.centerX(), t.r.centerY())) continue;
                    int d = dia(t.n);
                    if (d > 0 && d < 100 && d >= 65) {
                        out.add(new Finding(name + ": " + t.s + " in a room with a WC \u2014 the WC drain needs \u00D8100 (check which pipe it is)", t.r, 2));
                    }
                }
            }
        }
        return out;
    }

    private static int dia(String n) {
        Matcher m = Pattern.compile("(?:\u00D8|DN)(\\d+)|(\\d+)MM").matcher(n);
        if (!m.find()) return 0;
        try {
            return Integer.parseInt(m.group(1) != null ? m.group(1) : m.group(2));
        } catch (Exception e) {
            return 0;
        }
    }

    // ---- comments ----

    /** A review comment: a red cloud around the place, the comment in its note. */
    static Marks.Stamp cloud(RectF at, String text, int no, float minSide) {
        Marks.Stamp s = new Marks.Stamp();
        s.kind = Marks.Stamp.RECT;
        s.cloud = true;
        s.color = RED;
        RectF r = new RectF(at);
        float pad = Math.max(minSide * 0.25f, Math.max(r.width(), r.height()) * 0.12f);
        r.inset(-pad, -pad);
        if (r.width() < minSide) r.inset(-(minSide - r.width()) / 2, 0);
        if (r.height() < minSide) r.inset(0, -(minSide - r.height()) / 2);
        s.rect.set(r);
        s.lw = Math.max(minSide * 0.05f, 0.6f);
        s.note = text;
        s.tag = TAG + no;
        return s;
    }

    static boolean isComment(Marks.Item it) {
        return it instanceof Marks.Stamp && ((Marks.Stamp) it).cloud && ((Marks.Stamp) it).tag != null
                && ((Marks.Stamp) it).tag.startsWith(TAG);
    }

    private static final Paint tagP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint tagBg = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** The comment's number, in a red tab on its cloud's top-left corner. */
    static void drawTag(Canvas c, Marks.Stamp s) {
        float th = Math.max(s.lw * 5f, Math.min(s.rect.width(), s.rect.height()) * 0.12f);
        tagP.setTextSize(th);
        tagP.setTypeface(Typeface.DEFAULT_BOLD);
        tagP.setColor(Color.WHITE);
        tagP.setTextAlign(Paint.Align.LEFT);
        float w = tagP.measureText(s.tag) + th * 0.6f;
        tagBg.setColor(RED);
        float x = s.rect.left, y = s.rect.top - th * 1.35f;
        c.drawRoundRect(x, y, x + w, y + th * 1.3f, th * 0.3f, th * 0.3f, tagBg);
        c.drawText(s.tag, x + th * 0.3f, y + th * 1.0f, tagP);
    }

    static Bitmap tagBitmap(Marks.Stamp s, float[] outWH) {
        float th = Math.max(s.lw * 5f, Math.min(s.rect.width(), s.rect.height()) * 0.12f);
        tagP.setTextSize(th);
        tagP.setTypeface(Typeface.DEFAULT_BOLD);
        float w = tagP.measureText(s.tag) + th * 0.6f, h = th * 1.3f;
        float k = Math.min(10f, 400f / Math.max(w, 1f));
        Bitmap b = Bitmap.createBitmap(Math.max(1, (int) (w * k)), Math.max(1, (int) (h * k)), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.scale(k, k);
        Marks.Stamp t = new Marks.Stamp();
        t.tag = s.tag;
        t.lw = s.lw;
        t.rect.set(0, th * 1.35f, Math.max(s.rect.width(), w), th * 1.35f + Math.max(s.rect.height(), h));
        drawTag(c, t);
        outWH[0] = w;
        outWH[1] = h;
        return b;
    }

    static final class Entry {
        Marks.Stamp s;
        int page;
    }

    /** The comment sheet: no., sheet, comment, a picture of the place, contractor's reply. */
    static void writeSheet(OutputStream os, List<Entry> es, String title, File pdf, boolean excel) throws Exception {
        if (excel) {
            ArrayList<String[]> rows = new ArrayList<>();
            rows.add(new String[]{"Review comments \u2013 " + title});
            rows.add(new String[0]);
            rows.add(new String[]{"No.", "Page", "Comment", "Contractor's reply", "Status"});
            for (Entry e : es) rows.add(new String[]{e.s.tag, String.valueOf(e.page + 1), e.s.note, "", "Open"});
            Qs.writeTable(os, "Comments", rows, 2);
            return;
        }
        PdfDocument doc = new PdfDocument();
        final int W = 595, H = 842, M = 36;
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setTextSize(9.5f);
        t.setColor(0xFF202124);
        Paint b = new Paint(t);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        Paint dim = new Paint(t);
        dim.setColor(0xFF5F6368);
        dim.setTextSize(8.5f);
        Paint rule = new Paint();
        rule.setColor(0xFFDADCE0);
        Paint red = new Paint(Paint.ANTI_ALIAS_FLAG);
        red.setColor(RED);
        red.setStyle(Paint.Style.STROKE);
        red.setStrokeWidth(1.6f);
        String date = new java.text.SimpleDateFormat("dd MMM yyyy", Locale.ENGLISH).format(new java.util.Date());
        ParcelFileDescriptor pfd = pdf != null ? ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY) : null;
        PdfRenderer rr = pfd != null ? new PdfRenderer(pfd) : null;
        int no = 0;
        float y = 0;
        PdfDocument.Page page = null;
        Canvas c = null;
        final float picW = 200, picH = 130;
        try {
            for (Entry e : es) {
                float need = picH + 18;
                if (page == null || y + need > H - M) {
                    if (page != null) doc.finishPage(page);
                    page = doc.startPage(new PdfDocument.PageInfo.Builder(W, H, ++no).create());
                    c = page.getCanvas();
                    Paint ti = new Paint(b);
                    ti.setTextSize(16);
                    c.drawText("Review comments", M, M + 12, ti);
                    c.drawText(fit(title + "   \u00B7   " + date, dim, W - 2 * M), M, M + 28, dim);
                    y = M + 46;
                }
                c.drawText(e.s.tag + "   \u00B7   page " + (e.page + 1), M, y, b);
                // the place, from the drawing
                float px = M, py = y + 8;
                if (rr != null && e.page < rr.getPageCount()) {
                    try (PdfRenderer.Page pg = rr.openPage(e.page)) {
                        RectF r = new RectF(e.s.rect);
                        float side = Math.max(r.width() / picW, r.height() / picH) * 1.25f;
                        float cx = r.centerX(), cy = r.centerY();
                        int bw = (int) (picW * 3), bh = (int) (picH * 3);
                        Bitmap bm = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
                        bm.eraseColor(Color.WHITE);
                        Matrix m = new Matrix();
                        float k = 3f / side;
                        m.setTranslate(-(cx - picW * side / 2), -(cy - picH * side / 2));
                        m.postScale(k, k);
                        pg.render(bm, null, m, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                        c.drawBitmap(bm, null, new RectF(px, py, px + picW, py + picH), null);
                        bm.recycle();
                        float rx = (r.left - (cx - picW * side / 2)) / side, ry = (r.top - (cy - picH * side / 2)) / side;
                        c.drawRect(px + rx, py + ry, px + rx + r.width() / side, py + ry + r.height() / side, red);
                    } catch (Throwable ignored) {
                    }
                }
                Paint fr = new Paint(rule);
                fr.setStyle(Paint.Style.STROKE);
                c.drawRect(px, py, px + picW, py + picH, fr);
                float tx = M + picW + 14, tw = W - M - tx;
                float ly = py + 10;
                for (String line : wrap(e.s.note == null ? "" : e.s.note, t, tw)) {
                    c.drawText(line, tx, ly, t);
                    ly += 12;
                    if (ly > py + picH - 34) break;
                }
                c.drawText("Contractor's reply:", tx, py + picH - 20, dim);
                c.drawLine(tx, py + picH - 4, W - M, py + picH - 4, rule);
                y = py + picH + 18;
            }
            if (page == null) {
                page = doc.startPage(new PdfDocument.PageInfo.Builder(W, H, 1).create());
                page.getCanvas().drawText("No comments yet.", M, M + 20, t);
            }
            doc.finishPage(page);
            doc.writeTo(os);
        } finally {
            doc.close();
            if (rr != null) rr.close();
            if (pfd != null) pfd.close();
        }
    }

    private static List<String> wrap(String s, Paint p, float w) {
        ArrayList<String> out = new ArrayList<>();
        for (String para : s.split("\n")) {
            StringBuilder line = new StringBuilder();
            for (String word : para.split(" ")) {
                String tryS = line.length() == 0 ? word : line + " " + word;
                if (p.measureText(tryS) > w && line.length() > 0) {
                    out.add(line.toString());
                    line = new StringBuilder(word);
                } else {
                    line = new StringBuilder(tryS);
                }
            }
            out.add(line.toString());
        }
        return out;
    }

    private static String fit(String s, Paint p, float w) {
        if (p.measureText(s) <= w) return s;
        while (s.length() > 1 && p.measureText(s + "\u2026") > w) s = s.substring(0, s.length() - 1);
        return s + "\u2026";
    }
}
