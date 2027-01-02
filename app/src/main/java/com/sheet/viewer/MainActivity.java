package com.sheet.viewer;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;

/** Start screen: first choose Draw (markup) or Design (rooms, loads, routes), then the drawing. */
public final class MainActivity extends Activity {
    private static final int REQ_OPEN = 1, REQ_MANUAL = 2;
    private LinearLayout root, list, files;
    private LinearLayout hero;
    private LinearLayout drawCard, designCard, reviewCard, calcsCard;
    private TextView openBtn;
    /** 0 draw, 1 design, -1 not chosen yet (asked every time the app opens). */
    private int mode = -1;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (b != null) mode = b.getInt("mode", -1);

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16), 0);

        // the top row: badge, name, colours, manual
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView badge = new ImageView(this);
        badge.setImageResource(R.drawable.i_pencil_ruler);
        badge.setColorFilter(Skin.ON);
        int bp = Ui.dp(this, 10);
        badge.setPadding(bp, bp, bp, bp);
        badge.setBackground(Skin.main(this, 15));
        top.addView(badge, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));
        TextView title = Ui.label(this, "MEP", 25, Ui.TEXT);
        title.setTypeface(Ui.BOLD);
        title.setPadding(Ui.dp(this, 12), 0, 0, 0);
        top.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(round(R.drawable.i_palette, "Colours", v -> colours()));
        top.addView(round(R.drawable.i_book_open, "Download the manual (PDF)", v -> {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/pdf");
            i.putExtra(Intent.EXTRA_TITLE, "MEP - User manual.pdf");
            try {
                startActivityForResult(i, REQ_MANUAL);
            } catch (Exception e) {
                Ui.toast(this, "No file picker found on this device");
            }
        }));
        root.addView(top);

        // the sun-and-hills card; it steps aside on short screens and once a job is picked
        hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setGravity(Gravity.CENTER_VERTICAL);
        hero.setMinimumHeight(Ui.dp(this, 150));
        hero.setBackground(Skin.hero(this, Skin.now, 32));
        hero.setPadding(Ui.dp(this, 22), Ui.dp(this, 18), Ui.dp(this, 22), Ui.dp(this, 18));
        TextView big = Ui.label(this, "What are you\nworking on?", 29, 0xFFFFFFFF);
        big.setTypeface(Ui.BOLD);
        big.setLineSpacing(0, 0.95f);
        hero.addView(big);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hp.topMargin = Ui.dp(this, 14);
        root.addView(hero, hp);

        drawCard = card(0, "Draw", "Mark up PDF & DXF: pipes, ducts, equipment, notes, signature, quantities");
        designCard = card(1, "Design", "Rooms, cooling loads, fresh air, water & drainage, routes laid for you");
        reviewCard = card(2, "Review", "Contractor against consultant: differences, sizes, load check, comments");
        calcsCard = card(3, "Calculations", "Water, drainage, rain, fire, HVAC, with PDF & Excel reports");
        root.addView(pair(drawCard, designCard));
        root.addView(pair(reviewCard, calcsCard));
        // fixture units: the standard ones beside the user's own
        TextView units = Ui.label(this, "\u2261   Fixture units  \u2014  standard & your own", 15, Ui.TEXT);
        units.setTypeface(Ui.BOLD);
        units.setGravity(Gravity.CENTER_VERTICAL);
        units.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), 0);
        Skin.press(units, Skin.card(this, 22));
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 54));
        ulp.topMargin = Ui.dp(this, 12);
        root.addView(units, ulp);
        units.setOnClickListener(v -> startActivity(new android.content.Intent(this, UnitsActivity.class)));
        calcsCard.setOnClickListener(v -> startActivity(new Intent(this, com.calcs.app.MainActivity.class)));
        drawCard.setOnClickListener(v -> choose(0));
        designCard.setOnClickListener(v -> choose(1));
        reviewCard.setOnClickListener(v -> choose(2));

        files = new LinearLayout(this);
        files.setOrientation(LinearLayout.VERTICAL);
        openBtn = Ui.label(this, "Open drawing", 17, Ui.ON);
        openBtn.setTypeface(Ui.BOLD);
        openBtn.setGravity(Gravity.CENTER);
        Skin.press(openBtn, Skin.main(this, 20));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 56));
        lp.topMargin = Ui.dp(this, 16);
        files.addView(openBtn, lp);
        openBtn.setOnClickListener(v -> pick());

        TextView recent = Ui.label(this, "Recent", 18, Ui.TEXT);
        recent.setTypeface(Ui.BOLD);
        recent.setPadding(Ui.dp(this, 4), Ui.dp(this, 18), 0, Ui.dp(this, 8));
        files.addView(recent);

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        files.addView(sv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(files, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        styleCards();
        if (b == null) for (int k = 0; k < 4; k++) Skin.rise(root.getChildAt(k), k);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("mode", mode);
    }

    /** Each job's own colours (light corner, deep corner) and icon. */
    private static final int[] TINT = {0xFFFF8A4C, 0xFF7C83FF, 0xFF2FC08A, 0xFFE05AAE}, DEEP = {0xFFC23A4B, 0xFF3F33BD, 0xFF07695A, 0xFF7A2C9E},
            ICON = {R.drawable.i_pencil_ruler, R.drawable.i_layout_dashboard, R.drawable.i_clipboard_check, R.drawable.i_calculator};

    private LinearLayout card(int k, String head, String body) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 16);
        c.setPadding(pad, pad, pad, pad);
        ImageView icon = new ImageView(this);
        icon.setImageResource(ICON[k]);
        icon.setColorFilter(0xFFFFFFFF);
        int q = Ui.dp(this, 11);
        icon.setPadding(q, q, q, q);
        icon.setBackground(Skin.LIGHT ? Skin.blend(this, TINT[k], Skin.mix(TINT[k], DEEP[k], 0.55f), 17) : Skin.glass(this, 17));
        c.addView(icon, new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
        TextView h = Ui.label(this, head, 21, Skin.LIGHT ? Ui.TEXT : 0xFFFFFFFF);
        h.setTypeface(Ui.BOLD);
        h.setPadding(0, Ui.dp(this, 12), 0, 0);
        c.addView(h);
        TextView t = Ui.label(this, body, 13, Skin.LIGHT ? 0xFF4A4552 : 0xF2FFFFFF);
        t.setPadding(0, Ui.dp(this, 4), 0, 0);
        c.addView(t);
        return c;
    }

    private LinearLayout pair(View a, View b) {
        LinearLayout r = new LinearLayout(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 12);
        r.setLayoutParams(lp);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        l.rightMargin = Ui.dp(this, 6);
        r.addView(a, l);
        LinearLayout.LayoutParams m = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        m.leftMargin = Ui.dp(this, 6);
        r.addView(b, m);
        return r;
    }

    /** A round button in the top row. */
    private View round(int icon, String says, View.OnClickListener on) {
        ImageView v = new ImageView(this);
        v.setImageResource(icon);
        v.setColorFilter(Ui.TEXT);
        int p = Ui.dp(this, 13);
        v.setPadding(p, p, p, p);
        v.setContentDescription(says);
        v.setTooltipText(says);
        Skin.press(v, Skin.card(this, 50));
        v.setOnClickListener(on);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48));
        lp.leftMargin = Ui.dp(this, 10);
        v.setLayoutParams(lp);
        return v;
    }

    /** Seven palettes, each shown as a small glowing card. The whole app changes at once; drawings and reports don't. */
    private void colours() {
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 16);
        grid.setPadding(p, Ui.dp(this, 14), p, p);
        android.app.AlertDialog d = new android.app.AlertDialog.Builder(this, Skin.dialog()).setTitle("Colours").setView(grid).create();
        for (int r = 0; r < 3; r++) {
            LinearLayout line = new LinearLayout(this);
            // the light one first, across the whole line
            for (int k = 0; k < (r == 0 ? 1 : 3); k++) {
                final int i = r == 0 ? Skin.WARM : (r - 1) * 3 + k;
                LinearLayout cell = new LinearLayout(this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setPadding(Ui.dp(this, 5), Ui.dp(this, 5), Ui.dp(this, 5), Ui.dp(this, 8));
                View pic = new View(this);
                pic.setBackground(Skin.hero(this, i, 18));
                cell.addView(pic, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 76)));
                TextView n = Ui.label(this, Skin.NAMES[i], 14, Ui.TEXT);
                if (i == Skin.now) n.setTypeface(Ui.BOLD);
                n.setGravity(Gravity.CENTER);
                n.setPadding(0, Ui.dp(this, 6), 0, 0);
                cell.addView(n);
                android.graphics.drawable.GradientDrawable edge = Ui.round(0, Ui.dp(this, 24));
                if (i == Skin.now) edge.setStroke(Ui.dp(this, 2), Ui.ACCENT);
                Skin.press(cell, edge);
                cell.setOnClickListener(v -> {
                    d.dismiss();
                    if (i == Skin.now) return;
                    Skin.choose(this, i);
                    Ui.colours(this);
                    recreate();
                });
                line.addView(cell, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            }
            grid.addView(line);
        }
        d.show();
    }

    private void choose(int m) {
        android.transition.TransitionManager.beginDelayedTransition(root,
                new android.transition.AutoTransition().setOrdering(android.transition.TransitionSet.ORDERING_TOGETHER).setDuration(260).setInterpolator(Skin.SMOOTH));
        mode = m;
        styleCards();
        fill();
    }

    /** Once a job is picked the cards shrink to their names, leaving room for the files; the picked one is ringed. */
    private void styleCards() {
        LinearLayout[] all = {drawCard, designCard, reviewCard, calcsCard};
        for (int k = 0; k < 4; k++) {
            android.graphics.drawable.GradientDrawable g = Skin.LIGHT
                    ? Skin.blend(this, Skin.mix(0xFFFFFFFF, TINT[k], 0.20f), Skin.mix(0xFFFFFFFF, TINT[k], 0.42f), 28)
                    : Skin.blend(this, TINT[k], DEEP[k], 28);
            if (mode == k) g.setStroke(Ui.dp(this, 3), Skin.LIGHT ? DEEP[k] : 0xFFFFFFFF);
            Skin.press(all[k], g);
            all[k].setAlpha(mode < 0 || mode == k ? 1f : 0.6f);
            all[k].setMinimumHeight(mode < 0 ? Ui.dp(this, 216) : 0);
            all[k].getChildAt(2).setVisibility(mode < 0 ? View.VISIBLE : View.GONE);
        }
        hero.setVisibility(mode < 0 && getResources().getConfiguration().screenHeightDp >= 700 ? View.VISIBLE : View.GONE);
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
            Skin.press(row, Skin.card(this, 20));
            android.graphics.drawable.Drawable paper = getDrawable(R.drawable.i_file_text).mutate();
            paper.setTint(Ui.ACCENT);
            paper.setBounds(0, 0, Ui.dp(this, 20), Ui.dp(this, 20));
            row.setCompoundDrawables(paper, null, null, null);
            row.setCompoundDrawablePadding(Ui.dp(this, 12));
            row.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 56));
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
