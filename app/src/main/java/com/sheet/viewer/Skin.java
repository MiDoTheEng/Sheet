package com.sheet.viewer;

import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.StateListAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.view.animation.PathInterpolator;

/**
 * The app's colours and shapes, chosen from six palettes. Screens only: nothing saved into a drawing or report reads from here.
 * All of it is still pictures of light: nothing loops, so an idle screen costs no battery.
 */
public final class Skin {
    public static final String[] NAMES = {"Sunset", "Aurora", "Ocean", "Rose", "Emerald", "Midnight"};
    private static final int[] STYLE = {R.style.LookSunset, R.style.LookAurora, R.style.LookOcean, R.style.LookRose, R.style.LookEmerald, R.style.LookMidnight};
    private static final int[] DIALOG = {R.style.DlgSunset, R.style.DlgAurora, R.style.DlgOcean, R.style.DlgRose, R.style.DlgEmerald, R.style.DlgMidnight};
    // page, card, field, line, quiet text | accent bright, accent, second | hero from, middle, to | light A, light B | light screens: ink, paper, tint
    private static final int[][] P = {
            {0xFF150A1F, 0xFF231331, 0xFF2F1B40, 0xFF4A2D60, 0xFFB9A6C4, 0xFFFFE08A, 0xFFFFB03A, 0xFFFF8FB8, 0xFFD9486A, 0xFF7A2468, 0xFF26103F, 0xFFFF9A4D, 0xFF7B3FF2, 0xFFA82A66, 0xFFFBF4F5, 0xFFFFE1DC},
            {0xFF0A0D24, 0xFF141938, 0xFF1E2450, 0xFF343C78, 0xFFA5ACD0, 0xFF9BFFD6, 0xFF2FE0B4, 0xFFB79BFF, 0xFF3D4FE0, 0xFF2B2A8F, 0xFF0D1140, 0xFF2FE6C0, 0xFFB04BFF, 0xFF3B3FC4, 0xFFF3F4FC, 0xFFDDE3FF},
            {0xFF05132A, 0xFF0C2142, 0xFF143056, 0xFF234A78, 0xFF9DB6CF, 0xFFFFE59A, 0xFFFFC24D, 0xFF6FE3F2, 0xFF1583B8, 0xFF0B4A86, 0xFF061B44, 0xFF37E0E0, 0xFF3E6BFF, 0xFF0B5C97, 0xFFF1F6FA, 0xFFD5EEF8},
            {0xFF1C0C17, 0xFF2C1525, 0xFF3A1E31, 0xFF5A314B, 0xFFC7A9B8, 0xFFFFE6D6, 0xFFFFBFA6, 0xFFFF8DB4, 0xFFC04E7C, 0xFF8A2F5C, 0xFF3F1533, 0xFFFFC3B0, 0xFFE05A9B, 0xFFA8386A, 0xFFFCF5F6, 0xFFFADFE7},
            {0xFF06140F, 0xFF0E231B, 0xFF163227, 0xFF264E3D, 0xFF9DB8AB, 0xFFE2FF9C, 0xFFB6EE4B, 0xFF4CC9A0, 0xFF0F7A58, 0xFF0C4632, 0xFF06261C, 0xFFC9F56B, 0xFF4CC9A0, 0xFF0C5A40, 0xFFF1F5F1, 0xFFD9F2E3},
            {0xFF0B0C11, 0xFF171921, 0xFF21242F, 0xFF383C4C, 0xFFA6A9B6, 0xFFFFE3A3, 0xFFE0A63E, 0xFF93A2DC, 0xFF3A3D4A, 0xFF1C1E27, 0xFF0B0C11, 0xFFE8B75A, 0xFF5566A8, 0xFF2A2D3A, 0xFFF5F4F1, 0xFFF3E6CB},
    };

    public static int now;
    public static int BG, CARD, FIELD, LINE, MUTE, ACC2, ACC, SECOND, INK, PAPER, TINT;
    public static final int TXT = 0xFFF6F2F7, RED = 0xFFFF7A7A, GREEN = 0xFF7FE0A6, AMBER = 0xFFFFC857;
    /** Text on the accent colour. */
    public static final int ON = 0xFF1A1016;
    public static final PathInterpolator SMOOTH = new PathInterpolator(0.2f, 0f, 0f, 1f);

    static { use(2); }   // Ocean until another is chosen

    private Skin() {}

    private static void use(int i) {
        now = i;
        int[] p = P[i];
        BG = p[0]; CARD = p[1]; FIELD = p[2]; LINE = p[3]; MUTE = p[4]; ACC2 = p[5]; ACC = p[6]; SECOND = p[7];
        INK = p[13]; PAPER = p[14]; TINT = p[15];
    }

    public static void load(Context c) {
        int i = c.getSharedPreferences("look", Context.MODE_PRIVATE).getInt("palette", 2);
        use(i >= 0 && i < P.length ? i : 0);
    }

    public static void choose(Context c, int i) {
        c.getSharedPreferences("look", Context.MODE_PRIVATE).edit().putInt("palette", i).apply();
        use(i);
    }

    /** Before a dark screen is built: system controls, dialogs and bars in the chosen colours. */
    public static void dress(Activity a) {
        a.getTheme().applyStyle(STYLE[now], true);
        // the light belongs to the window, so it also runs behind the status bar without a seam
        a.getWindow().setBackgroundDrawable(page());
        a.getWindow().setStatusBarColor(0);
        a.getWindow().setNavigationBarColor(0);
    }

    public static int dialog() { return DIALOG[now]; }

    public static int alpha(int color, float f) { return (color & 0xFFFFFF) | (Math.round(f * 255) << 24); }

    private static float px(Context c, float dp) { return dp * c.getResources().getDisplayMetrics().density; }

    // ------------------------------------------------------------------ shapes

    /** The page: its colour with a soft light at the top. */
    public static Drawable page() { return new Light(now, false, 0); }

    /** The big glowing card, in palette i. */
    public static Drawable hero(Context c, int i, float radiusDp) { return new Light(i, true, px(c, radiusDp)); }

    /** The main button: the accent as a gradient. */
    public static Drawable main(Context c, float r) { return blend(c, ACC2, ACC, r); }

    public static GradientDrawable blend(Context c, int from, int to, float r) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{from, to});
        g.setCornerRadius(px(c, r));
        return g;
    }

    /** A card with a thin edge of light. */
    public static GradientDrawable card(Context c, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD);
        g.setCornerRadius(px(c, r));
        g.setStroke(Math.max(1, Math.round(px(c, 1))), 0x12FFFFFF);
        return g;
    }

    public static GradientDrawable field(Context c, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(FIELD);
        g.setCornerRadius(px(c, r));
        return g;
    }

    /** Secondary buttons and unpicked chips. */
    public static GradientDrawable quiet(Context c, float r) {
        GradientDrawable g = field(c, r);
        g.setStroke(Math.max(1, Math.round(px(c, 1))), alpha(ACC, 0.28f));
        return g;
    }

    /** The floating tool panels over a drawing. */
    public static GradientDrawable panel(Context c) {
        GradientDrawable g = card(c, 24);
        g.setColor(alpha(CARD, 0.96f));
        return g;
    }

    public static GradientDrawable glass(Context c, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x26FFFFFF);
        g.setCornerRadius(px(c, r));
        g.setStroke(Math.max(1, Math.round(px(c, 1))), 0x30FFFFFF);
        return g;
    }

    /** Ripple, and a small sink-and-spring while pressed. */
    public static void press(View v, Drawable bg) {
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), bg, null));
        v.setClickable(true);
        StateListAnimator s = new StateListAnimator();
        s.addState(new int[]{android.R.attr.state_pressed}, scale(0.96f, 90));
        s.addState(new int[]{}, scale(1f, 260));
        v.setStateListAnimator(s);
    }

    private static AnimatorSet scale(float to, long ms) {
        ObjectAnimator x = ObjectAnimator.ofFloat(null, View.SCALE_X, to), y = ObjectAnimator.ofFloat(null, View.SCALE_Y, to);
        AnimatorSet a = new AnimatorSet();
        a.playTogether(x, y);
        a.setDuration(ms);
        a.setInterpolator(to < 1 ? SMOOTH : new android.view.animation.OvershootInterpolator(2.5f));
        return a;
    }

    /** Slides a view up into place, a little after the one before it. */
    public static void rise(View v, int order) {
        v.setAlpha(0f);
        v.setTranslationY(px(v.getContext(), 48));
        v.animate().alpha(1f).translationY(0f).setStartDelay(60L + order * 70L).setDuration(560).setInterpolator(SMOOTH).start();
    }

    private static final class Light extends Drawable {
        private final int[] p;
        private final boolean hero;
        private final float r;
        private final Paint base = new Paint(Paint.ANTI_ALIAS_FLAG), a = new Paint(Paint.ANTI_ALIAS_FLAG), b = new Paint(Paint.ANTI_ALIAS_FLAG), edge = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();

        Light(int i, boolean hero, float r) { p = P[i]; this.hero = hero; this.r = r; }

        @Override protected void onBoundsChange(Rect o) {
            box.set(o);
            float w = o.width(), h = o.height();
            if (w <= 0 || h <= 0) return;
            if (hero) {
                base.setShader(new LinearGradient(o.left, o.top, o.right, o.bottom, new int[]{p[8], p[9], p[10]}, null, Shader.TileMode.CLAMP));
                a.setShader(glow(o.right, o.top, w * 0.75f, p[11], 0.55f));
                b.setShader(glow(o.left, o.bottom, w * 0.85f, p[12], 0.40f));
                edge.setStyle(Paint.Style.STROKE);
                edge.setStrokeWidth(2);
                edge.setShader(new LinearGradient(o.left, o.top, o.right, o.bottom, 0x59FFFFFF, 0x0AFFFFFF, Shader.TileMode.CLAMP));
            } else {
                base.setColor(p[0]);
                a.setShader(glow(o.right, o.top, w * 0.9f, p[8], 0.34f));
                b.setShader(glow(o.left, o.top + h * 0.12f, w * 0.8f, p[12], 0.20f));
            }
        }

        private static Shader glow(float x, float y, float r, int color, float f) {
            return new RadialGradient(x, y, Math.max(1, r), alpha(color, f), alpha(color, 0), Shader.TileMode.CLAMP);
        }

        @Override public void draw(Canvas c) {
            c.drawRoundRect(box, r, r, base);
            c.drawRoundRect(box, r, r, a);
            c.drawRoundRect(box, r, r, b);
            if (hero) c.drawRoundRect(box.left + 1, box.top + 1, box.right - 1, box.bottom - 1, r, r, edge);
        }

        @Override public void getOutline(android.graphics.Outline o) { o.setRoundRect(getBounds(), r); }
        @Override public void setAlpha(int v) { }
        @Override public void setColorFilter(ColorFilter f) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
