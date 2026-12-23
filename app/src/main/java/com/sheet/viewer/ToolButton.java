package com.sheet.viewer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.view.View;

/** A toolbar button: a small line icon drawn in code with a label under it. */
final class ToolButton extends View {
    static final int PAN = 0, PEN = 1, MARKER = 2, ERASER = 3, SIGN = 4, DATE = 5, STAMP = 6,
            UNDO = 7, REDO = 8, TEXT = 9, TICK = 10, BARPOS = 11, SHAPES = 12, MEP = 13, DIM = 14, SCALE = 15, SELECT = 16, POLY = 17,
            ROOM = 18, LOADS = 19, ROUTE = 20, COMPARE = 21, CHANGES = 22, CHECK = 23, COMMENT = 24, WALL = 25, GROUPS = 26, FIX = 27, NOTE = 28;

    private final int kind;
    private final String label;
    private final Path icon = new Path();
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint back = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean on;

    ToolButton(Context c, int kind, String label) {
        super(c);
        this.kind = kind;
        this.label = label;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        line.setStrokeWidth(1.7f);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(Ui.dp(c, 10.5f));
        text.setTypeface(Typeface.DEFAULT_BOLD);
        back.setColor(0x26FFB020);
        build();
        setClickable(true);
    }

    void setOn(boolean v) {
        if (on != v) {
            on = v;
            invalidate();
        }
    }

    /** Greys the button out without blocking long-press. */
    void setDim(boolean dim) {
        setAlpha(dim ? 0.35f : 1f);
    }

    // Icons are drawn on a 24 x 24 grid.
    private void build() {
        buildPath(kind, icon);
    }

    /** The icon of a tool, on a 24 x 24 grid (also used to draw the manual). */
    static void buildPath(int kind, Path p) {
        switch (kind) {
            case PAN:
                p.moveTo(12, 3); p.lineTo(12, 21);
                p.moveTo(3, 12); p.lineTo(21, 12);
                p.moveTo(9.5f, 5.5f); p.lineTo(12, 3); p.lineTo(14.5f, 5.5f);
                p.moveTo(9.5f, 18.5f); p.lineTo(12, 21); p.lineTo(14.5f, 18.5f);
                p.moveTo(5.5f, 9.5f); p.lineTo(3, 12); p.lineTo(5.5f, 14.5f);
                p.moveTo(18.5f, 9.5f); p.lineTo(21, 12); p.lineTo(18.5f, 14.5f);
                break;
            case PEN:
                p.moveTo(4.5f, 19.5f); p.lineTo(6, 14.5f); p.lineTo(16, 4.5f); p.lineTo(19.5f, 8);
                p.lineTo(9.5f, 18); p.close();
                p.moveTo(14, 6.5f); p.lineTo(17.5f, 10);
                break;
            case MARKER:
                p.moveTo(7, 15); p.lineTo(14.5f, 4.5f); p.lineTo(20, 8.5f); p.lineTo(12.5f, 19);
                p.close();
                p.moveTo(7, 15); p.lineTo(5.5f, 19.5f); p.lineTo(12.5f, 19);
                p.moveTo(3.5f, 22); p.lineTo(15, 22);
                break;
            case ERASER:
                p.moveTo(9, 19); p.lineTo(4, 14); p.lineTo(13, 5); p.lineTo(20, 12); p.lineTo(13, 19);
                p.close();
                p.moveTo(8.5f, 9.5f); p.lineTo(15.5f, 16.5f);
                p.moveTo(13, 19); p.lineTo(20.5f, 19);
                break;
            case SIGN:
                p.moveTo(3, 14);
                p.cubicTo(6, 4, 9.5f, 4, 8.5f, 11);
                p.cubicTo(7.5f, 17.5f, 11, 17, 13, 11.5f);
                p.cubicTo(14, 8.5f, 16, 9.5f, 16, 12.5f);
                p.cubicTo(16, 15, 19, 14.5f, 21, 11.5f);
                p.moveTo(3, 20); p.lineTo(21, 20);
                break;
            case DATE:
                p.addRoundRect(4, 5.5f, 20, 20.5f, 2, 2, Path.Direction.CW);
                p.moveTo(4, 10); p.lineTo(20, 10);
                p.moveTo(8, 3); p.lineTo(8, 7);
                p.moveTo(16, 3); p.lineTo(16, 7);
                p.moveTo(8, 14); p.lineTo(10, 14);
                p.moveTo(14, 14); p.lineTo(16, 14);
                p.moveTo(8, 17); p.lineTo(10, 17);
                break;
            case STAMP:
                p.moveTo(9.5f, 3.5f); p.lineTo(14.5f, 3.5f); p.lineTo(14, 9); p.lineTo(17.5f, 13.5f);
                p.lineTo(6.5f, 13.5f); p.lineTo(10, 9); p.close();
                p.addRect(4.5f, 13.5f, 19.5f, 17, Path.Direction.CW);
                p.moveTo(4.5f, 20.5f); p.lineTo(19.5f, 20.5f);
                break;
            case UNDO:
                p.moveTo(9, 5); p.lineTo(4, 10); p.lineTo(9, 15);
                p.moveTo(4, 10); p.lineTo(14.5f, 10);
                p.cubicTo(18, 10, 20, 12.5f, 20, 14.5f);
                p.cubicTo(20, 17, 18, 19, 14.5f, 19);
                p.lineTo(11, 19);
                break;
            case REDO:
                p.moveTo(15, 5); p.lineTo(20, 10); p.lineTo(15, 15);
                p.moveTo(20, 10); p.lineTo(9.5f, 10);
                p.cubicTo(6, 10, 4, 12.5f, 4, 14.5f);
                p.cubicTo(4, 17, 6, 19, 9.5f, 19);
                p.lineTo(13, 19);
                break;
            case TEXT:
                p.moveTo(4.5f, 20); p.lineTo(10.5f, 4); p.lineTo(12.5f, 4); p.lineTo(18.5f, 20);
                p.moveTo(7, 14.5f); p.lineTo(16, 14.5f);
                p.moveTo(20, 15); p.lineTo(20, 21);
                p.moveTo(17, 18); p.lineTo(23, 18);
                break;
            case TICK:
                p.moveTo(4, 13); p.lineTo(9.5f, 19); p.lineTo(20, 5.5f);
                break;
            case FIX:
                // a list being corrected: lines with a pencil across
                p.moveTo(3, 6); p.lineTo(13, 6);
                p.moveTo(3, 11); p.lineTo(10, 11);
                p.moveTo(3, 16); p.lineTo(8, 16);
                p.moveTo(11, 21); p.lineTo(12, 17); p.lineTo(20, 9); p.lineTo(23, 12); p.lineTo(15, 20); p.close();
                break;
            case NOTE:
                // a note box with its leader: level shoulder, then down to an open arrow
                p.addRect(12, 3, 22, 11, Path.Direction.CW);
                p.moveTo(12, 7); p.lineTo(8, 7); p.lineTo(3, 20);
                p.moveTo(2.5f, 15.5f); p.lineTo(3, 20); p.lineTo(7, 17.5f);
                break;
            case GROUPS:
                // three rooms ringed together
                p.addRect(4, 6, 10, 12, Path.Direction.CW);
                p.addRect(14, 6, 20, 12, Path.Direction.CW);
                p.addRect(9, 14, 15, 20, Path.Direction.CW);
                p.addRoundRect(1.5f, 3.5f, 22.5f, 22.5f, 5, 5, Path.Direction.CW);
                break;
            case WALL:
                // thick walls meeting in an L, with a T off them
                p.addRect(3, 3, 7, 21, Path.Direction.CW);
                p.addRect(7, 17, 21, 21, Path.Direction.CW);
                p.addRect(13, 8, 21, 12, Path.Direction.CW);
                break;
            case COMPARE:
                // two sheets laid over each other
                p.addRect(3, 3, 15, 15, Path.Direction.CW);
                p.addRect(9, 9, 21, 21, Path.Direction.CW);
                break;
            case CHANGES:
                // "A" becoming "B": two lines of writing and an arrow
                p.moveTo(3, 7); p.lineTo(10, 7);
                p.moveTo(14, 17); p.lineTo(21, 17);
                p.moveTo(6, 11); p.lineTo(6, 14); p.lineTo(17, 14);
                p.moveTo(15, 12); p.lineTo(17, 14); p.lineTo(15, 16);
                break;
            case CHECK:
                // a clipboard with a tick
                p.addRect(5, 4, 19, 21, Path.Direction.CW);
                p.moveTo(9, 4); p.lineTo(9, 2.5f); p.lineTo(15, 2.5f); p.lineTo(15, 4);
                p.moveTo(8, 13); p.lineTo(11, 16); p.lineTo(16, 10);
                break;
            case COMMENT:
                // a speech bubble
                p.addRoundRect(3, 4, 21, 16, 3, 3, Path.Direction.CW);
                p.moveTo(8, 16); p.lineTo(7, 21); p.lineTo(12, 16);
                break;
            case ROOM:
                // a floor plan: outer walls, a partition with a door gap
                p.addRect(3, 4, 21, 20, Path.Direction.CW);
                p.moveTo(12, 4); p.lineTo(12, 10);
                p.moveTo(12, 14); p.lineTo(12, 20);
                p.moveTo(12, 13); p.lineTo(21, 13);
                break;
            case LOADS:
                // a thermometer with a snowflake
                p.addRoundRect(5, 3, 9, 15, 2, 2, Path.Direction.CW);
                p.addCircle(7, 18, 3, Path.Direction.CW);
                p.moveTo(17, 5); p.lineTo(17, 15);
                p.moveTo(12.7f, 7.5f); p.lineTo(21.3f, 12.5f);
                p.moveTo(12.7f, 12.5f); p.lineTo(21.3f, 7.5f);
                break;
            case ROUTE:
                // a trunk with branches off it to three points
                p.moveTo(3, 21); p.lineTo(3, 12); p.lineTo(21, 12);
                p.moveTo(9, 12); p.lineTo(9, 5);
                p.moveTo(15, 12); p.lineTo(15, 19);
                p.moveTo(21, 12); p.lineTo(21, 5);
                p.addCircle(9, 4, 1.6f, Path.Direction.CW);
                p.addCircle(15, 20, 1.6f, Path.Direction.CW);
                p.addCircle(21, 4, 1.6f, Path.Direction.CW);
                break;
            case SCALE:
                // a ruler
                p.addRoundRect(2, 8, 22, 16, 1.5f, 1.5f, Path.Direction.CW);
                p.moveTo(6, 8); p.lineTo(6, 11.5f);
                p.moveTo(10, 8); p.lineTo(10, 13);
                p.moveTo(14, 8); p.lineTo(14, 11.5f);
                p.moveTo(18, 8); p.lineTo(18, 13);
                break;
            case DIM:
                // a dimension: line with end bars and ticks
                p.moveTo(3, 8); p.lineTo(3, 18);
                p.moveTo(21, 8); p.lineTo(21, 18);
                p.moveTo(3, 13); p.lineTo(21, 13);
                p.moveTo(1.5f, 14.5f); p.lineTo(4.5f, 11.5f);
                p.moveTo(19.5f, 14.5f); p.lineTo(22.5f, 11.5f);
                p.moveTo(9, 9); p.lineTo(15, 9);
                break;
            case MEP:
                // a pipe with a valve on it
                p.moveTo(2, 12); p.lineTo(7.5f, 12);
                p.moveTo(16.5f, 12); p.lineTo(22, 12);
                p.moveTo(7.5f, 7.5f); p.lineTo(16.5f, 16.5f); p.lineTo(16.5f, 7.5f);
                p.lineTo(7.5f, 16.5f); p.close();
                p.moveTo(12, 12); p.lineTo(12, 4.5f);
                p.moveTo(9.5f, 4.5f); p.lineTo(14.5f, 4.5f);
                break;
            case POLY:
                // a polyline with corner dots
                p.moveTo(3, 18); p.lineTo(8, 7); p.lineTo(15, 14); p.lineTo(21, 5);
                p.addCircle(3, 18, 1.6f, Path.Direction.CW);
                p.addCircle(8, 7, 1.6f, Path.Direction.CW);
                p.addCircle(15, 14, 1.6f, Path.Direction.CW);
                p.addCircle(21, 5, 1.6f, Path.Direction.CW);
                break;
            case SELECT:
                // a dashed selection box with an arrow pointer
                p.moveTo(3, 3); p.lineTo(6, 3);
                p.moveTo(9, 3); p.lineTo(12, 3);
                p.moveTo(15, 3); p.lineTo(17, 3); p.lineTo(17, 5);
                p.moveTo(3, 6); p.lineTo(3, 9);
                p.moveTo(3, 12); p.lineTo(3, 15); 
                p.moveTo(3, 17); p.lineTo(3, 17); p.lineTo(6, 17);
                p.moveTo(17, 8); p.lineTo(17, 10);
                p.moveTo(10, 10); p.lineTo(21.5f, 14.5f); p.lineTo(16.5f, 16.5f); p.lineTo(14.5f, 21.5f);
                p.close();
                break;
            case SHAPES:
                p.addRect(3.5f, 3.5f, 14.5f, 14.5f, Path.Direction.CW);
                p.addCircle(15.5f, 15.5f, 5.5f, Path.Direction.CW);
                break;
            case BARPOS:
                p.addRoundRect(3.5f, 3.5f, 20.5f, 20.5f, 2, 2, Path.Direction.CW);
                p.moveTo(3.5f, 16.5f); p.lineTo(20.5f, 16.5f);
                p.moveTo(12, 13.5f); p.lineTo(12, 6.5f);
                p.moveTo(9.5f, 9); p.lineTo(12, 6.5f); p.lineTo(14.5f, 9);
                break;
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        float d = getResources().getDisplayMetrics().density;
        int color = on ? Ui.ACCENT : Ui.TEXT;
        if (on) {
            float m = 3 * d;
            c.drawRoundRect(m, m, w - m, h - m, 10 * d, 10 * d, back);
        }
        // Fit whatever space the bar gives: the label shrinks to the width, the icon to what is left.
        float ts = 10.5f * d;
        text.setTextSize(ts);
        float tw = text.measureText(label), avail = w - 3 * d;
        if (tw > avail && tw > 0) {
            ts = Math.max(7.5f * d, ts * avail / tw);
            text.setTextSize(ts);
        }
        float size = Math.min(24 * d, Math.min(w * 0.62f, h - ts - 9 * d));
        size = Math.max(12 * d, size);
        float k = size / 24f;
        float top = (h - size - ts - 3 * d) / 2f;
        c.save();
        c.translate((w - size) / 2f, top);
        c.scale(k, k);
        line.setColor(color);
        line.setStrokeWidth(1.7f * d / k);
        c.drawPath(icon, line);
        c.restore();
        text.setColor(on ? Ui.ACCENT : Ui.DIM);
        c.drawText(label, w / 2f, top + size + ts, text);
    }
}
