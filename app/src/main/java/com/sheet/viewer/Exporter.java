package com.sheet.viewer;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;

import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.font.PDFont;
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
import com.tom_roush.pdfbox.pdmodel.graphics.blend.BlendMode;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB;
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import com.tom_roush.pdfbox.util.Matrix;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;

/**
 * Writes the marks into the PDF itself. Pen lines stay as real lines (sharp at any zoom);
 * signatures and stamps go in as pictures. The drawing underneath is not touched.
 */
final class Exporter {
    private Exporter() {}

    /** Builds the marked-up PDF as a temporary file inside the app. */
    static File build(Context ctx, Uri src, Marks marks, boolean schedule, String title) throws Exception {
        PDFBoxResourceLoader.init(ctx.getApplicationContext());
        File tmp = new File(ctx.getCacheDir(), "export.pdf");
        try (InputStream in = ctx.getContentResolver().openInputStream(src);
             PDDocument doc = PDDocument.load(in, MemoryUsageSetting.setupTempFileOnly())) {
            applyMarks(ctx, doc, marks);
            if (schedule) addSchedule(doc, marks, title);
            doc.save(tmp);
        }
        return tmp;
    }

    /**
     * Turns a DXF drawing into a PDF (real vector lines, so it stays sharp and prints well)
     * with the marks on top. Hidden layers stay hidden.
     */
    static File buildCad(Context ctx, DxfDoc d, Marks marks, String title) throws Exception {
        PDFBoxResourceLoader.init(ctx.getApplicationContext());
        File tmp = new File(ctx.getCacheDir(), "export.pdf");
        try (PDDocument doc = new PDDocument(MemoryUsageSetting.setupTempFileOnly())) {
            PDPage page = new PDPage(new PDRectangle(d.pageW, d.pageH));
            doc.addPage(page);
            PDFont font = null;
            try {
                File f = new File("/system/fonts/Roboto-Regular.ttf");
                if (f.exists()) font = PDType0Font.load(doc, f);
            } catch (Throwable ignored) {
            }
            if (font == null) font = PDType1Font.HELVETICA;
            try (PDPageContentStream cs = new PDPageContentStream(doc, page,
                    PDPageContentStream.AppendMode.OVERWRITE, true)) {
                cs.transform(new Matrix(1, 0, 0, -1, 0, d.pageH));
                d.writePdf(cs, font);
            }
            applyMarks(ctx, doc, marks);
            addSchedule(doc, marks, title);
            doc.save(tmp);
        }
        return tmp;
    }

    /** Adds "Site notes" pages listing every pipe, duct, fixture and piece of equipment. */
    private static boolean metresPref;

    private static void addSchedule(PDDocument doc, Marks marks, String title) throws Exception {
        ArrayList<Object[]> items = marks.siteItems();
        if (items.isEmpty()) return;
        boolean multi = doc.getNumberOfPages() > 1;
        for (Bitmap b : Mep.schedulePages(items, title, multi, marks, metresPref)) {
            PDPage pg = new PDPage(PDRectangle.A4);
            doc.addPage(pg);
            PDImageXObject img = LosslessFactory.createFromImage(doc, b);
            try (PDPageContentStream cs = new PDPageContentStream(doc, pg)) {
                cs.drawImage(img, 0, 0, PDRectangle.A4.getWidth(), PDRectangle.A4.getHeight());
            }
            b.recycle();
        }
    }

    /** A picture placed centred at (cx, cy), turned by ang radians, w by h page units. */
    private static void image(PDDocument doc, PDPageContentStream cs, Bitmap b, float cx, float cy,
                              float ang, float w, float h) throws Exception {
        PDImageXObject img = LosslessFactory.createFromImage(doc, b);
        cs.saveGraphicsState();
        cs.transform(Matrix.getTranslateInstance(cx, cy));
        if (ang != 0) cs.transform(Matrix.getRotateInstance(ang, 0, 0));
        cs.transform(new Matrix(1, 0, 0, -1, -w / 2, h / 2));
        cs.drawImage(img, 0, 0, w, h);
        cs.restoreGraphicsState();
        b.recycle();
    }

    private static void rgb(PDPageContentStream cs, int color, boolean stroke) throws Exception {
        float r = ((color >> 16) & 255) / 255f, g = ((color >> 8) & 255) / 255f, b = (color & 255) / 255f;
        if (stroke) cs.setStrokingColor(r, g, b);
        else cs.setNonStrokingColor(r, g, b);
    }

    /** A pipe or duct: real vector lines, with its label as a picture. */
    private static void run(PDDocument doc, PDPageContentStream cs, Marks.Run r, int num) throws Exception {
        if (r.points() < 2) return;
        int color = r.color();
        cs.saveGraphicsState();
        cs.setLineCapStyle(1);
        cs.setLineJoinStyle(1);
        if (r.kind == Marks.Run.DUCT && r.flex) {
            java.util.List<float[]> g = Mep.flexGeometry(r);
            float[] ol = g.get(0);
            cs.saveGraphicsState();
            PDExtendedGraphicsState gs = new PDExtendedGraphicsState();
            gs.setNonStrokingAlphaConstant(0.17f);
            cs.setGraphicsStateParameters(gs);
            rgb(cs, color, false);
            cs.moveTo(ol[0], ol[1]);
            for (int i = 2; i + 1 < ol.length; i += 2) cs.lineTo(ol[i], ol[i + 1]);
            cs.closePath();
            cs.fill();
            cs.restoreGraphicsState();
            rgb(cs, color, true);
            float lw = Math.max(r.w * 0.07f, r.th * 0.09f);
            cs.setLineWidth(lw);
            for (int s = 1; s <= 2; s++) {
                float[] e = g.get(s);
                cs.moveTo(e[0], e[1]);
                for (int i = 2; i + 1 < e.length; i += 2) cs.lineTo(e[i], e[i + 1]);
                cs.stroke();
            }
            // end collars with clamp bands
            for (float[] col : Mep.flexCollars(r)) {
                cs.setNonStrokingColor(1f, 1f, 1f);
                cs.moveTo(col[0], col[1]);
                cs.lineTo(col[2], col[3]);
                cs.lineTo(col[4], col[5]);
                cs.lineTo(col[6], col[7]);
                cs.closePath();
                cs.fill();
                rgb(cs, color, true);
                cs.moveTo(col[0], col[1]);
                cs.lineTo(col[2], col[3]);
                cs.lineTo(col[4], col[5]);
                cs.lineTo(col[6], col[7]);
                cs.closePath();
                cs.moveTo(col[8], col[9]);
                cs.lineTo(col[10], col[11]);
                cs.stroke();
            }
            cs.setLineWidth(lw * 0.6f);
            for (int i = 3; i < g.size(); i++) {
                float[] l = g.get(i);
                cs.moveTo(l[0], l[1]);
                cs.lineTo(l[2], l[3]);
            }
            cs.stroke();
        } else if (r.kind == Marks.Run.DUCT) {
            float[][] e = Mep.ductEdges(r.pts, r.n, r.w / 2);
            cs.saveGraphicsState();
            PDExtendedGraphicsState gs = new PDExtendedGraphicsState();
            gs.setNonStrokingAlphaConstant(0.2f);
            cs.setGraphicsStateParameters(gs);
            rgb(cs, color, false);
            ductPath(cs, e, r.n);
            cs.fill();
            cs.restoreGraphicsState();
            rgb(cs, color, true);
            cs.setLineJoinStyle(0);
            cs.setLineWidth(Math.max(r.w * 0.1f, r.th * 0.12f));
            ductPath(cs, e, r.n);
            cs.stroke();
        } else {
            // a pipe: two lines its diameter apart, lightly filled
            float[][] e = Mep.ductEdges(r.pts, r.n, r.w / 2);
            cs.saveGraphicsState();
            PDExtendedGraphicsState gs = new PDExtendedGraphicsState();
            gs.setNonStrokingAlphaConstant(0.15f);
            cs.setGraphicsStateParameters(gs);
            rgb(cs, color, false);
            ductPath(cs, e, r.n);
            cs.fill();
            cs.restoreGraphicsState();
            rgb(cs, color, true);
            float lw = Math.max(r.w * 0.14f, r.th * 0.06f);
            cs.setLineWidth(lw);
            cs.setLineJoinStyle(0);
            cs.setLineCapStyle(0);
            if (Mep.PIPE_DASH[r.clampSys()]) {
                float d = Math.max(r.w * 1.6f, lw * 6);
                cs.setLineDashPattern(new float[]{d, d * 0.6f}, 0);
            }
            for (int s = 0; s < 2; s++) {
                cs.moveTo(e[s][0], e[s][1]);
                for (int i = 2; i + 1 < r.n; i += 2) cs.lineTo(e[s][i], e[s][i + 1]);
                cs.stroke();
            }
            cs.setLineDashPattern(new float[0], 0);
        }
        cs.restoreGraphicsState();
        float[] lp = Mep.runLabelPos(r, num);
        if (lp != null) {
            image(doc, cs, Mep.labelBitmap(r.label(), color, r.th, num, new float[]{lp[3], lp[4]}),
                    lp[0], lp[1], lp[2], lp[3], lp[4]);
        }
    }

    /** An elbow: a bend in the pipe, or a curved duct piece. */
    private static void fit(PDPageContentStream cs, Marks.Fit f) throws Exception {
        int color = f.color();
        if (f.type == Marks.Fit.TEE || f.type == Marks.Fit.CROSS) {
            cs.saveGraphicsState();
            cs.setNonStrokingColor(1f, 1f, 1f);
            for (float[] q : Mep.fitClear(f)) {
                cs.moveTo(q[0], q[1]);
                for (int i = 2; i + 1 < q.length; i += 2) cs.lineTo(q[i], q[i + 1]);
                cs.closePath();
            }
            cs.fill();
            cs.saveGraphicsState();
            PDExtendedGraphicsState tg = new PDExtendedGraphicsState();
            tg.setNonStrokingAlphaConstant(f.kind == Marks.Run.DUCT ? 0.2f : 0.15f);
            cs.setGraphicsStateParameters(tg);
            rgb(cs, color, false);
            for (float[] q : Mep.fitClear(f)) {
                cs.moveTo(q[0], q[1]);
                for (int i = 2; i + 1 < q.length; i += 2) cs.lineTo(q[i], q[i + 1]);
                cs.closePath();
            }
            cs.fill();
            cs.restoreGraphicsState();
            rgb(cs, color, false);
            for (float[] q : Mep.fitBlocks(f)) {
                cs.moveTo(q[0], q[1]);
                for (int i = 2; i + 1 < q.length; i += 2) cs.lineTo(q[i], q[i + 1]);
                cs.closePath();
            }
            cs.fill();
            cs.restoreGraphicsState();
            return;
        }
        if (f.type == Marks.Fit.TAKEOFF || f.type == Marks.Fit.REDUCER) {
            float[] o = f.type == Marks.Fit.REDUCER ? Mep.reducerOutline(f) : Mep.shoeOutline(f);
            cs.saveGraphicsState();
            PDExtendedGraphicsState gs = new PDExtendedGraphicsState();
            gs.setNonStrokingAlphaConstant(0.33f);
            cs.setGraphicsStateParameters(gs);
            rgb(cs, color, false);
            cs.moveTo(o[0], o[1]);
            for (int i = 2; i < o.length; i += 2) cs.lineTo(o[i], o[i + 1]);
            cs.closePath();
            cs.fill();
            cs.restoreGraphicsState();
            cs.saveGraphicsState();
            rgb(cs, color, true);
            cs.setLineJoinStyle(1);
            cs.setLineWidth(Math.max(f.w * 0.1f, f.th * 0.12f));
            cs.moveTo(o[0], o[1]);
            for (int i = 2; i < o.length; i += 2) cs.lineTo(o[i], o[i + 1]);
            cs.closePath();
            cs.stroke();
            cs.restoreGraphicsState();
            return;
        }
        cs.saveGraphicsState();
        cs.setLineCapStyle(1);
        cs.setLineJoinStyle(1);
        if (f.kind == Marks.Run.DUCT || f.kind == Marks.Run.PIPE) {
            float[] o = Mep.ductElbowOutline(f);
            cs.saveGraphicsState();
            PDExtendedGraphicsState gs = new PDExtendedGraphicsState();
            gs.setNonStrokingAlphaConstant(0.2f);
            cs.setGraphicsStateParameters(gs);
            rgb(cs, color, false);
            cs.moveTo(o[0], o[1]);
            for (int i = 2; i < o.length; i += 2) cs.lineTo(o[i], o[i + 1]);
            cs.closePath();
            cs.fill();
            cs.restoreGraphicsState();
            rgb(cs, color, true);
            cs.setLineWidth(Math.max(f.w * 0.1f, f.th * 0.12f));
            for (float rr : new float[]{f.r + f.w / 2, Math.max(0.01f, f.r - f.w / 2)}) {
                float[] a = Mep.arcPts(f, rr);
                cs.moveTo(a[0], a[1]);
                for (int i = 2; i < a.length; i += 2) cs.lineTo(a[i], a[i + 1]);
            }
            cs.stroke();
            rgb(cs, color, false);
            for (float[] q : Mep.elbowEnds(f)) {
                cs.moveTo(q[0], q[1]);
                for (int i = 2; i < q.length; i += 2) cs.lineTo(q[i], q[i + 1]);
                cs.closePath();
            }
            cs.fill();
        } else {
            rgb(cs, color, true);
            cs.setLineWidth(f.w);
            if (Mep.PIPE_DASH[f.clampSys()]) cs.setLineDashPattern(new float[]{f.w * 4f, f.w * 2.5f}, 0);
            float[] a = Mep.arcPts(f, f.r);
            cs.moveTo(a[0], a[1]);
            for (int i = 2; i < a.length; i += 2) cs.lineTo(a[i], a[i + 1]);
            cs.stroke();
        }
        cs.restoreGraphicsState();
    }

    private static void circle(PDPageContentStream cs, float x, float y, float r) throws Exception {
        float k = 0.5523f * r;
        cs.moveTo(x + r, y);
        cs.curveTo(x + r, y + k, x + k, y + r, x, y + r);
        cs.curveTo(x - k, y + r, x - r, y + k, x - r, y);
        cs.curveTo(x - r, y - k, x - k, y - r, x, y - r);
        cs.curveTo(x + k, y - r, x + r, y - k, x + r, y);
        cs.closePath();
    }

    private static void ductPath(PDPageContentStream cs, float[][] e, int n) throws Exception {
        cs.moveTo(e[0][0], e[0][1]);
        for (int i = 2; i < n; i += 2) cs.lineTo(e[0][i], e[0][i + 1]);
        for (int i = n - 2; i >= 0; i -= 2) cs.lineTo(e[1][i], e[1][i + 1]);
        cs.closePath();
    }

    private static String dimLabel(Context ctx, Marks marks, int page, Marks.Dim d) {
        if (!d.text.trim().isEmpty()) return d.text.trim();
        float mm = marks.scaleOf(page);
        return mm <= 0 ? "" : Marks.fmtLen(d.lengthPage() * mm, Store.dimMetres(ctx));
    }

    /** A dimension: real vector lines, with its text as a picture. */
    private static void dim(PDDocument doc, PDPageContentStream cs, Marks.Dim d, String text) throws Exception {
        float len = d.lengthPage();
        if (len <= 0) return;
        float[] DL = d.line();
        float X1 = DL[0], Y1 = DL[1], X2 = DL[2], Y2 = DL[3];
        cs.saveGraphicsState();
        rgb(cs, d.color, true);
        cs.setLineCapStyle(1);
        cs.setLineWidth(d.th * 0.09f);
        cs.moveTo(X1, Y1);
        cs.lineTo(X2, Y2);
        float[] ldl = Mep.leadLine(d);
        if (ldl != null) {
            cs.moveTo(ldl[0], ldl[1]);
            cs.lineTo(ldl[2], ldl[3]);
        }
        float ux = (X2 - X1) / len, uy = (Y2 - Y1) / len, nx = -uy, ny = ux;
        float t = d.th * 0.45f, e = d.th * 0.6f;
        float[] ext = Mep.extLines(d);
        if (ext != null) {
            for (int i = 0; i + 3 < ext.length; i += 4) {
                cs.moveTo(ext[i], ext[i + 1]);
                cs.lineTo(ext[i + 2], ext[i + 3]);
            }
        } else {
            for (int i = 0; i < 2; i++) {
                float x = i == 0 ? X1 : X2, y = i == 0 ? Y1 : Y2;
                cs.moveTo(x - nx * e, y - ny * e);
                cs.lineTo(x + nx * e, y + ny * e);
            }
        }
        cs.stroke();
        if (d.head == 1 || d.head == 2) {
            rgb(cs, d.color, false);
            for (int i = 0; i < 2; i++) {
                float x = i == 0 ? X1 : X2, y = i == 0 ? Y1 : Y2;
                if (d.head == 1) {
                    float dir = i == 0 ? 1 : -1;
                    float[] ar = Mep.arrowHead(x, y, ux * dir, uy * dir, d.th);
                    cs.moveTo(ar[0], ar[1]);
                    cs.lineTo(ar[2], ar[3]);
                    cs.lineTo(ar[4], ar[5]);
                    cs.closePath();
                } else {
                    float r = d.th * 0.22f, k = 0.5523f * r;
                    cs.moveTo(x + r, y);
                    cs.curveTo(x + r, y + k, x + k, y + r, x, y + r);
                    cs.curveTo(x - k, y + r, x - r, y + k, x - r, y);
                    cs.curveTo(x - r, y - k, x - k, y - r, x, y - r);
                    cs.curveTo(x + k, y - r, x + r, y - k, x + r, y);
                    cs.closePath();
                }
                cs.fill();
            }
        } else {
            cs.setLineWidth(d.th * 0.14f);
            for (int i = 0; i < 2; i++) {
                float x = i == 0 ? X1 : X2, y = i == 0 ? Y1 : Y2;
                cs.moveTo(x - (ux + nx) * t, y - (uy + ny) * t);
                cs.lineTo(x + (ux + nx) * t, y + (uy + ny) * t);
            }
            cs.stroke();
        }
        cs.restoreGraphicsState();
        if (!text.isEmpty()) {
            float[] lp = Mep.dimLabelPos(d, text);
            image(doc, cs, Mep.labelBitmap(text, d.color, d.th, 0, new float[]{lp[3], lp[4]}),
                    lp[0], lp[1], lp[2], lp[3], lp[4]);
        }
    }

    /** A fixture or piece of equipment, with its tag/size label under it. */
    private static void sym(PDDocument doc, PDPageContentStream cs, Marks.Stamp s, int num) throws Exception {
        image(doc, cs, Mep.symbolBitmap(s), s.rect.centerX(), s.rect.centerY(), 0,
                s.rect.width(), s.rect.height());
        String lab = Mep.symLabel(s);
        if (lab.isEmpty() && num == 0) return;
        float[] sz = Mep.labelSize(lab, s.th, num);
        float cx = s.rect.centerX(), cy = s.rect.centerY();
        if (s.rot != 0) {
            // level, under the item, as on screen
            cs.saveGraphicsState();
            cs.transform(Matrix.getTranslateInstance(cx, cy));
            cs.transform(Matrix.getRotateInstance(Math.toRadians(-s.rot), 0, 0));
            cs.transform(Matrix.getTranslateInstance(-cx, -cy));
        }
        image(doc, cs, Mep.labelBitmap(lab, s.color, s.th, num, sz), cx,
                cy + Mep.turnedHalfHeight(s) + s.th * 0.15f + sz[1] / 2, 0, sz[0], sz[1]);
        if (s.rot != 0) cs.restoreGraphicsState();
    }

    private static void applyMarks(Context ctx, PDDocument doc, Marks marks) throws Exception {
        metresPref = Store.dimMetres(ctx);
        {
            PDImageXObject sig = null;
            int num = 0; // note numbers run through the whole file, as on screen
            for (int index : marks.usedPages()) {
                if (index < 0 || index >= doc.getNumberOfPages()) continue;
                ArrayList<Marks.Item> items = marks.list(index);
                PDPage page = doc.getPage(index);
                PDRectangle box = page.getCropBox();
                int rot = ((page.getRotation() % 360) + 360) % 360;
                float w = box.getWidth(), h = box.getHeight();
                float llx = box.getLowerLeftX(), lly = box.getLowerLeftY();
                boolean side = rot == 90 || rot == 270;
                float shownW = side ? h : w, shownH = side ? w : h;
                float[] vs = marks.size(index);
                float kx = vs == null ? 1f : shownW / vs[0];
                float ky = vs == null ? 1f : shownH / vs[1];

                // From "page as shown, measured from its top-left" to the PDF's own coordinates.
                Matrix base;
                if (rot == 90) base = new Matrix(0, 1, 1, 0, llx, lly);
                else if (rot == 180) base = new Matrix(-1, 0, 0, 1, llx + w, lly);
                else if (rot == 270) base = new Matrix(0, -1, -1, 0, llx + w, lly + h);
                else base = new Matrix(1, 0, 0, -1, llx, lly + h);

                PDPageContentStream cs = new PDPageContentStream(doc, page,
                        PDPageContentStream.AppendMode.APPEND, true, true);
                try {
                    cs.saveGraphicsState();
                    cs.transform(base);
                    cs.transform(Matrix.getScaleInstance(kx, ky));
                    cs.setLineCapStyle(1);
                    cs.setLineJoinStyle(1);
                    for (Marks.Item it : items) {
                        int n = Marks.hasNote(it) ? ++num : 0;
                        if (it instanceof Marks.Stroke) {
                            if (((Marks.Stroke) it).wall) cs.setLineCapStyle(2);
                            stroke(cs, (Marks.Stroke) it);
                            if (((Marks.Stroke) it).wall) cs.setLineCapStyle(1);
                        } else if (it instanceof Marks.Dim) {
                            dim(doc, cs, (Marks.Dim) it, dimLabel(ctx, marks, index, (Marks.Dim) it));
                        } else if (it instanceof Marks.Fit) {
                            fit(cs, (Marks.Fit) it);
                        } else if (it instanceof Marks.Run) {
                            run(doc, cs, (Marks.Run) it, n);
                        } else {
                          Marks.Stamp stp = (Marks.Stamp) it;
                          float[] ld = Mep.leader(stp);
                          if (ld != null) {
                              cs.saveGraphicsState();
                              rgb(cs, stp.color, true);
                              rgb(cs, stp.color, false);
                              cs.setLineWidth(Math.max(0.6f, stp.rect.height() * 0.05f));
                              cs.setLineCapStyle(1);
                              cs.setLineJoinStyle(1);
                              cs.moveTo(ld[0], ld[1]);
                              cs.lineTo(ld[2], ld[3]);
                              cs.lineTo(ld[4], ld[5]);
                              cs.moveTo(ld[6], ld[7]);
                              cs.lineTo(ld[4], ld[5]);
                              cs.lineTo(ld[8], ld[9]);
                              cs.stroke();
                              cs.restoreGraphicsState();
                          }
                          boolean turned = stp.rot != 0;
                          if (turned) {
                              // Turn around the item's middle, the same way as on screen.
                              float cx = stp.rect.centerX(), cy = stp.rect.centerY();
                              cs.saveGraphicsState();
                              cs.transform(Matrix.getTranslateInstance(cx, cy));
                              cs.transform(Matrix.getRotateInstance(Math.toRadians(stp.rot), 0, 0));
                              cs.transform(Matrix.getTranslateInstance(-cx, -cy));
                          }
                          try {
                          if (stp.kind == Marks.Stamp.SYM) {
                            sym(doc, cs, stp, n);
                          } else if (stp.kind == Marks.Stamp.ROOM) {
                            room(doc, cs, stp, marks.scaleOf(index), Store.designPublic(ctx));
                          } else if (stp.kind == Marks.Stamp.RECT || stp.kind == Marks.Stamp.OVAL) {
                            shape(cs, stp);
                            if (Review.isComment(stp)) {
                                float[] wh = new float[2];
                                Bitmap tb = Review.tagBitmap(stp, wh);
                                float th = wh[1] / 1.3f;
                                image(doc, cs, tb, stp.rect.left + wh[0] / 2, stp.rect.top - th * 0.7f, 0, wh[0], wh[1]);
                            }
                          } else {
                            Marks.Stamp st = stp;
                            PDImageXObject img;
                            if (st.kind == Marks.Stamp.SIG) {
                                if (sig == null) {
                                    Bitmap b = Sig.get(ctx);
                                    if (b == null) continue;
                                    sig = LosslessFactory.createFromImage(doc, b);
                                }
                                img = sig;
                            } else {
                                img = LosslessFactory.createFromImage(doc, stampBitmap(st));
                            }
                            cs.saveGraphicsState();
                            // Pictures are stored bottom-up; flip them back the right way.
                            cs.transform(new Matrix(1, 0, 0, -1, st.rect.left, st.rect.bottom));
                            cs.drawImage(img, 0, 0, st.rect.width(), st.rect.height());
                            cs.restoreGraphicsState();
                          }
                          } finally {
                              if (turned) cs.restoreGraphicsState();
                          }
                        }
                    }
                    cs.restoreGraphicsState();
                } finally {
                    cs.close();
                }
            }
        }
    }

    private static void stroke(PDPageContentStream cs, Marks.Stroke s) throws Exception {
        if (s.n < 2) return;
        cs.saveGraphicsState();
        if (s.hi) {
            PDExtendedGraphicsState gs = new PDExtendedGraphicsState();
            gs.setBlendMode(BlendMode.MULTIPLY);
            cs.setGraphicsStateParameters(gs);
        }
        cs.setStrokingColor(new PDColor(new float[]{
                ((s.color >> 16) & 0xff) / 255f, ((s.color >> 8) & 0xff) / 255f,
                (s.color & 0xff) / 255f}, PDDeviceRGB.INSTANCE));
        cs.setLineWidth(s.width);
        float[] p = s.pts;
        cs.moveTo(p[0], p[1]);
        if (s.n == 2) {
            cs.lineTo(p[0] + 0.01f, p[1] + 0.01f);
        } else if (s.straight) {
            for (int i = 2; i < s.n; i += 2) cs.lineTo(p[i], p[i + 1]);
        } else {
            // Same smooth curve as on screen.
            float x0 = p[0], y0 = p[1];
            for (int i = 2; i < s.n; i += 2) {
                float cx = p[i - 2], cy = p[i - 1];
                float mx = (cx + p[i]) / 2f, my = (cy + p[i + 1]) / 2f;
                cs.curveTo(x0 + (cx - x0) * 2f / 3f, y0 + (cy - y0) * 2f / 3f,
                        mx + (cx - mx) * 2f / 3f, my + (cy - my) * 2f / 3f, mx, my);
                x0 = mx;
                y0 = my;
            }
            cs.lineTo(p[s.n - 2], p[s.n - 1]);
        }
        cs.stroke();
        cs.restoreGraphicsState();
    }

    /** Rectangles and ovals go into the PDF as real shapes, sharp at any zoom. */
    /** A room: a see-through wash of its type's colour, a dashed edge, and its label. */
    private static void room(PDDocument doc, PDPageContentStream cs, Marks.Stamp s, float mm, boolean pub) throws Exception {
        int col = Design.color(s);
        cs.saveGraphicsState();
        PDExtendedGraphicsState gs = new PDExtendedGraphicsState();
        gs.setNonStrokingAlphaConstant(0.12f);
        cs.setGraphicsStateParameters(gs);
        rgb(cs, col, false);
        float[] ol = Design.outline(s);
        if (ol == null) cs.addRect(s.rect.left, s.rect.top, s.rect.width(), s.rect.height());
        else {
            cs.moveTo(ol[0], ol[1]);
            for (int i = 2; i + 1 < ol.length; i += 2) cs.lineTo(ol[i], ol[i + 1]);
            cs.closePath();
        }
        cs.fill();
        cs.restoreGraphicsState();
        cs.saveGraphicsState();
        float ew = Design.edgeWidth(s);
        rgb(cs, col, true);
        cs.setLineWidth(ew);
        cs.setLineDashPattern(new float[]{ew * 6, ew * 3}, 0);
        if (ol == null) cs.addRect(s.rect.left + ew / 2, s.rect.top + ew / 2, s.rect.width() - ew, s.rect.height() - ew);
        else {
            cs.moveTo(ol[0], ol[1]);
            for (int i = 2; i + 1 < ol.length; i += 2) cs.lineTo(ol[i], ol[i + 1]);
            cs.closePath();
        }
        cs.stroke();
        cs.restoreGraphicsState();
        float[] sz = new float[2];
        float[] ce = Design.centre(s);
        image(doc, cs, Design.labelBitmap(s, mm, pub, sz), ce[0], ce[1], 0, sz[0], sz[1]);
    }

    private static void shape(PDPageContentStream cs, Marks.Stamp s) throws Exception {
        float sw = s.shapeWidth();
        float in = sw / 2f;
        float l = s.rect.left + in, t = s.rect.top + in;
        float w = s.rect.width() - sw, h = s.rect.height() - sw;
        if (w <= 0 || h <= 0) return;
        cs.setStrokingColor(new PDColor(new float[]{
                ((s.color >> 16) & 0xff) / 255f, ((s.color >> 8) & 0xff) / 255f,
                (s.color & 0xff) / 255f}, PDDeviceRGB.INSTANCE));
        cs.setLineWidth(sw);
        if (s.kind == Marks.Stamp.RECT && s.cloud) {
            float[] cp = Mep.cloudPoints(new android.graphics.RectF(l, t, l + w, t + h));
            cs.setLineJoinStyle(1);
            cs.moveTo(cp[0], cp[1]);
            for (int i = 2; i + 1 < cp.length; i += 2) cs.lineTo(cp[i], cp[i + 1]);
            cs.closePath();
        } else if (s.kind == Marks.Stamp.RECT) {
            cs.addRect(l, t, w, h);
        } else {
            float cx = l + w / 2f, cy = t + h / 2f, rx = w / 2f, ry = h / 2f;
            final float k = 0.5522848f;
            cs.moveTo(cx + rx, cy);
            cs.curveTo(cx + rx, cy + ry * k, cx + rx * k, cy + ry, cx, cy + ry);
            cs.curveTo(cx - rx * k, cy + ry, cx - rx, cy + ry * k, cx - rx, cy);
            cs.curveTo(cx - rx, cy - ry * k, cx - rx * k, cy - ry, cx, cy - ry);
            cs.curveTo(cx + rx * k, cy - ry, cx + rx, cy - ry * k, cx + rx, cy);
            cs.closePath();
        }
        cs.stroke();
    }

    private static Bitmap stampBitmap(Marks.Stamp st) {
        float[] nat = Marks.StampArt.natural(st);
        float k = Math.min(4f, 1800f / Math.max(nat[0], nat[1]));
        int w = Math.max(1, (int) Math.ceil(nat[0] * k)), h = Math.max(1, (int) Math.ceil(nat[1] * k));
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.scale(k, k);
        Marks.StampArt.draw(c, st);
        return b;
    }

    /** Copies the finished file to where the user wants it. */
    static void write(Context ctx, File tmp, Uri dst) throws Exception {
        try (InputStream in = new FileInputStream(tmp);
             OutputStream out = ctx.getContentResolver().openOutputStream(dst, "wt")) {
            if (out == null) throw new java.io.IOException("cannot write");
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.flush();
        }
    }
}
