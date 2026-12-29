package com.sheet.viewer;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.TextView;
import android.widget.Toast;

import java.security.MessageDigest;

/** Small shared helpers: colours, sizes, simple views. */
final class Ui {
    static int BG, BAR, CARD, DIM, ACCENT;
    static final int TEXT = Skin.TXT, ON = Skin.ON;
    static Typeface REG = Typeface.DEFAULT, BOLD = Typeface.DEFAULT_BOLD;

    static { take(); }

    private static void take() { BG = Skin.BG; BAR = Skin.CARD; CARD = Skin.FIELD; DIM = Skin.MUTE; ACCENT = Skin.ACC; }

    /** Takes the chosen palette, and the app's font. */
    static void colours(Context c) {
        take();
        try {
            REG = font(c, 500);
            BOLD = font(c, 700);
        } catch (Exception ignored) { }
    }

    private static Typeface font(Context c, int w) {
        android.graphics.fonts.FontFamily f;
        try {
            f = new android.graphics.fonts.FontFamily.Builder(new android.graphics.fonts.Font.Builder(c.getResources(), R.font.figtree)
                    .setFontVariationSettings("'wght' " + w).setWeight(w).build()).build();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        return new Typeface.CustomFallbackBuilder(f).setSystemFallback("sans-serif").build();
    }

    static int alpha(int color, int a) { return (color & 0x00FFFFFF) | (a << 24); }

    private Ui() {}

    static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics()));
    }

    static TextView label(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(REG);
        return t;
    }

    /** A flat text button for the top bar. */
    static TextView barButton(Context c, String s) {
        TextView t = label(c, s, 15, TEXT);
        t.setTypeface(BOLD);
        t.setGravity(Gravity.CENTER);
        int p = dp(c, 12);
        t.setPadding(p, 0, p, 0);
        t.setMinWidth(dp(c, 44));
        return t;
    }

    static GradientDrawable round(int color, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        return g;
    }

    static GradientDrawable dot(int color, int strokePx, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        if (strokePx > 0) g.setStroke(strokePx, strokeColor);
        return g;
    }

    static void toast(Context c, String s) {
        Toast.makeText(c, s, Toast.LENGTH_LONG).show();
    }

    static String displayName(Context c, Uri u) {
        String name = null;
        try (Cursor cur = c.getContentResolver().query(u,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cur != null && cur.moveToFirst()) name = cur.getString(0);
        } catch (Exception ignored) {
        }
        if (name == null) name = u.getLastPathSegment();
        if (name == null) name = "Drawing.pdf";
        return name;
    }

    /** A short stable key for a file, used to name what the app keeps about it. */
    static String key(Uri u) {
        try {
            byte[] d = MessageDigest.getInstance("MD5").digest(u.toString().getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(u.toString().hashCode());
        }
    }

    /**
     * A row of chips that wraps onto more lines instead of running off to the side, so every
     * option is in view without sideways scrolling. Children use LinearLayout.LayoutParams.
     */
    static final class Flow extends android.widget.LinearLayout {
        private boolean retried;

        Flow(Context c) {
            super(c);
            setOrientation(HORIZONTAL);
        }

        private int avail(int widthSpec) {
            int mode = MeasureSpec.getMode(widthSpec), size = MeasureSpec.getSize(widthSpec);
            if (mode != MeasureSpec.UNSPECIFIED && size > 0) return size;
            // inside something that scrolls sideways: wrap to that holder's width instead
            android.view.View p = (android.view.View) getParent();
            if (p != null && p.getWidth() > 0) return p.getWidth();
            if (!retried) {
                retried = true;
                post(this::requestLayout);
            }
            return dp(getContext(), 216);
        }

        @Override
        protected void onMeasure(int ws, int hs) {
            int avail = avail(ws) - getPaddingLeft() - getPaddingRight();
            int x = 0, y = 0, lineH = 0, maxW = 0;
            for (int i = 0; i < getChildCount(); i++) {
                android.view.View ch = getChildAt(i);
                if (ch.getVisibility() == GONE) continue;
                MarginLayoutParams lp = (MarginLayoutParams) ch.getLayoutParams();
                ch.measure(MeasureSpec.makeMeasureSpec(Math.max(0, avail - lp.leftMargin - lp.rightMargin), MeasureSpec.AT_MOST),
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                int cw = ch.getMeasuredWidth() + lp.leftMargin + lp.rightMargin;
                int chh = ch.getMeasuredHeight() + lp.topMargin + lp.bottomMargin;
                if (x > 0 && x + cw > avail) {
                    y += lineH;
                    x = 0;
                    lineH = 0;
                }
                x += cw;
                lineH = Math.max(lineH, chh);
                maxW = Math.max(maxW, x);
            }
            int w = MeasureSpec.getMode(ws) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(ws)
                    : Math.min(maxW, avail) + getPaddingLeft() + getPaddingRight();
            int h = y + lineH + getPaddingTop() + getPaddingBottom();
            setMeasuredDimension(w, resolveSize(h, hs));
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int avail = r - l - getPaddingLeft() - getPaddingRight();
            int x = 0, y = 0, lineH = 0;
            for (int i = 0; i < getChildCount(); i++) {
                android.view.View ch = getChildAt(i);
                if (ch.getVisibility() == GONE) continue;
                MarginLayoutParams lp = (MarginLayoutParams) ch.getLayoutParams();
                int cw = ch.getMeasuredWidth() + lp.leftMargin + lp.rightMargin;
                int chh = ch.getMeasuredHeight() + lp.topMargin + lp.bottomMargin;
                if (x > 0 && x + cw > avail) {
                    y += lineH;
                    x = 0;
                    lineH = 0;
                }
                int cl = getPaddingLeft() + x + lp.leftMargin, ct = getPaddingTop() + y + lp.topMargin;
                ch.layout(cl, ct, cl + ch.getMeasuredWidth(), ct + ch.getMeasuredHeight());
                x += cw;
                lineH = Math.max(lineH, chh);
            }
        }
    }
}
