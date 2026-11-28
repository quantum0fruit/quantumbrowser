package com.quantum.browser;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Menu der glider op nedefra (bedre at nå med tommelfingeren end en dialog). */
final class Sheet {
    private static final class Entry {
        int icon; String label; String hint; Runnable action; boolean chevron;
    }

    private final Context c;
    private final String title;
    private final List<Entry> quick = new ArrayList<>();
    private final List<Entry> rows = new ArrayList<>();

    Sheet(Context c, String title) { this.c = c; this.title = title; }

    private static Entry entry(int icon, String label, String hint, Runnable a, boolean chevron) {
        Entry e = new Entry();
        e.icon = icon; e.label = label; e.hint = hint; e.action = a; e.chevron = chevron;
        return e;
    }

    /** Store knapper øverst (højst fire). */
    Sheet quick(int icon, String label, Runnable a) { quick.add(entry(icon, label, null, a, false)); return this; }

    Sheet row(int icon, String label, Runnable a) { rows.add(entry(icon, label, null, a, false)); return this; }

    Sheet row(int icon, String label, String hint, Runnable a) { rows.add(entry(icon, label, hint, a, false)); return this; }

    /** En række der åbner en undermenu. */
    Sheet sub(int icon, String label, Runnable a) { rows.add(entry(icon, label, null, a, true)); return this; }

    void show() {
        final Dialog d = new Dialog(c, android.R.style.Theme_Material_Dialog_NoActionBar);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.getAttributes().windowAnimations = android.R.style.Animation_InputMethod;
            w.setNavigationBarColor(Ui.SURF);
        }
        LinearLayout box = Ui.vbox(c);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Ui.SURF);
        float r = Ui.dp(c, 22);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        box.setBackground(bg);
        Ui.pad(box, c, 8, 10, 8, 10);

        View grab = new View(c);
        grab.setBackground(Ui.round(c, 0x44FFFFFF, 3));
        LinearLayout.LayoutParams gp = Ui.lp(Ui.dp(c, 36), Ui.dp(c, 4));
        gp.gravity = Gravity.CENTER_HORIZONTAL;
        gp.setMargins(0, 0, 0, Ui.dp(c, 8));
        box.addView(grab, gp);

        if (title != null) {
            TextView t = Ui.bold(c, title, 15, Ui.DIM);
            Ui.pad(t, c, 12, 2, 12, 8);
            box.addView(t);
        }

        if (!quick.isEmpty()) {
            LinearLayout qrow = Ui.hbox(c);
            for (Entry e : quick) {
                LinearLayout cell = Ui.vbox(c);
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                cell.setBackground(Ui.ripple(c, Ui.SURF2, 14));
                Ui.pad(cell, c, 4, 12, 4, 10);
                cell.addView(new Icon(c, e.icon, Ui.TEXT), Ui.lp(Ui.dp(c, 24), Ui.dp(c, 24)));
                TextView l = Ui.text(c, e.label, 12, Ui.TEXT);
                l.setGravity(Gravity.CENTER);
                l.setSingleLine(true);
                LinearLayout.LayoutParams lp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.topMargin = Ui.dp(c, 6);
                cell.addView(l, lp);
                final Runnable a = e.action;
                cell.setOnClickListener(v -> { d.dismiss(); if (a != null) Ui.main(a); });
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                cp.setMargins(Ui.dp(c, 4), 0, Ui.dp(c, 4), 0);
                qrow.addView(cell, cp);
            }
            LinearLayout.LayoutParams qp = Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            qp.bottomMargin = Ui.dp(c, 8);
            box.addView(qrow, qp);
        }

        LinearLayout list = Ui.vbox(c);
        for (Entry e : rows) {
            LinearLayout row = Ui.hbox(c);
            row.setBackground(Ui.ripple(c, Color.TRANSPARENT, 12));
            Ui.pad(row, c, 12, 0, 8, 0);
            row.addView(new Icon(c, e.icon, Ui.TEXT), Ui.lp(Ui.dp(c, 22), Ui.dp(c, 22)));
            LinearLayout txt = Ui.vbox(c);
            txt.addView(Ui.text(c, e.label, 16, Ui.TEXT));
            if (e.hint != null) txt.addView(Ui.text(c, e.hint, 12, Ui.DIM));
            LinearLayout.LayoutParams tp = Ui.weight(1);
            tp.leftMargin = Ui.dp(c, 16);
            row.addView(txt, tp);
            if (e.chevron) row.addView(new Icon(c, Icon.CHEVRON, Ui.DIM), Ui.lp(Ui.dp(c, 22), Ui.dp(c, 22)));
            final Runnable a = e.action;
            row.setOnClickListener(v -> { d.dismiss(); if (a != null) Ui.main(a); });
            list.addView(row, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 50)));
        }

        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        int maxH = (int) (dm.heightPixels * 0.72f);
        ScrollView sv = new ScrollView(c);
        sv.addView(list);
        sv.setVerticalScrollBarEnabled(false);
        int est = rows.size() * Ui.dp(c, 50);
        box.addView(sv, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, est > maxH ? maxH : ViewGroup.LayoutParams.WRAP_CONTENT));
        d.setContentView(box);
        d.setCanceledOnTouchOutside(true);
        d.show();
        // Bredden skal sættes efter show(), ellers krymper dialogen til indholdets bredde
        Window w2 = d.getWindow();
        if (w2 != null) {
            w2.getDecorView().setPadding(0, 0, 0, 0);
            android.view.WindowManager.LayoutParams lp = w2.getAttributes();
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            lp.gravity = Gravity.BOTTOM;
            lp.dimAmount = 0.55f;
            w2.setAttributes(lp);
            w2.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
    }
}
