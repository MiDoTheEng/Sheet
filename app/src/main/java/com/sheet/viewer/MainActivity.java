package com.sheet.viewer;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;

/** Start screen: first choose Draw (markup) or Design (rooms, loads, routes), then the drawing. */
public final class MainActivity extends Activity {
    private static final int REQ_OPEN = 1, REQ_MANUAL = 2;
    private LinearLayout list, files;
    private LinearLayout drawCard, designCard, reviewCard, calcsCard;
    private TextView openBtn;
    /** 0 draw, 1 design, -1 not chosen yet (asked every time the app opens). */
    private int mode = -1;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        int p = Ui.dp(this, 20);
        if (b != null) mode = b.getInt("mode", -1);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.setPadding(p, Ui.dp(this, 36), p, 0);

        TextView title = Ui.label(this, "MEP", 30, Ui.TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);
        TextView sub = Ui.label(this, "Drawings, site markup and MEP design", 14, Ui.DIM);
        root.addView(sub);
        TextView manual = Ui.label(this, "\uD83D\uDCD6  How to use MEP \u2014 download the manual (PDF)", 13.5f, Ui.ACCENT);
        manual.setTypeface(Typeface.DEFAULT_BOLD);
        manual.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 2));
        manual.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/pdf");
            i.putExtra(Intent.EXTRA_TITLE, "MEP - User manual.pdf");
            try {
                startActivityForResult(i, REQ_MANUAL);
            } catch (Exception e) {
                Ui.toast(this, "No file picker found on this device");
            }
        });
        root.addView(manual);

        TextView ask = Ui.label(this, "WHAT DO YOU WANT TO DO?", 12, Ui.DIM);
        ask.setTypeface(Typeface.DEFAULT_BOLD);
        ask.setLetterSpacing(0.12f);
        ask.setPadding(0, Ui.dp(this, 24), 0, Ui.dp(this, 8));
        root.addView(ask);

        LinearLayout cards = new LinearLayout(this);
        cards.setOrientation(LinearLayout.HORIZONTAL);
        drawCard = card("\u270E  Draw", "Mark up PDF & DXF drawings: pipes, ducts, equipment, notes, signature, quantities");
        designCard = card("\u25A6  Design", "Draw the rooms: cooling loads, fresh air, water & drainage, and routes laid for you");
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        cl.rightMargin = Ui.dp(this, 6);
        cards.addView(drawCard, cl);
        LinearLayout.LayoutParams cr = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        cr.leftMargin = Ui.dp(this, 6);
        cards.addView(designCard, cr);
        root.addView(cards);
        reviewCard = card("\u2611  Review", "Contractor's drawing against the consultant's: differences in colour, changed sizes, load check, comment sheet");
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rl.topMargin = Ui.dp(this, 12);
        root.addView(reviewCard, rl);
        calcsCard = card("\u2211  Calculations", "Water supply, drainage, rainwater, fire fighting, HVAC \u2014 calculations with PDF & Excel reports");
        LinearLayout.LayoutParams kl = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        kl.topMargin = Ui.dp(this, 12);
        root.addView(calcsCard, kl);
        calcsCard.setBackground(Ui.round(Ui.CARD, Ui.dp(this, 14)));
        calcsCard.setOnClickListener(v -> startActivity(new Intent(this, com.calcs.app.MainActivity.class)));
        drawCard.setOnClickListener(v -> choose(0));
        designCard.setOnClickListener(v -> choose(1));
        reviewCard.setOnClickListener(v -> choose(2));

        files = new LinearLayout(this);
        files.setOrientation(LinearLayout.VERTICAL);
        openBtn = Ui.label(this, "Open drawing", 17, 0xFF15161A);
        openBtn.setTypeface(Typeface.DEFAULT_BOLD);
        openBtn.setGravity(Gravity.CENTER);
        openBtn.setBackground(Ui.round(Ui.ACCENT, Ui.dp(this, 14)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 54));
        lp.topMargin = Ui.dp(this, 20);
        files.addView(openBtn, lp);
        openBtn.setOnClickListener(v -> pick());

        TextView recent = Ui.label(this, "RECENT", 12, Ui.DIM);
        recent.setTypeface(Typeface.DEFAULT_BOLD);
        recent.setLetterSpacing(0.12f);
        recent.setPadding(0, Ui.dp(this, 24), 0, Ui.dp(this, 8));
        files.addView(recent);

        ScrollView sv = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        files.addView(sv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(files, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        styleCards();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("mode", mode);
    }

    private LinearLayout card(String head, String body) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 14);
        c.setPadding(pad, pad, pad, pad);
        TextView h = Ui.label(this, head, 19, Ui.TEXT);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        c.addView(h);
        TextView t = Ui.label(this, body, 12.5f, Ui.DIM);
        t.setPadding(0, Ui.dp(this, 6), 0, 0);
        c.addView(t);
        c.setClickable(true);
        return c;
    }

    private void choose(int m) {
        mode = m;
        styleCards();
        fill();
    }

    private void styleCards() {
        android.graphics.drawable.GradientDrawable a = Ui.round(mode == 0 ? 0x33FFB020 : Ui.CARD, Ui.dp(this, 14));
        if (mode == 0) a.setStroke(Ui.dp(this, 2), Ui.ACCENT);
        drawCard.setBackground(a);
        android.graphics.drawable.GradientDrawable d = Ui.round(mode == 1 ? 0x33FFB020 : Ui.CARD, Ui.dp(this, 14));
        if (mode == 1) d.setStroke(Ui.dp(this, 2), Ui.ACCENT);
        designCard.setBackground(d);
        android.graphics.drawable.GradientDrawable r = Ui.round(mode == 2 ? 0x33FFB020 : Ui.CARD, Ui.dp(this, 14));
        if (mode == 2) r.setStroke(Ui.dp(this, 2), Ui.ACCENT);
        reviewCard.setBackground(r);
        files.setVisibility(mode < 0 ? View.GONE : View.VISIBLE);
        openBtn.setText(mode == 1 ? "Open a plan to design on" : mode == 2 ? "Open the contractor's drawing" : "Open drawing");
    }

    @Override
    protected void onResume() {
        super.onResume();
        fill();
    }

    private void fill() {
        list.removeAllViews();
        if (mode < 0) return;
        ArrayList<String[]> recents = Store.recents(this);
        if (recents.isEmpty()) {
            list.addView(Ui.label(this, "Files you open will show here.", 14, Ui.DIM));
            return;
        }
        for (final String[] r : recents) {
            TextView row = Ui.label(this, r[1], 15, Ui.TEXT);
            row.setSingleLine(true);
            row.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(Ui.round(Ui.CARD, Ui.dp(this, 12)));
            row.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 52));
            lp.bottomMargin = Ui.dp(this, 8);
            list.addView(row, lp);
            row.setOnClickListener(v -> view(Uri.parse(r[0])));
            row.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    Store.removeRecent(MainActivity.this, r[0]);
                    fill();
                    Ui.toast(MainActivity.this, "Removed from the list (the file is not deleted)");
                    return true;
                }
            });
        }
    }

    private void pick() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        // DXF files are reported under many different types, so every file is offered.
        i.setType("*/*");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_OPEN);
        } catch (Exception e) {
            Ui.toast(this, "No file picker found on this device");
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_MANUAL && res == RESULT_OK && data != null && data.getData() != null) {
            final Uri out = data.getData();
            new Thread(() -> {
                String msg;
                try (java.io.OutputStream os = getContentResolver().openOutputStream(out)) {
                    Manual.write(this, os);
                    msg = "Manual saved \u2014 open it from your files";
                } catch (Exception e) {
                    msg = "Couldn't save the manual: " + e.getMessage();
                }
                final String m = msg;
                runOnUiThread(() -> {
                    Ui.toast(this, m);
                    // open it straight away in a PDF viewer, if there is one
                    try {
                        Intent v = new Intent(Intent.ACTION_VIEW);
                        v.setDataAndType(out, "application/pdf");
                        v.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        startActivity(v);
                    } catch (Exception ignored) {
                    }
                });
            }, "sheet-manual").start();
            return;
        }
        if (req != REQ_OPEN || res != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        // Keep the right to read (and, where allowed, overwrite) this file later.
        try {
            getContentResolver().takePersistableUriPermission(u,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (Exception e) {
            try {
                getContentResolver().takePersistableUriPermission(u,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {
            }
        }
        Store.addRecent(this, u.toString(), Ui.displayName(this, u));
        view(u);
    }

    private void view(Uri u) {
        Intent i = new Intent(this, ViewerActivity.class);
        i.setData(u);
        i.putExtra("mode", mode);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        startActivity(i);
    }
}
