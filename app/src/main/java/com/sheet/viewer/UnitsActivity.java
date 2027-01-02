package com.sheet.viewer;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Fixture units, one page: every fixture with the standard value beside the one used now.
 * Type a new value to replace it; the standard stays shown so the old and new are side by side.
 */
public final class UnitsActivity extends Activity {

    private static final String[] COLS = {"WSFU private", "WSFU public", "DFU private", "DFU public"};
    private LinearLayout rows;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Design.loadUnits(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 16);
        root.setPadding(p, p, p, 0);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = Ui.label(this, "\u2190", 24, Ui.TEXT);
        back.setPadding(0, 0, Ui.dp(this, 14), 0);
        back.setOnClickListener(v -> finish());
        top.addView(back);
        TextView title = Ui.label(this, "Fixture units", 24, Ui.TEXT);
        title.setTypeface(Ui.BOLD);
        top.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView reset = Ui.label(this, "Reset all", 14, Ui.ACCENT);
        reset.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), 0, Ui.dp(this, 8));
        reset.setOnClickListener(v -> {
            for (int f = 0; f < Design.FIX.length; f++) for (int k = 0; k < 4; k++) Design.setUnit(this, k, f, Float.NaN);
            fill();
        });
        top.addView(reset);
        root.addView(top);
        TextView hint = Ui.label(this, "Standard (IPC) on the left, the value the app uses on the right. "
                + "Type your own to replace it; it's used in every design from now on. "
                + "Changed ones are marked; tap \u21BA to go back to the standard.", 13, Ui.DIM);
        hint.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 10));
        root.addView(hint);

        ScrollView sv = new ScrollView(this);
        rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(0, 0, 0, Ui.dp(this, 24));
        sv.addView(rows);
        root.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        fill();
    }

    private void fill() {
        rows.removeAllViews();
        for (int f = 0; f < Design.FIX.length; f++) {
            final int fi = f;
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            int q = Ui.dp(this, 16);
            card.setPadding(q, q, q, q);
            card.setBackground(Skin.card(this, 24));
            TextView name = Ui.label(this, Design.FIX[f], 17, Ui.TEXT);
            name.setTypeface(Ui.BOLD);
            card.addView(name);
            for (int k = 0; k < 4; k++) {
                final int kk = k;
                float std = Design.stdUnit(k, f), cur = Design.unit(k, f);
                boolean changed = Math.abs(std - cur) > 1e-4f;
                LinearLayout line = new LinearLayout(this);
                line.setGravity(Gravity.CENTER_VERTICAL);
                line.setPadding(0, Ui.dp(this, 6), 0, 0);
                line.addView(Ui.label(this, COLS[k], 13, Ui.DIM),
                        new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.3f));
                line.addView(Ui.label(this, "std " + fmt(std), 13, Ui.DIM),
                        new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.9f));
                final EditText e = new EditText(this);
                e.setText(fmt(cur));
                e.setTextColor(changed ? Ui.ACCENT : Ui.TEXT);
                e.setTextSize(15);
                e.setSingleLine(true);
                e.setBackground(Skin.field(this, 12));
                e.setPadding(Ui.dp(this, 8), Ui.dp(this, 7), Ui.dp(this, 8), Ui.dp(this, 7));
                e.setGravity(Gravity.CENTER);
                e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
                e.setSelectAllOnFocus(true);
                line.addView(e, new LinearLayout.LayoutParams(Ui.dp(this, 80), LinearLayout.LayoutParams.WRAP_CONTENT));
                final TextView undo = Ui.label(this, "\u21BA", 20, changed ? Ui.ACCENT : 0x00000000);
                undo.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 4), 0);
                undo.setOnClickListener(v -> {
                    Design.setUnit(this, kk, fi, Float.NaN);
                    e.setText(fmt(Design.stdUnit(kk, fi)));
                });
                line.addView(undo);
                e.addTextChangedListener(new TextWatcher() {
                    public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
                    public void onTextChanged(CharSequence s, int a, int c, int d) {}
                    public void afterTextChanged(Editable s) {
                        float v;
                        try {
                            v = Float.parseFloat(s.toString().trim());
                        } catch (Exception ex) {
                            return;
                        }
                        if (v < 0) return;
                        float st = Design.stdUnit(kk, fi);
                        boolean ch = Math.abs(v - st) > 1e-4f;
                        Design.setUnit(UnitsActivity.this, kk, fi, ch ? v : Float.NaN);
                        e.setTextColor(ch ? Ui.ACCENT : Ui.TEXT);
                        undo.setTextColor(ch ? Ui.ACCENT : 0x00000000);
                    }
                });
                card.addView(line);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = Ui.dp(this, 10);
            rows.addView(card, lp);
        }
    }

    static String fmt(float v) {
        if (Math.abs(v - Math.round(v)) < 1e-4f) return String.valueOf(Math.round(v));
        return String.valueOf(Math.round(v * 100f) / 100f);
    }
}
