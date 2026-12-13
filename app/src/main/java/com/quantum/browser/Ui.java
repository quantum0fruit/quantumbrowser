package com.quantum.browser;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Små hjælpere til at bygge brugerfladen i kode (ingen XML-layouts). */
final class Ui {
    static final int BG = 0xFF0E1226;
    static final int SURF = 0xFF1A2040;
    static final int SURF2 = 0xFF252D58;
    static final int TEXT = 0xFFE8EAF6;
    static final int DIM = 0xFF9AA3C7;
    static final int ACC = 0xFFF2A93B;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService POOL = Executors.newCachedThreadPool();

    static void main(Runnable r) { MAIN.post(r); }
    static void cancel(Runnable r) { MAIN.removeCallbacks(r); }
    static void later(Runnable r, long ms) { MAIN.postDelayed(r, ms); }
    static void bg(Runnable r) { POOL.execute(r); }

    static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable round(Context c, int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    /** Baggrund med tryk-effekt (ripple). */
    static android.graphics.drawable.Drawable ripple(Context c, int color, int radiusDp) {
        GradientDrawable base = round(c, color, radiusDp);
        GradientDrawable mask = round(c, 0xFFFFFFFF, radiusDp);
        return new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33FFFFFF), base, mask);
    }

    static TextView text(Context c, String s, int sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    static TextView bold(Context c, String s, int sp, int color) {
        TextView t = text(c, s, sp, color);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    static Button btn(Context c, String label, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(TEXT);
        b.setTextSize(14);
        b.setBackground(ripple(c, SURF2, 10));
        b.setPadding(dp(c, 14), 0, dp(c, 14), 0);
        b.setMinHeight(dp(c, 40));
        b.setMinimumHeight(dp(c, 40));
        b.setOnClickListener(l);
        return b;
    }

    static Button primary(Context c, String label, View.OnClickListener l) {
        Button b = btn(c, label, l);
        b.setBackground(ripple(c, ACC, 10));
        b.setTextColor(0xFF1A1200);
        return b;
    }

    static LinearLayout vbox(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout hbox(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    static LinearLayout.LayoutParams weight(float w) {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w);
    }

    static AlertDialog.Builder dlg(Context c) {
        return new AlertDialog.Builder(c, android.R.style.Theme_Material_Dialog_Alert);
    }

    /** En enkel menu: en liste af valg. */
    static void choose(Context c, String title, String[] labels, final Runnable[] actions) {
        AlertDialog.Builder b = dlg(c);
        if (title != null) b.setTitle(title);
        b.setItems(labels, (d, which) -> {
            d.dismiss();
            if (which >= 0 && which < actions.length && actions[which] != null) {
                final Runnable a = actions[which];
                main(a);
            }
        });
        b.show();
    }

    /** Fuldskærmsdialog med titel og luk-knap. Indholdet (body) lægges under titlen. */
    static Dialog full(Context c, String title, View body, boolean scroll) {
        final Dialog d = new Dialog(c, android.R.style.Theme_Material_NoActionBar);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(BG));
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            w.setStatusBarColor(BG);
            w.setNavigationBarColor(BG);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }
        LinearLayout root = vbox(c);
        root.setBackgroundColor(BG);
        LinearLayout head = hbox(c);
        head.setPadding(dp(c, 16), dp(c, 10), dp(c, 8), dp(c, 10));
        TextView t = bold(c, title, 18, TEXT);
        head.addView(t, weight(1));
        FrameLayout xw = new FrameLayout(c);
        xw.setBackground(ripple(c, Color.TRANSPARENT, 22));
        xw.setOnClickListener(v -> d.dismiss());
        FrameLayout.LayoutParams xp = new FrameLayout.LayoutParams(dp(c, 22), dp(c, 22), Gravity.CENTER);
        xw.addView(new Icon(c, Icon.CLOSE, TEXT), xp);
        head.addView(xw, lp(dp(c, 44), dp(c, 44)));
        root.addView(head, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (scroll) {
            ScrollView sv = new ScrollView(c);
            sv.addView(body);
            root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        } else {
            root.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }
        d.setContentView(root);
        return d;
    }

    static void pad(View v, Context c, int l, int t, int r, int b) {
        v.setPadding(dp(c, l), dp(c, t), dp(c, r), dp(c, b));
    }

    static LinearLayout card(Context c) {
        LinearLayout l = vbox(c);
        l.setBackground(round(c, SURF, 12));
        pad(l, c, 14, 12, 14, 12);
        LinearLayout.LayoutParams p = lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(0, 0, 0, dp(c, 10));
        l.setLayoutParams(p);
        return l;
    }
}
