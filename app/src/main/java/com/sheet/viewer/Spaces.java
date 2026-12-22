package com.sheet.viewer;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;

import java.util.ArrayList;
import java.util.List;

/**
 * Finds the space you tap inside: everything reachable from that point without crossing a wall
 * (and, if asked, the drawing's own lines, with door openings closed), traced into an outline.
 */
final class Spaces {
    private Spaces() {}

    static final class Found {
        /** The outline on the page (x, y pairs) and a point well inside it for the label. */
        float[] poly;
        float lx, ly;
        String err;
    }

    /**
     * walls: the drawn walls. drawing: the page drawn at k px per page unit (null = walls only).
     * gapU: door openings up to twice this (page units) are closed when the drawing is used.
     */
    /** What stops a space: the walls, and (if given) the drawing's lines with door gaps closed. */
    private static final class Barrier {
        int w, h, g;
        boolean[] wall, lines, block;
    }

    private static Barrier barrier(List<Marks.Stroke> walls, Bitmap drawing, float pw, float ph, float k, float gapU) {
        Barrier B = new Barrier();
        int w = Math.max(8, Math.round(pw * k)), h = Math.max(8, Math.round(ph * k));
        B.w = w;
        B.h = h;
        Bitmap wb = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        wb.eraseColor(Color.WHITE);
        Canvas c = new Canvas(wb);
        c.scale(k, k);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setColor(Color.BLACK);
        p.setStrokeCap(Paint.Cap.SQUARE);
        p.setStrokeJoin(Paint.Join.MITER);
        for (Marks.Stroke s : walls) {
            p.setStrokeWidth(Math.max(s.width, 2.2f / k));
            for (int i = 2; i + 1 < s.n; i += 2) c.drawLine(s.pts[i - 2], s.pts[i - 1], s.pts[i], s.pts[i + 1], p);
        }
        B.wall = dark(wb, 200);
        wb.recycle();
        B.block = B.wall;
        if (drawing != null) {
            B.lines = dark(drawing, 150);
            B.g = Math.max(1, Math.round(gapU * k));
            boolean[] grown = grow(B.lines, w, h, B.g);
            final boolean[] bl = new boolean[w * h];
            final boolean[] wl = B.wall;
            parallel(h, (a, b) -> {
                for (int i = a * w; i < b * w; i++) bl[i] = wl[i] || grown[i];
            });
            B.block = bl;
        }
        return B;
    }

    /**
     * Every room at once: each closed space inside the walls bigger than minAreaU (page units\u00B2),
     * traced on every core. Spaces open to the page edge (the outside) are left out.
     */
    static List<Found> findAll(List<Marks.Stroke> walls, Bitmap drawing, float pw, float ph, float k, float gapU, float minAreaU) {
        final Barrier B = barrier(walls, drawing, pw, ph, k, gapU);
        final int w = B.w, h = B.h;
        final int[] lab = new int[w * h];
        ArrayList<int[]> comps = new ArrayList<>(); // id, count, x0, y0, x1, y1, seed
        int id = 0;
        float minPx = minAreaU * k * k;
        for (int i = 0; i < lab.length; i++) {
            if (B.block[i] || lab[i] != 0) continue;
            id++;
            int[] info = label(B.block, lab, w, h, i % w, i / w, id);
            if (info[5] == 1 || info[0] < minPx) continue; // touches the page edge, or too small
            comps.add(new int[]{id, info[0], info[1], info[2], info[3], info[4], i});
        }
        final ArrayList<Found> out = new ArrayList<>();
        final Found[] res = new Found[comps.size()];
        final ArrayList<int[]> cs = comps;
        parallel(cs.size(), (a, b) -> {
            for (int q = a; q < b; q++) res[q] = one(B, lab, cs.get(q), k);
        }, 1);
        for (Found f : res) if (f != null && f.poly != null) out.add(f);
        return out;
    }

    /** One labelled space, traced in its own little box. */
    private static Found one(Barrier B, int[] lab, int[] c, float k) {
        int w = B.w, h = B.h, m = B.g + 2;
        int x0 = Math.max(0, c[2] - m), y0 = Math.max(0, c[3] - m), x1 = Math.min(w - 1, c[4] + m), y1 = Math.min(h - 1, c[5] + m);
        int bw = x1 - x0 + 1, bh = y1 - y0 + 1;
        boolean[] in = new boolean[bw * bh];
        for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) in[(y - y0) * bw + (x - x0)] = lab[y * w + x] == c[0];
        int sx = c[6] % w - x0, sy = c[6] / w - y0;
        if (B.g > 0) {
            boolean[] back = grow(in, bw, bh, B.g);
            boolean[] notIn = new boolean[bw * bh];
            for (int y = 0; y < bh; y++) {
                for (int x = 0; x < bw; x++) {
                    int li = (y + y0) * w + (x + x0), i = y * bw + x;
                    boolean v = back[i] && !B.wall[li] && !B.lines[li];
                    notIn[i] = !v;
                }
            }
            boolean[] keep = new boolean[bw * bh];
            fill(notIn, keep, bw, bh, sx, sy);
            in = keep;
        }
        List<int[]> loop = trace(in, bw, bh);
        if (loop.size() < 4) return null;
        List<int[]> simple = simplify(loop, 1.3);
        if (simple.size() < 3) simple = loop;
        Found f = new Found();
        f.poly = new float[simple.size() * 2];
        for (int i = 0; i < simple.size(); i++) {
            f.poly[i * 2] = (simple.get(i)[0] + x0 + 0.5f) / k;
            f.poly[i * 2 + 1] = (simple.get(i)[1] + y0 + 0.5f) / k;
        }
        int[] d = deepest(in, bw, bh);
        f.lx = (d[0] + x0 + 0.5f) / k;
        f.ly = (d[1] + y0 + 0.5f) / k;
        return f;
    }

    /** Labels the open space around (sx, sy) with id: {count, x0, y0, x1, y1, touches the edge}. */
    private static int[] label(boolean[] block, int[] lab, int w, int h, int sx, int sy, int id) {
        int[] stack = new int[1 << 14];
        int sp = 0, count = 0, x0 = sx, y0 = sy, x1 = sx, y1 = sy;
        boolean edge = false;
        stack[sp++] = sy * w + sx;
        while (sp > 0) {
            int i = stack[--sp];
            if (lab[i] != 0 || block[i]) continue;
            int y = i / w, x = i % w, l = x, r = x;
            while (l > 0 && !block[y * w + l - 1] && lab[y * w + l - 1] == 0) l--;
            while (r < w - 1 && !block[y * w + r + 1] && lab[y * w + r + 1] == 0) r++;
            if (l == 0 || r == w - 1 || y == 0 || y == h - 1) edge = true;
            for (int xx = l; xx <= r; xx++) lab[y * w + xx] = id;
            count += r - l + 1;
            x0 = Math.min(x0, l);
            x1 = Math.max(x1, r);
            y0 = Math.min(y0, y);
            y1 = Math.max(y1, y);
            for (int ny = y - 1; ny <= y + 1; ny += 2) {
                if (ny < 0 || ny >= h) continue;
                boolean run = false;
                for (int xx = l; xx <= r; xx++) {
                    int j = ny * w + xx;
                    boolean open = !block[j] && lab[j] == 0;
                    if (open && !run) {
                        if (sp == stack.length) stack = java.util.Arrays.copyOf(stack, stack.length * 2);
                        stack[sp++] = j;
                    }
                    run = open;
                }
            }
        }
        return new int[]{count, x0, y0, x1, y1, edge ? 1 : 0};
    }

    static Found find(List<Marks.Stroke> walls, Bitmap drawing, float pw, float ph, float k, float px, float py, float gapU) {
        Found f = new Found();
        Barrier B = barrier(walls, drawing, pw, ph, k, gapU);
        int w = B.w, h = B.h;
        boolean[] wall = B.wall, lines = B.lines, block = B.block;
        int g = B.g;
        int sx = Math.round(px * k), sy = Math.round(py * k);
        if (sx < 0 || sy < 0 || sx >= w || sy >= h) {
            f.err = "Tap inside the drawing";
            return f;
        }
        if (block[sy * w + sx]) {
            // on a wall or a line: look a little around for open floor
            int[] o = nearestOpen(block, w, h, sx, sy, Math.max(4, g + 3));
            if (o == null) {
                f.err = "That's on a wall \u2014 tap in the middle of the room";
                return f;
            }
            sx = o[0];
            sy = o[1];
        }
        boolean[] in = new boolean[w * h];
        int count = fill(block, in, w, h, sx, sy);
        if (count < 0) {
            f.err = "The walls around there aren't closed \u2014 draw the missing wall (or close the door opening)";
            return f;
        }
        if (count < 30) {
            f.err = "That space is too small";
            return f;
        }
        if (g > 0) {
            // give back what closing the doors took from the edges, but not past a real line
            boolean[] back = grow(in, w, h, g);
            for (int i = 0; i < in.length; i++) in[i] = back[i] && !wall[i] && !lines[i];
            // keep only the part joined to where it was tapped
            boolean[] keep = new boolean[w * h];
            boolean[] notIn = new boolean[w * h];
            for (int i = 0; i < in.length; i++) notIn[i] = !in[i];
            fill(notIn, keep, w, h, sx, sy);
            in = keep;
        }
        List<int[]> loop = trace(in, w, h);
        if (loop.size() < 4) {
            f.err = "Couldn't trace that space";
            return f;
        }
        List<int[]> simple = simplify(loop, 1.3);
        if (simple.size() < 3) simple = loop;
        f.poly = new float[simple.size() * 2];
        for (int i = 0; i < simple.size(); i++) {
            f.poly[i * 2] = (simple.get(i)[0] + 0.5f) / k;
            f.poly[i * 2 + 1] = (simple.get(i)[1] + 0.5f) / k;
        }
        int[] lab = deepest(in, w, h);
        f.lx = (lab[0] + 0.5f) / k;
        f.ly = (lab[1] + 0.5f) / k;
        return f;
    }

    // ---- every core of the device ----

    static final int CORES = Math.max(1, Runtime.getRuntime().availableProcessors());
    private static final java.util.concurrent.ExecutorService POOL =
            java.util.concurrent.Executors.newFixedThreadPool(CORES, r -> {
                Thread t = new Thread(r, "sheet-cpu");
                t.setDaemon(true);
                return t;
            });

    interface Range {
        void run(int from, int to);
    }

    /** Splits 0..n into one band per core and runs them side by side. */
    static void parallel(int n, Range job) {
        parallel(n, job, 64);
    }

    /** minEach: the least work worth a thread. Already on a worker: run here (no waiting on ourselves). */
    static void parallel(int n, Range job, int minEach) {
        if (n <= 0) return;
        int parts = "sheet-cpu".equals(Thread.currentThread().getName()) ? 1 : Math.min(CORES, Math.max(1, n / minEach));
        if (parts == 1) {
            job.run(0, n);
            return;
        }
        ArrayList<java.util.concurrent.Future<?>> fs = new ArrayList<>();
        for (int i = 0; i < parts; i++) {
            final int a = (int) ((long) n * i / parts), b = (int) ((long) n * (i + 1) / parts);
            fs.add(POOL.submit(() -> job.run(a, b)));
        }
        for (java.util.concurrent.Future<?> f : fs) {
            try {
                f.get();
            } catch (Exception e) {
                throw new RuntimeException(e.getCause() != null ? e.getCause() : e);
            }
        }
    }

    /**
     * How sharp to work, from the memory there is: the long side of the page in pixels
     * (about 16 bytes go to each pixel along the way).
     */
    static int longSide(float pw, float ph) {
        Runtime rt = Runtime.getRuntime();
        long free = rt.maxMemory() - (rt.totalMemory() - rt.freeMemory());
        double px = free * 0.45 / 16.0;
        double aspect = Math.max(pw, ph) / Math.max(1f, Math.min(pw, ph));
        int side = (int) Math.sqrt(px * aspect);
        return Math.max(1600, Math.min(4600, side));
    }

    static boolean[] dark(Bitmap b, int under) {
        final int w = b.getWidth(), h = b.getHeight();
        final boolean[] d = new boolean[w * h];
        parallel(h, (from, to) -> {
            int[] row = new int[w];
            for (int y = from; y < to; y++) {
                b.getPixels(row, 0, w, 0, y, w, 1);
                for (int x = 0; x < w; x++) {
                    int c = row[x];
                    int lum = (((c >> 16) & 0xff) * 3 + ((c >> 8) & 0xff) * 6 + (c & 0xff)) / 10;
                    d[y * w + x] = lum < under;
                }
            }
        });
        return d;
    }

    /** Grows the set by r in every direction (a square), on every core. */
    static boolean[] grow(boolean[] m, int w, int h, int r) {
        final boolean[] t = new boolean[m.length];
        parallel(h, (from, to) -> {
            for (int y = from; y < to; y++) {
                int o = y * w, cnt = 0;
                for (int x = -r; x < w + r; x++) {
                    int add = x + r, rem = x - r - 1;
                    if (add < w && add >= 0 && m[o + add]) cnt++;
                    if (rem >= 0 && rem < w && m[o + rem]) cnt--;
                    if (x >= 0 && x < w) t[o + x] = cnt > 0;
                }
            }
        });
        final boolean[] out = new boolean[m.length];
        parallel(w, (from, to) -> {
            for (int x = from; x < to; x++) {
                int cnt = 0;
                for (int y = -r; y < h + r; y++) {
                    int add = y + r, rem = y - r - 1;
                    if (add < h && add >= 0 && t[add * w + x]) cnt++;
                    if (rem >= 0 && rem < h && t[rem * w + x]) cnt--;
                    if (y >= 0 && y < h) out[y * w + x] = cnt > 0;
                }
            }
        });
        return out;
    }

    private static int[] nearestOpen(boolean[] block, int w, int h, int sx, int sy, int r) {
        for (int d = 1; d <= r; d++) {
            for (int dy = -d; dy <= d; dy++) {
                for (int dx = -d; dx <= d; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != d) continue;
                    int x = sx + dx, y = sy + dy;
                    if (x >= 0 && y >= 0 && x < w && y < h && !block[y * w + x]) return new int[]{x, y};
                }
            }
        }
        return null;
    }

    /** Scan-line fill of the open pixels from (sx, sy). Returns the count, or -1 if it reaches the page edge. */
    private static int fill(boolean[] block, boolean[] in, int w, int h, int sx, int sy) {
        int[] stack = new int[1 << 16];
        int sp = 0, count = 0;
        boolean edge = false;
        stack[sp++] = sy * w + sx;
        while (sp > 0) {
            int i = stack[--sp];
            int y = i / w, x = i % w;
            if (in[i] || block[i]) continue;
            int l = x, r = x;
            while (l > 0 && !block[y * w + l - 1] && !in[y * w + l - 1]) l--;
            while (r < w - 1 && !block[y * w + r + 1] && !in[y * w + r + 1]) r++;
            if (l == 0 || r == w - 1 || y == 0 || y == h - 1) edge = true;
            for (int xx = l; xx <= r; xx++) {
                in[y * w + xx] = true;
                count++;
            }
            for (int ny = y - 1; ny <= y + 1; ny += 2) {
                if (ny < 0 || ny >= h) continue;
                boolean run = false;
                for (int xx = l; xx <= r; xx++) {
                    int j = ny * w + xx;
                    boolean open = !block[j] && !in[j];
                    if (open && !run) {
                        if (sp == stack.length) stack = java.util.Arrays.copyOf(stack, stack.length * 2);
                        stack[sp++] = j;
                    }
                    run = open;
                }
            }
        }
        return edge ? -1 : count;
    }

    private static final int[] DX = {-1, -1, 0, 1, 1, 1, 0, -1}, DY = {0, -1, -1, -1, 0, 1, 1, 1};

    private static int dirOf(int dx, int dy) {
        for (int d = 0; d < 8; d++) if (DX[d] == dx && DY[d] == dy) return d;
        return 0;
    }

    /** The outer edge of the set (Moore neighbour tracing), clockwise, in pixels. */
    private static List<int[]> trace(boolean[] in, int w, int h) {
        ArrayList<int[]> out = new ArrayList<>();
        int start = -1;
        for (int i = 0; i < in.length; i++) {
            if (in[i]) {
                start = i;
                break;
            }
        }
        if (start < 0) return out;
        int sx = start % w, sy = start / w, x = sx, y = sy, b = 0; // came from the west (outside)
        out.add(new int[]{x, y});
        int max = 4 * (w + h) * 8;
        for (int steps = 0; steps < max; steps++) {
            int found = -1;
            for (int i = 1; i <= 8; i++) {
                int d = (b + i) % 8, nx = x + DX[d], ny = y + DY[d];
                if (nx >= 0 && ny >= 0 && nx < w && ny < h && in[ny * w + nx]) {
                    found = d;
                    break;
                }
            }
            if (found < 0) break;
            int prev = (found + 7) % 8;
            int nx = x + DX[found], ny = y + DY[found];
            int ox = x + DX[prev], oy = y + DY[prev];
            b = dirOf(Math.max(-1, Math.min(1, ox - nx)), Math.max(-1, Math.min(1, oy - ny)));
            x = nx;
            y = ny;
            if (x == sx && y == sy) break;
            out.add(new int[]{x, y});
        }
        return out;
    }

    /** Douglas–Peucker on a closed loop. */
    private static List<int[]> simplify(List<int[]> loop, double tol) {
        int n = loop.size();
        // split at the point farthest from the first
        int far = 0;
        double best = -1;
        for (int i = 0; i < n; i++) {
            double d = Math.hypot(loop.get(i)[0] - loop.get(0)[0], loop.get(i)[1] - loop.get(0)[1]);
            if (d > best) {
                best = d;
                far = i;
            }
        }
        boolean[] keep = new boolean[n + 1];
        keep[0] = keep[far] = keep[n] = true;
        ArrayList<int[]> ext = new ArrayList<>(loop);
        ext.add(loop.get(0));
        dp(ext, 0, far, tol, keep);
        dp(ext, far, n, tol, keep);
        ArrayList<int[]> out = new ArrayList<>();
        for (int i = 0; i < n; i++) if (keep[i]) out.add(loop.get(i));
        return out;
    }

    private static void dp(List<int[]> p, int a, int b, double tol, boolean[] keep) {
        if (b <= a + 1) return;
        double ax = p.get(a)[0], ay = p.get(a)[1], bx = p.get(b)[0], by = p.get(b)[1];
        double len = Math.hypot(bx - ax, by - ay);
        int idx = -1;
        double best = tol;
        for (int i = a + 1; i < b; i++) {
            double x = p.get(i)[0], y = p.get(i)[1];
            double d = len == 0 ? Math.hypot(x - ax, y - ay) : Math.abs((bx - ax) * (ay - y) - (ax - x) * (by - ay)) / len;
            if (d > best) {
                best = d;
                idx = i;
            }
        }
        if (idx < 0) return;
        keep[idx] = true;
        dp(p, a, idx, tol, keep);
        dp(p, idx, b, tol, keep);
    }

    /** The pixel farthest from the space's edge (chamfer distance): where the label fits best. */
    private static int[] deepest(boolean[] in, int w, int h) {
        int[] d = new int[w * h];
        final int INF = 1 << 28;
        for (int i = 0; i < d.length; i++) d[i] = in[i] ? INF : 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                if (d[i] == 0) continue;
                int v = d[i];
                if (x > 0) v = Math.min(v, d[i - 1] + 3);
                if (y > 0) v = Math.min(v, d[i - w] + 3);
                if (x > 0 && y > 0) v = Math.min(v, d[i - w - 1] + 4);
                if (x < w - 1 && y > 0) v = Math.min(v, d[i - w + 1] + 4);
                if (x == 0 || y == 0 || x == w - 1 || y == h - 1) v = Math.min(v, 3);
                d[i] = v;
            }
        }
        int best = -1, bi = 0;
        for (int y = h - 1; y >= 0; y--) {
            for (int x = w - 1; x >= 0; x--) {
                int i = y * w + x;
                if (d[i] == 0) continue;
                int v = d[i];
                if (x < w - 1) v = Math.min(v, d[i + 1] + 3);
                if (y < h - 1) v = Math.min(v, d[i + w] + 3);
                if (x < w - 1 && y < h - 1) v = Math.min(v, d[i + w + 1] + 4);
                if (x > 0 && y < h - 1) v = Math.min(v, d[i + w - 1] + 4);
                d[i] = v;
                if (v > best) {
                    best = v;
                    bi = i;
                }
            }
        }
        return new int[]{bi % w, bi / w};
    }
}
