package com.quantum.browser;

import android.app.Dialog;
import android.content.Context;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/** AI-chat (kører på din egen Cloudflare). Kan bruge den åbne side som baggrund. */
final class AiChat {
    private static JSONArray history = null;

    static void show(final MainActivity a) {
        final Context c = a;
        if (history == null) history = a.store.arr("chat");

        final LinearLayout root = Ui.vbox(c);
        final LinearLayout msgs = Ui.vbox(c);
        Ui.pad(msgs, c, 12, 8, 12, 8);
        final ScrollView sv = new ScrollView(c);
        sv.addView(msgs);
        final TextView status = Ui.text(c, "AI kører på din egen Cloudflare.", 12, Ui.DIM);
        Ui.pad(status, c, 16, 0, 16, 6);
        root.addView(status);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final CheckBox useCtx = new CheckBox(c);
        useCtx.setText("Brug den åbne side");
        useCtx.setTextColor(Ui.TEXT);
        useCtx.setChecked(true);
        Ui.pad(useCtx, c, 12, 0, 12, 0);

        final EditText input = new EditText(c);
        input.setHint("Spørg om noget …");
        input.setHintTextColor(Ui.DIM);
        input.setTextColor(Ui.TEXT);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setMaxLines(4);
        input.setBackground(Ui.round(c, Ui.SURF, 12));
        Ui.pad(input, c, 12, 8, 12, 8);

        final Runnable[] paint = new Runnable[1];
        final boolean[] busy = {false};

        paint[0] = () -> {
            msgs.removeAllViews();
            if (history.length() == 0) {
                msgs.addView(Ui.text(c, "Stil et spørgsmål, eller brug en af knapperne. Samtalen gemmes kun på din telefon.", 14, Ui.DIM));
            }
            for (int i = 0; i < history.length(); i++) {
                JSONObject m = history.optJSONObject(i);
                if (m != null) msgs.addView(bubble(c, m.optString("role"), m.optString("content"), m.optString("note")));
            }
            sv.post(() -> sv.fullScroll(ScrollView.FOCUS_DOWN));
        };

        final java.util.function.BiConsumer<String, Boolean> send = new java.util.function.BiConsumer<String, Boolean>() {
            @Override public void accept(final String text, final Boolean fallback) {
                final String q = text.trim();
                if (q.isEmpty() || busy[0]) return;
                busy[0] = true;
                add("user", q, "");
                paint[0].run();
                final TextView wait = bubble(c, "assistant", "Tænker …", "");
                msgs.addView(wait);
                sv.post(() -> sv.fullScroll(ScrollView.FOCUS_DOWN));
                final Tab t = a.activeTab();
                if (useCtx.isChecked() && t != null && !t.incognito && t.url != null && t.url.startsWith("http")) {
                    a.pageText(t, page -> answer(q, page, t, fallback));
                } else {
                    answer(q, "", t, fallback);
                }
            }

            private void answer(final String q, final String page, final Tab t, final boolean fallback) {
                Ui.bg(() -> {
                    String reply;
                    String note = "";
                    try {
                        JSONArray m = new JSONArray();
                        if (page != null && !page.isEmpty()) {
                            String ctx = page.length() > 7000 ? page.substring(0, 7000) : page;
                            m.put(new JSONObject().put("role", "system").put("content",
                                    "Brugeren ser siden \"" + (t == null ? "" : t.title) + "\" (" + (t == null ? "" : t.url)
                                            + "). Brug kun denne tekst, når du svarer om siden, og sig til, hvis svaret ikke står i den:\n\n" + ctx));
                        }
                        int from = Math.max(0, history.length() - 10);
                        for (int i = from; i < history.length(); i++) {
                            JSONObject h = history.getJSONObject(i);
                            m.put(new JSONObject().put("role", h.optString("role")).put("content", h.optString("content")));
                        }
                        reply = a.ai.ask(m, 500);
                        if (reply.isEmpty()) reply = "(tomt svar)";
                    } catch (Exception e) {
                        if (fallback && page != null && !page.isEmpty()) {
                            reply = Reader.extractiveOf(page, 4);
                            note = "Uden AI: sætninger udvalgt ordret fra siden.";
                        } else {
                            reply = "Det lykkedes ikke: " + e.getMessage();
                            note = "Tjek, at Workers AI-bindingen (AI) er tilføjet på din Worker.";
                        }
                    }
                    final String r = reply, n = note;
                    Ui.main(() -> {
                        add("assistant", r, n);
                        busy[0] = false;
                        paint[0].run();
                    });
                });
            }

            private void add(String role, String content, String note) {
                try { history.put(new JSONObject().put("role", role).put("content", content).put("note", note)); } catch (Exception ignored) { }
                while (history.length() > 30) history.remove(0);
                a.store.setArr("chat", history);
            }
        };

        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = Ui.hbox(c);
        Ui.pad(chips, c, 12, 4, 12, 4);
        chips.addView(chip(c, "Opsummér siden", v -> { useCtx.setChecked(true); send.accept("Opsummér siden i 4-5 punkter.", true); }));
        chips.addView(chip(c, "Forklar enkelt", v -> { useCtx.setChecked(true); send.accept("Forklar indholdet af siden så enkelt som muligt.", false); }));
        chips.addView(chip(c, "Hvad er vigtigst?", v -> { useCtx.setChecked(true); send.accept("Hvad er de 3 vigtigste ting på siden?", true); }));
        chips.addView(chip(c, "Ryd samtalen", v -> { history = new JSONArray(); a.store.setArr("chat", history); paint[0].run(); }));
        hs.addView(chips);
        root.addView(hs);
        root.addView(useCtx);

        LinearLayout row = Ui.hbox(c);
        Ui.pad(row, c, 12, 4, 12, 10);
        row.addView(input, Ui.weight(1));
        row.addView(Ui.primary(c, "Send", v -> {
            String s = input.getText().toString();
            input.setText("");
            send.accept(s, false);
        }), Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(row);

        Dialog d = Ui.full(c, "AI-chat", root, false);
        paint[0].run();
        d.show();
    }

    private static android.view.View chip(Context c, String label, android.view.View.OnClickListener l) {
        TextView t = Ui.text(c, label, 13, Ui.TEXT);
        t.setBackground(Ui.round(c, Ui.SURF2, 16));
        Ui.pad(t, c, 12, 7, 12, 7);
        t.setOnClickListener(l);
        LinearLayout.LayoutParams p = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(0, 0, Ui.dp(c, 8), 0);
        t.setLayoutParams(p);
        return t;
    }

    private static TextView bubble(Context c, String role, String text, String note) {
        boolean me = "user".equals(role);
        TextView t = Ui.text(c, note == null || note.isEmpty() ? text : text + "\n\n" + note, 14, Ui.TEXT);
        t.setBackground(Ui.round(c, me ? 0xFF4A3B12 : Ui.SURF, 14));
        t.setTextIsSelectable(true);
        Ui.pad(t, c, 12, 9, 12, 9);
        LinearLayout.LayoutParams p = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.gravity = me ? Gravity.END : Gravity.START;
        p.setMargins(me ? Ui.dp(c, 40) : 0, 0, me ? 0 : Ui.dp(c, 40), Ui.dp(c, 8));
        t.setLayoutParams(p);
        return t;
    }
}
