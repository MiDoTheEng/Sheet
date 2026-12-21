package com.sheet.viewer;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Quantity take-off: what a set of marks adds up to (lengths and counts), as a list, PDF or Excel sheet. */
final class Qs {
    private Qs() {
    }

    /** One line of the take-off. lengthMm < 0: counted, not measured. */
    static final class Row {
        final String group, item, size;
        int count;
        float length; // page units
        final boolean measured;

        Row(String group, String item, String size, boolean measured) {
            this.group = group;
            this.item = item;
            this.size = size;
            this.measured = measured;
        }
    }

    private static Row row(LinkedHashMap<String, Row> m, String group, String item, String size, boolean measured) {
        String key = group + "|" + item + "|" + size;
        Row r = m.get(key);
        if (r == null) {
            r = new Row(group, item, size, measured);
            m.put(key, r);
        }
        return r;
    }

    /** Length along a flexible duct's curve, page units. */
    private static float flexLength(Marks.Run r) {
        float[] c = Mep.flexCentre(r);
        float l = 0;
        for (int i = 2; i + 1 < c.length; i += 2) l += (float) Math.hypot(c[i] - c[i - 2], c[i + 1] - c[i - 1]);
        return l;
    }

    static List<Row> build(List<Marks.Item> items) {
        LinkedHashMap<String, Row> m = new LinkedHashMap<>();
        // groups in a fixed order
        String gP = "Pipes", gD = "Ducts", gF = "Flexible ducts", gFit = "Fittings", gE = "Fixtures & equipment";
        for (Marks.Item it : items) {
            if (it instanceof Marks.Run) {
                Marks.Run r = (Marks.Run) it;
                if (r.points() < 2) continue;
                String size = r.size.trim();
                boolean duct = r.kind == Marks.Run.DUCT;
                String sys = duct ? Mep.DUCT_NAMES[r.clampSys()] : Mep.PIPE_NAMES[r.clampSys()];
                Row q = row(m, r.flex ? gF : duct ? gD : gP, sys, size, true);
                if (r.flex) row(m, gFit, "Flexible duct collar & clamp \u2013 " + sys, size, false).count += 2;
                q.count++;
                q.length += r.flex ? flexLength(r) : r.lengthPage();
                // corners inside one pipe / duct are elbows too
                if (!r.flex) {
                    for (int i = 2; i + 3 < r.n; i += 2) {
                        float ux = r.pts[i] - r.pts[i - 2], uy = r.pts[i + 1] - r.pts[i - 1];
                        float vx = r.pts[i + 2] - r.pts[i], vy = r.pts[i + 3] - r.pts[i + 1];
                        float lu = (float) Math.hypot(ux, uy), lv = (float) Math.hypot(vx, vy);
                        if (lu == 0 || lv == 0) continue;
                        double turn = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, (ux * vx + uy * vy) / (lu * lv)))));
                        if (turn < 3) continue;
                        int deg = Math.abs(turn - 90) < 2.5 ? 90 : Math.abs(turn - 45) < 2.5 ? 45 : (int) Math.round(turn);
                        row(m, gFit, "Elbow " + deg + "° – " + sys, size, false).count++;
                    }
                }
            } else if (it instanceof Marks.Fit) {
                Marks.Fit f = (Marks.Fit) it;
                String d = f.describe();
                row(m, gFit, d, f.size.trim(), false).count++;
                if (f.type == Marks.Fit.ELBOW) {
                    // the bend's own length belongs to the pipe / duct run too
                    boolean duct = f.kind == Marks.Run.DUCT;
                    String sys = duct ? Mep.DUCT_NAMES[f.clampSys()] : Mep.PIPE_NAMES[f.clampSys()];
                    Row q = row(m, duct ? gD : gP, sys, f.size.trim(), true);
                    q.length += (float) (f.r * Math.toRadians(Math.abs(f.sw)));
                }
            } else if (it instanceof Marks.Stamp && ((Marks.Stamp) it).kind == Marks.Stamp.SYM) {
                Marks.Stamp s = (Marks.Stamp) it;
                String name = Mep.SYM_NAMES[Math.max(0, Math.min(Mep.SYM_NAMES.length - 1, s.sym))];
                row(m, gE, name, s.size.trim(), false).count++;
            }
        }
        // sorted by group order, then item, then size
        String[] order = {gP, gD, gF, gFit, gE};
        ArrayList<Row> out = new ArrayList<>();
        for (String g : order) {
            ArrayList<Row> part = new ArrayList<>();
            for (Row r : m.values()) if (r.group.equals(g)) part.add(r);
            part.sort((a, b) -> {
                int c = a.item.compareTo(b.item);
                if (c != 0) return c;
                float sa = Mep.sizeMm(a.size), sb = Mep.sizeMm(b.size);
                return sa != sb ? Float.compare(sb, sa) : a.size.compareTo(b.size);
            });
            out.addAll(part);
        }
        return out;
    }

    /** "12.40 m" from page units, or "—" when the page has no scale. */
    static String len(Row r, float mmPerUnit) {
        if (!r.measured) return "";
        if (mmPerUnit <= 0) return "—";
        return String.format(Locale.ROOT, "%.2f m", r.length * mmPerUnit / 1000f);
    }

    static String unit(Row r) {
        return r.measured ? "m" : "No.";
    }

    /** Quantity for the sheet: metres for runs, a count for the rest. */
    static String qty(Row r, float mmPerUnit) {
        if (!r.measured) return String.valueOf(r.count);
        if (mmPerUnit <= 0) return "";
        return String.format(Locale.ROOT, "%.2f", r.length * mmPerUnit / 1000f);
    }

    // ---- PDF ----

    static void writePdf(OutputStream os, List<Row> rows, String title, float mmPerUnit) throws Exception {
        PdfDocument doc = new PdfDocument();
        final int W = 595, H = 842, M = 40;
        final int[] colX = {M, M + 28, M + 250, M + 360, M + 430};
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setTextSize(9.5f);
        tp.setColor(0xFF202124);
        Paint bold = new Paint(tp);
        bold.setTypeface(Typeface.DEFAULT_BOLD);
        Paint head = new Paint(bold);
        head.setColor(0xFF5F6368);
        head.setTextSize(8.5f);
        Paint rule = new Paint();
        rule.setColor(0xFFDADCE0);
        rule.setStrokeWidth(0.6f);
        String date = new java.text.SimpleDateFormat("dd MMM yyyy", Locale.ENGLISH).format(new java.util.Date());
        int pageNo = 0, y = 0, no = 0;
        PdfDocument.Page page = null;
        Canvas c = null;
        String lastGroup = null;
        for (int i = 0; i <= rows.size(); i++) {
            if (page == null || y > H - M - 30) {
                if (page != null) doc.finishPage(page);
                page = doc.startPage(new PdfDocument.PageInfo.Builder(W, H, ++pageNo).create());
                c = page.getCanvas();
                Paint t = new Paint(bold);
                t.setTextSize(18);
                c.drawText("Quantity take-off", M, M + 14, t);
                Paint sub = new Paint(tp);
                sub.setColor(0xFF5F6368);
                c.drawText(title + "   ·   " + date + (pageNo > 1 ? "   ·   continued" : ""), M, M + 32, sub);
                y = M + 58;
                String[] heads = {"No.", "Item", "Size", "Unit", "Quantity"};
                for (int k = 0; k < heads.length; k++) c.drawText(heads[k], colX[k], y, head);
                y += 6;
                c.drawLine(M, y, W - M, y, rule);
                y += 14;
                lastGroup = null;
            }
            if (i == rows.size()) break;
            Row r = rows.get(i);
            if (!r.group.equals(lastGroup)) {
                if (lastGroup != null) y += 4;
                c.drawText(r.group.toUpperCase(Locale.ROOT), M, y, bold);
                y += 14;
                lastGroup = r.group;
            }
            no++;
            c.drawText(String.valueOf(no), colX[0], y, tp);
            c.drawText(fit(r.item, tp, colX[2] - colX[1] - 8), colX[1], y, tp);
            c.drawText(fit(r.size, tp, colX[3] - colX[2] - 8), colX[2], y, tp);
            c.drawText(unit(r), colX[3], y, tp);
            String q = qty(r, mmPerUnit);
            if (r.measured && q.isEmpty()) q = "set scale";
            c.drawText(q + (r.measured && r.count > 0 ? "   (" + r.count + " pcs)" : ""), colX[4], y, tp);
            y += 5;
            c.drawLine(M, y, W - M, y, rule);
            y += 12;
        }
        if (mmPerUnit <= 0 && page != null) {
            Paint n = new Paint(tp);
            n.setColor(0xFFB3261E);
            c.drawText("Lengths need the drawing's scale: set it with the Scale tool.", M, Math.min(H - M, y + 10), n);
        }
        if (page != null) doc.finishPage(page);
        doc.writeTo(os);
        doc.close();
    }

    private static String fit(String s, Paint p, float w) {
        if (p.measureText(s) <= w) return s;
        while (s.length() > 1 && p.measureText(s + "…") > w) s = s.substring(0, s.length() - 1);
        return s + "…";
    }

    // ---- Excel (.xlsx, written by hand: a single sheet) ----

    static void writeXlsx(OutputStream os, List<Row> rows, String title, float mmPerUnit) throws Exception {
        ZipOutputStream z = new ZipOutputStream(os);
        put(z, "[Content_Types].xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>"
                + "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>"
                + "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>"
                + "</Types>");
        put(z, "_rels/.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>"
                + "</Relationships>");
        put(z, "xl/workbook.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" "
                + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
                + "<sheets><sheet name=\"Quantities\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");
        put(z, "xl/_rels/workbook.xml.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>"
                + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>"
                + "</Relationships>");
        // styles: 0 normal, 1 bold, 2 number 0.00
        put(z, "xl/styles.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
                + "<numFmts count=\"1\"><numFmt numFmtId=\"164\" formatCode=\"0.00\"/></numFmts>"
                + "<fonts count=\"2\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font>"
                + "<font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts>"
                + "<fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill></fills>"
                + "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>"
                + "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>"
                + "<cellXfs count=\"3\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>"
                + "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/>"
                + "<xf numFmtId=\"164\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/></cellXfs>"
                + "</styleSheet>");
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
                .append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">")
                .append("<cols><col min=\"1\" max=\"1\" width=\"6\" customWidth=\"1\"/>")
                .append("<col min=\"2\" max=\"2\" width=\"22\" customWidth=\"1\"/>")
                .append("<col min=\"3\" max=\"3\" width=\"38\" customWidth=\"1\"/>")
                .append("<col min=\"4\" max=\"4\" width=\"16\" customWidth=\"1\"/>")
                .append("<col min=\"5\" max=\"5\" width=\"8\" customWidth=\"1\"/>")
                .append("<col min=\"6\" max=\"7\" width=\"12\" customWidth=\"1\"/></cols><sheetData>");
        int rn = 1;
        sb.append(rowXml(rn++, 1, "Quantity take-off – " + title));
        if (mmPerUnit <= 0) sb.append(rowXml(rn++, 0, "Lengths need the drawing's scale (set it with the Scale tool)."));
        rn++;
        sb.append(rowXml(rn++, 1, "No.", "Group", "Item", "Size", "Unit", "Quantity", "Pieces"));
        int no = 0;
        for (Row r : rows) {
            no++;
            sb.append("<row r=\"").append(rn).append("\">");
            cell(sb, "A", rn, String.valueOf(no), true, 0);
            cell(sb, "B", rn, r.group, false, 0);
            cell(sb, "C", rn, r.item, false, 0);
            cell(sb, "D", rn, r.size, false, 0);
            cell(sb, "E", rn, unit(r), false, 0);
            String q = qty(r, mmPerUnit);
            if (!q.isEmpty()) cell(sb, "F", rn, q, true, r.measured ? 2 : 0);
            if (r.measured) cell(sb, "G", rn, String.valueOf(r.count), true, 0);
            sb.append("</row>");
            rn++;
        }
        sb.append("</sheetData></worksheet>");
        put(z, "xl/worksheets/sheet1.xml", sb.toString());
        z.finish();
        z.flush();
    }

    /** Any table as a one-sheet .xlsx: numbers stay numbers; row boldRow (0-based) and one-cell titles are bold. */
    static void writeTable(OutputStream os, String sheet, List<String[]> rows, int boldRow) throws Exception {
        ZipOutputStream z = new ZipOutputStream(os);
        put(z, "[Content_Types].xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>"
                + "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>"
                + "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>"
                + "</Types>");
        put(z, "_rels/.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>"
                + "</Relationships>");
        put(z, "xl/workbook.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" "
                + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
                + "<sheets><sheet name=\"" + esc(sheet) + "\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");
        put(z, "xl/_rels/workbook.xml.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>"
                + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>"
                + "</Relationships>");
        put(z, "xl/styles.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
                + "<fonts count=\"2\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font>"
                + "<font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts>"
                + "<fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill></fills>"
                + "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>"
                + "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>"
                + "<cellXfs count=\"2\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>"
                + "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/></cellXfs>"
                + "</styleSheet>");
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
                .append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">")
                .append("<cols><col min=\"1\" max=\"2\" width=\"22\" customWidth=\"1\"/>")
                .append("<col min=\"3\" max=\"20\" width=\"13\" customWidth=\"1\"/></cols><sheetData>");
        for (int i = 0; i < rows.size(); i++) {
            String[] r = rows.get(i);
            int rn = i + 1;
            boolean bold = i == boldRow || r.length == 1;
            sb.append("<row r=\"").append(rn).append("\">");
            for (int k = 0; k < r.length; k++) {
                String v = r[k] == null ? "" : r[k];
                if (v.isEmpty()) continue;
                boolean num = !bold && v.matches("-?\\d+(\\.\\d+)?");
                cell(sb, String.valueOf((char) ('A' + k)), rn, v, num, bold ? 1 : 0);
            }
            sb.append("</row>");
        }
        sb.append("</sheetData></worksheet>");
        put(z, "xl/worksheets/sheet1.xml", sb.toString());
        z.finish();
        z.flush();
    }

    private static String rowXml(int rn, int style, String... vals) {
        StringBuilder sb = new StringBuilder("<row r=\"" + rn + "\">");
        for (int i = 0; i < vals.length; i++) cell(sb, String.valueOf((char) ('A' + i)), rn, vals[i], false, style);
        return sb.append("</row>").toString();
    }

    private static void cell(StringBuilder sb, String col, int rn, String v, boolean number, int style) {
        String ref = col + rn;
        String s = style != 0 ? " s=\"" + style + "\"" : "";
        if (number) {
            sb.append("<c r=\"").append(ref).append("\"").append(s).append("><v>").append(v).append("</v></c>");
        } else {
            sb.append("<c r=\"").append(ref).append("\"").append(s).append(" t=\"inlineStr\"><is><t>")
                    .append(esc(v)).append("</t></is></c>");
        }
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static void put(ZipOutputStream z, String name, String body) throws Exception {
        z.putNextEntry(new ZipEntry(name));
        z.write(body.getBytes(StandardCharsets.UTF_8));
        z.closeEntry();
    }
}
