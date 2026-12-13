package com.quantum.browser;

import android.app.Dialog;
import android.content.Context;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import android.view.View;
import android.widget.Button;
import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TimeZone;

/** Panelerne: bogmærker, historik, sidelæser, Dream Mode, tidszoner, privatliv og indstillinger. */
final class Panels {

    // ------------------------------------------------------------------ bogmærker / historik
    static void bookmarks(final MainActivity a) {
        list(a, "Bogmærker", "bookmarks", false, "Ingen bogmærker endnu. Brug menuen → Gem bogmærke.", null);
    }

    static void history(final MainActivity a) {
        list(a, "Historik", "history", true, "Ingen historik endnu.", () -> {
            a.store.setArr("history", new JSONArray());
            Toast.makeText(a, "Historikken er ryddet", Toast.LENGTH_SHORT).show();
        });
    }

    private static void list(final MainActivity a, String title, final String key, final boolean isHistory, String empty, final Runnable clear) {
        final Context c = a;
        final LinearLayout body = Ui.vbox(c);
        Ui.pad(body, c, 12, 4, 12, 16);
        final Dialog d = Ui.full(c, title, body, true);
        final Runnable[] fill = new Runnable[1];
        fill[0] = () -> {
            body.removeAllViews();
            if (clear != null) {
                body.addView(Ui.btn(c, "Ryd alt", v -> { clear.run(); fill[0].run(); }));
            }
            JSONArray arr = a.store.arr(key);
            if (arr.length() == 0) body.addView(Ui.text(c, empty, 14, Ui.DIM));
            for (int i = 0; i < arr.length(); i++) {
                final JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                final String url = o.optString("u");
                LinearLayout row = Ui.vbox(c);
                row.setBackground(Ui.round(c, Ui.SURF, 10));
                Ui.pad(row, c, 12, 9, 12, 9);
                LinearLayout.LayoutParams p = Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                p.setMargins(0, Ui.dp(c, 6), 0, 0);
                row.setLayoutParams(p);
                TextView t = Ui.text(c, o.optString("t"), 15, Ui.TEXT);
                t.setSingleLine(true);
                t.setEllipsize(android.text.TextUtils.TruncateAt.END);
                TextView u = Ui.text(c, MainActivity.prettyUrl(url), 12, Ui.DIM);
                u.setSingleLine(true);
                u.setEllipsize(android.text.TextUtils.TruncateAt.END);
                row.addView(t);
                row.addView(u);
                row.setOnClickListener(v -> { d.dismiss(); a.openUrl(url, true, false); });
                row.setOnLongClickListener(v -> {
                    Ui.dlg(c).setTitle("Fjern?").setMessage(o.optString("t"))
                            .setPositiveButton("Fjern", (dd, w) -> {
                                if (isHistory) removeFromHistory(a, url); else a.store.removeBookmark(url);
                                fill[0].run();
                            }).setNegativeButton("Annullér", null).show();
                    return true;
                });
                body.addView(row);
            }
        };
        fill[0].run();
        d.show();
    }

    private static void removeFromHistory(MainActivity a, String url) {
        JSONArray arr = a.store.arr("history");
        JSONArray out = new JSONArray();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && !url.equals(o.optString("u"))) out.put(o);
        }
        a.store.setArr("history", out);
    }

    // ------------------------------------------------------------------ konto
    private static volatile int loginRun = 0;

    static void account(final MainActivity a) {
        final Context c = a;
        final LinearLayout body = Ui.vbox(c);
        Ui.pad(body, c, 14, 6, 14, 20);
        final Dialog d = Ui.full(c, "Konto", body, true);
        d.setOnDismissListener(x -> loginRun++);
        final TextView status = Ui.text(c, "", 13, Ui.ACC);
        final Runnable[] draw = new Runnable[1];
        draw[0] = () -> {
            body.removeAllViews();
            if (Account.loggedIn(a.store)) {
                body.addView(Ui.bold(c, a.store.str("accountEmail", ""), 16, Ui.TEXT));
                body.addView(Ui.text(c, "Logget ind. Bogmærker synkroniseres med dine andre enheder på samme konto (nye bogmærker flettes ind; sletninger følger ikke med).", 13, Ui.DIM));
                body.addView(Ui.primary(c, "Synkronisér bogmærker nu", v -> {
                    status.setText("Synkroniserer…");
                    Ui.bg(() -> {
                        String m;
                        try { m = Account.syncBookmarks(a.store) + " bogmærker er synkroniseret."; } catch (Exception e) { m = "Det lykkedes ikke: " + e.getMessage(); }
                        final String mm = m;
                        Ui.main(() -> status.setText(mm));
                    });
                }));
                body.addView(Ui.btn(c, "Log ud", v -> { Account.logout(a.store); draw[0].run(); }));
            } else {
                body.addView(Ui.bold(c, "Log ind på Quantum", 16, Ui.TEXT));
                body.addView(Ui.text(c, "Log ind, så dine bogmærker følger med mellem telefon og computer. Quantum får kun din e-mail, aldrig din adgangskode.", 13, Ui.DIM));
                final LinearLayout opts = Ui.vbox(c);
                body.addView(opts);
                Ui.bg(() -> {
                    JSONObject pr;
                    try { pr = Account.req("GET", "/api/auth/providers", null, null); } catch (Exception e) { pr = new JSONObject(); }
                    final JSONObject p = pr;
                    Ui.main(() -> {
                        if (p.optBoolean("email")) emailLogin(a, opts, status, draw[0]);
                        if (p.optBoolean("google")) opts.addView(Ui.primary(c, "Fortsæt med Google (Gmail)", v -> startLogin(a, "google", status, draw[0], d)));
                        if (p.optBoolean("microsoft")) opts.addView(Ui.primary(c, "Fortsæt med Microsoft (Hotmail, Outlook)", v -> startLogin(a, "microsoft", status, draw[0], d)));
                        if (opts.getChildCount() == 0) opts.addView(Ui.text(c, "Login er ikke sat op på serveren endnu (se OPSAETNING.md).", 13, Ui.DIM));
                    });
                });
            }
            if (status.getParent() != null) ((ViewGroup) status.getParent()).removeView(status);
            body.addView(status);
        };
        draw[0].run();
        d.show();
    }

    private static void emailLogin(final MainActivity a, final LinearLayout opts, final TextView status, final Runnable redraw) {
        final Context c = a;
        final EditText mail = new EditText(c);
        mail.setHint("din@e-mail.dk");
        mail.setSingleLine(true);
        mail.setTextColor(Ui.TEXT);
        mail.setHintTextColor(Ui.DIM);
        mail.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        final EditText code = new EditText(c);
        code.setHint("6-cifret kode");
        code.setSingleLine(true);
        code.setTextColor(Ui.TEXT);
        code.setHintTextColor(Ui.DIM);
        code.setInputType(InputType.TYPE_CLASS_NUMBER);
        code.setVisibility(View.GONE);
        final boolean[] sent = {false};
        final Button[] go = new Button[1];
        go[0] = Ui.primary(c, "Send kode til min e-mail", v -> {
            final String em = mail.getText().toString().trim();
            go[0].setEnabled(false);
            if (!sent[0]) {
                status.setText("Sender kode…");
                Ui.bg(() -> {
                    String m = null;
                    try { JSONObject r = Account.req("POST", "/api/auth/email/start", null, new JSONObject().put("email", em)); if (!r.optBoolean("ok")) m = r.optString("error", "Fejl"); }
                    catch (Exception e) { m = e.getMessage(); }
                    final String err = m;
                    Ui.main(() -> {
                        go[0].setEnabled(true);
                        if (err != null) { status.setText("Det lykkedes ikke: " + err); return; }
                        sent[0] = true; mail.setEnabled(false); code.setVisibility(View.VISIBLE); code.requestFocus(); go[0].setText("Log ind");
                        status.setText("Koden er sendt. Tjek din indbakke (og uønsket post).");
                    });
                });
            } else {
                final String cd = code.getText().toString().trim();
                Ui.bg(() -> {
                    String m = null; JSONObject res = null;
                    try { JSONObject r = Account.req("POST", "/api/auth/email/verify", null, new JSONObject().put("email", em).put("code", cd)); if (r.optBoolean("ok")) res = r; else m = r.optString("error", "Fejl"); }
                    catch (Exception e) { m = e.getMessage(); }
                    final String err = m; final JSONObject ok = res;
                    Ui.main(() -> {
                        go[0].setEnabled(true);
                        if (ok == null) { status.setText("Det lykkedes ikke: " + err); return; }
                        Account.apply(a.store, ok);
                        Ui.bg(() -> { try { Account.syncBookmarks(a.store); } catch (Exception ignored) { } });
                        Toast.makeText(a, "Logget ind", Toast.LENGTH_SHORT).show();
                        redraw.run();
                    });
                });
            }
        });
        opts.addView(mail);
        opts.addView(code);
        opts.addView(go[0]);
    }

    private static void startLogin(final MainActivity a, final String provider, final TextView status, final Runnable redraw, final Dialog d) {
        final int my = ++loginRun;
        status.setText("Åbner login…");
        Ui.bg(() -> {
            try {
                JSONObject r = Account.req("POST", "/api/auth/start", null, new JSONObject().put("provider", provider));
                if (!r.optBoolean("ok")) throw new Exception(r.optString("error", "Fejl"));
                final String url = r.getString("url"), state = r.getString("state");
                Ui.main(() -> {
                    status.setText("Log ind i browseren, der åbnede, og vend tilbage hertil. Venter…");
                    try { a.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))); }
                    catch (Exception e) { status.setText("Kunne ikke åbne login-siden."); }
                });
                long t0 = System.currentTimeMillis();
                while (my == loginRun && System.currentTimeMillis() - t0 < 5 * 60000) {
                    Thread.sleep(2000);
                    if (my != loginRun) return;
                    JSONObject p = Account.req("GET", "/api/auth/poll?state=" + state, null, null);
                    if (!p.optBoolean("ok")) throw new Exception(p.optString("error", "Fejl"));
                    if (p.optBoolean("pending")) continue;
                    Account.apply(a.store, p);
                    String m;
                    try { m = "Logget ind. " + Account.syncBookmarks(a.store) + " bogmærker synkroniseret."; } catch (Exception e) { m = "Logget ind, men synkronisering fejlede: " + e.getMessage(); }
                    final String mm = m;
                    Ui.main(() -> { redraw.run(); Toast.makeText(a, mm, Toast.LENGTH_LONG).show(); });
                    return;
                }
                if (my == loginRun) Ui.main(() -> status.setText("Tiden gik. Prøv igen."));
            } catch (Exception e) {
                final String m = e.getMessage();
                Ui.main(() -> status.setText("Det lykkedes ikke: " + m));
            }
        });
    }

    // ------------------------------------------------------------------ importér data
    private static TextView impStatus;

    static void importer(final MainActivity a) {
        final Context c = a;
        final LinearLayout body = Ui.vbox(c);
        Ui.pad(body, c, 14, 4, 14, 20);
        final Dialog d = Ui.full(c, "Importér data", body, true);
        impStatus = Ui.text(c, "", 13, Ui.ACC);

        body.addView(Ui.bold(c, "Fra computeren (Quantum)", 14, Ui.ACC));
        body.addView(Ui.text(c, "Åbn Quantum Browser på computeren → Menu → Mere → Importér data → \"Send til telefonen\". Skriv så koden, der vises, her.", 13, Ui.DIM));
        final EditText code = new EditText(c);
        code.setHint("Kode fra computeren");
        code.setTextColor(Ui.TEXT);
        code.setHintTextColor(Ui.DIM);
        code.setSingleLine(true);
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        body.addView(code);
        body.addView(Ui.primary(c, "Hent fra computeren", v -> {
            final String k = code.getText().toString().trim();
            if (k.length() < 16) { impStatus.setText("Koden er for kort. Kopiér hele koden fra computeren."); return; }
            impStatus.setText("Henter…");
            Ui.bg(() -> {
                try {
                    Importer.Result r = Importer.fetchTransfer(k);
                    int[] n = Importer.merge(a.store, r);
                    Importer.deleteTransfer(k);
                    final String msg = n[0] + " nye bogmærker og " + n[1] + " nye sider i historikken.";
                    Ui.main(() -> impStatus.setText(msg));
                } catch (Exception e) {
                    final String m = e.getMessage();
                    Ui.main(() -> impStatus.setText("Det lykkedes ikke: " + m));
                }
            });
        }));

        body.addView(Ui.bold(c, "Fra en fil", 14, Ui.ACC));
        body.addView(Ui.text(c, "Chrome og Edge på computeren: åbn chrome://bookmarks eller edge://favorites → ⋮ → Eksportér bogmærker. Send filen til telefonen (fx via Drev eller mail), og vælg den her. Virker også med Firefox, Opera og Safari.", 13, Ui.DIM));
        body.addView(Ui.primary(c, "Vælg fil…", v -> a.pickImportFile()));

        body.addView(Ui.bold(c, "Fra Chrome på telefonen", 14, Ui.ACC));
        body.addView(Ui.text(c, "Android lader ikke apps læse hinandens data. Åbn i stedet Chrome på computeren og brug en af metoderne ovenfor.", 13, Ui.DIM));
        body.addView(Ui.text(c, "Adgangskoder og cookies kan ikke importeres.", 12, Ui.DIM));
        body.addView(impStatus);
        d.show();
    }

    static void importFile(final MainActivity a, final android.net.Uri uri) {
        Toast.makeText(a, "Læser filen…", Toast.LENGTH_SHORT).show();
        Ui.bg(() -> {
            String msg;
            try {
                java.io.InputStream is = a.getContentResolver().openInputStream(uri);
                String txt = Importer.readAll(is, 30 * 1024 * 1024);
                is.close();
                if (Pw.looksLikeCsv(txt)) {
                    int[] n = a.pw.importCsv(txt);
                    msg = "Importerede " + n[0] + " adgangskoder" + (n[1] > 0 ? " (" + n[1] + " sprunget over)" : "") + ".";
                } else {
                    int[] n = Importer.merge(a.store, Importer.parse(txt));
                    msg = "Importerede " + n[0] + " bogmærker" + (n[1] > 0 ? " og " + n[1] + " sider" : "") + ".";
                }
            } catch (Exception e) {
                msg = "Det lykkedes ikke: " + e.getMessage();
            }
            final String m = msg;
            Ui.main(() -> {
                Toast.makeText(a, m, Toast.LENGTH_LONG).show();
                if (impStatus != null) impStatus.setText(m);
            });
        });
    }

    // ------------------------------------------------------------------ adgangskoder
    static void passwords(final MainActivity a) {
        final Context c = a;
        final LinearLayout body = Ui.vbox(c);
        Ui.pad(body, c, 12, 4, 12, 16);
        final Dialog d = Ui.full(c, "Adgangskoder", body, true);
        final Runnable[] fill = new Runnable[1];
        fill[0] = () -> {
            body.removeAllViews();
            Switch on = new Switch(c);
            on.setText("Spørg, om adgangskoder skal gemmes, og tilbyd gemte logins");
            on.setTextColor(Ui.TEXT);
            on.setChecked(a.store.bool("pwOn", true));
            on.setOnCheckedChangeListener((b, v) -> a.store.setBool("pwOn", v));
            Ui.pad(on, c, 2, 6, 2, 6);
            body.addView(on);
            body.addView(Ui.text(c, "Krypteres med en nøgle i telefonens sikre lager og bliver kun på telefonen. Du skal bekræfte med skærmlåsen for at se eller kopiere en kode. I inkognito gemmes intet.", 12, Ui.DIM));
            LinearLayout bar = Ui.hbox(c);
            bar.addView(Ui.primary(c, "Tilføj", v -> editPw(a, null, fill[0])));
            bar.addView(Ui.btn(c, "Importér CSV", v -> { d.dismiss(); a.pickImportFile(); }));
            body.addView(bar);
            body.addView(Ui.text(c, "Fra Chrome/Edge på computeren: Eksportér adgangskoder som CSV, send filen til telefonen og vælg den med \"Importér CSV\".", 12, Ui.DIM));
            // ---- synkronisering med computeren (ende-til-ende-krypteret) ----
            body.addView(Ui.text(c, "Synkronisér med computeren", 14, Ui.TEXT));
            if (!Account.loggedIn(a.store)) {
                body.addView(Ui.text(c, "Log ind på din Quantum-konto (menu → Konto) for at synkronisere adgangskoder mellem telefon og computer.", 12, Ui.DIM));
            } else {
                body.addView(Ui.text(c, "Kodene krypteres på enheden med en synk-adgangskode, som kun du kender og som aldrig sendes nogen steder. Serveren ser kun uforståelig data. Brug SAMME synk-adgangskode på telefon og computer. Glemmer du den, kan synkroniserede koder ikke genskabes.", 12, Ui.DIM));
                final EditText sp = new EditText(c);
                sp.setHint(a.pw.hasPass() ? "Ny synk-adgangskode (valgfrit)" : "Vælg en synk-adgangskode (mindst 6 tegn)");
                sp.setSingleLine(true);
                sp.setTextColor(Ui.TEXT);
                sp.setHintTextColor(Ui.DIM);
                sp.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                body.addView(sp);
                final TextView st = Ui.text(c, a.store.str("pwSyncStatus", ""), 12, Ui.DIM);
                LinearLayout sb = Ui.hbox(c);
                sb.addView(Ui.primary(c, a.pw.hasPass() ? "Synkronisér nu" : "Slå til", v -> {
                    String np = sp.getText().toString();
                    if (!np.isEmpty()) {
                        if (np.length() < 6) { st.setText("Synk-adgangskoden skal være mindst 6 tegn."); return; }
                        try { a.pw.setPass(np); } catch (Exception e) { st.setText("Kunne ikke gemme: " + e.getMessage()); return; }
                    } else if (!a.pw.hasPass()) { st.setText("Skriv en synk-adgangskode først."); return; }
                    st.setText("Synkroniserer… (kan tage et par sekunder)");
                    a.pwSyncNow((err, r) -> {
                        String m = err != null ? "Fejl: " + err : "Synkroniseret" + (r.added + r.updated + r.removed > 0 ? " · " + r.added + " nye, " + r.updated + " opdateret, " + r.removed + " fjernet" : "");
                        a.store.setStr("pwSyncStatus", m);
                        fill[0].run();
                    });
                }));
                if (a.pw.hasPass()) sb.addView(Ui.btn(c, "Slå fra", v -> { try { a.pw.setPass(null); } catch (Exception ignored) { } a.store.setStr("pwSyncStatus", ""); fill[0].run(); }));
                body.addView(sb);
                body.addView(st);
            }
            java.util.List<Pw.Item> items = a.pw.all();
            java.util.Collections.sort(items, (x, y) -> x.host().compareTo(y.host()));
            if (items.isEmpty()) body.addView(Ui.text(c, "Ingen gemte adgangskoder endnu. Når du logger ind et sted, spørger Quantum, om koden skal gemmes.", 14, Ui.DIM));
            for (final Pw.Item it : items) {
                LinearLayout row = Ui.vbox(c);
                row.setBackground(Ui.round(c, Ui.SURF, 10));
                Ui.pad(row, c, 12, 9, 12, 9);
                LinearLayout.LayoutParams p = Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                p.setMargins(0, Ui.dp(c, 6), 0, 0);
                row.setLayoutParams(p);
                row.addView(Ui.text(c, it.host(), 15, Ui.TEXT));
                row.addView(Ui.text(c, it.user.isEmpty() ? "(intet brugernavn)" : it.user, 12, Ui.DIM));
                row.setOnClickListener(v -> Ui.choose(c, it.host(), new String[]{"Vis adgangskode", "Kopiér adgangskode", "Åbn siden", "Rediger", "Slet"}, new Runnable[]{
                        () -> a.authThen(() -> {
                            try { Ui.dlg(c).setTitle(it.host()).setMessage(it.user + "\n\n" + a.pw.dec(it.pw)).setPositiveButton("Luk", null).show(); }
                            catch (Exception e) { Toast.makeText(c, "Kunne ikke dekryptere", Toast.LENGTH_SHORT).show(); }
                        }),
                        () -> a.authThen(() -> {
                            try {
                                android.content.ClipboardManager cm = (android.content.ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
                                final String pass = a.pw.dec(it.pw);
                                android.content.ClipData cd = android.content.ClipData.newPlainText("Adgangskode", pass);
                                if (android.os.Build.VERSION.SDK_INT >= 33) { android.os.PersistableBundle pb = new android.os.PersistableBundle(); pb.putBoolean("android.content.extra.IS_SENSITIVE", true); cd.getDescription().setExtras(pb); }
                                cm.setPrimaryClip(cd);
                                Toast.makeText(c, "Kopieret. Ryddes om 30 sekunder.", Toast.LENGTH_SHORT).show();
                                Ui.later(() -> { try { android.content.ClipData cur = cm.getPrimaryClip(); if (cur != null && cur.getItemCount() > 0 && pass.contentEquals(cur.getItemAt(0).getText())) { if (android.os.Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip(); else cm.setPrimaryClip(android.content.ClipData.newPlainText("", "")); } } catch (Exception ignored) { } }, 30000);
                            } catch (Exception e) { Toast.makeText(c, "Kunne ikke kopiere", Toast.LENGTH_SHORT).show(); }
                        }),
                        () -> { d.dismiss(); a.openUrl(it.origin, true, false); },
                        () -> a.authThen(() -> editPw(a, it, fill[0])),
                        () -> Ui.dlg(c).setTitle("Slet?").setMessage(it.host()).setPositiveButton("Slet", (dd, w) -> { a.pw.remove(it.id); fill[0].run(); }).setNegativeButton("Annullér", null).show()
                }));
                body.addView(row);
            }
        };
        fill[0].run();
        d.show();
    }

    private static void editPw(final MainActivity a, final Pw.Item it, final Runnable done) {
        final Context c = a;
        LinearLayout box = Ui.vbox(c);
        Ui.pad(box, c, 20, 8, 20, 0);
        final EditText site = new EditText(c);
        site.setHint("eksempel.dk");
        site.setSingleLine(true);
        site.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        final EditText user = new EditText(c);
        user.setHint("Brugernavn eller e-mail");
        user.setSingleLine(true);
        user.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        final EditText pass = new EditText(c);
        pass.setHint(it != null ? "Ny adgangskode (tom = uændret)" : "Adgangskode");
        pass.setSingleLine(true);
        pass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        if (it != null) { site.setText(it.origin); site.setEnabled(false); user.setText(it.user); }
        box.addView(site);
        box.addView(user);
        box.addView(pass);
        box.addView(Ui.btn(c, "Lav stærk kode", v -> { pass.setText(Pw.generate(20)); pass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD); }));
        Ui.dlg(c).setTitle(it != null ? "Rediger " + it.host() : "Tilføj adgangskode").setView(box)
                .setPositiveButton("Gem", (dd, w) -> {
                    try {
                        if (it != null) a.pw.update(it.id, user.getText().toString().trim(), pass.getText().toString());
                        else {
                            String o = site.getText().toString().trim();
                            if (!o.startsWith("http")) o = "https://" + o;
                            a.pw.save(o, user.getText().toString().trim(), pass.getText().toString());
                        }
                        done.run();
                    } catch (Exception e) { Toast.makeText(c, "Kunne ikke gemme: " + e.getMessage(), Toast.LENGTH_LONG).show(); }
                }).setNegativeButton("Annullér", null).show();
    }

    // ------------------------------------------------------------------ AI-sidelæser
    static void reader(final MainActivity a) {
        final Context c = a;
        final LinearLayout body = Ui.vbox(c);
        Ui.pad(body, c, 14, 4, 14, 20);
        final Dialog d = Ui.full(c, "AI-sidelæser", body, true);
        final Runnable[] paint = new Runnable[1];
        paint[0] = () -> {
            body.removeAllViews();
            body.addView(Ui.text(c, "Mens du scroller, læser Quantum de afsnit, du kommer forbi, og laver løbende en kort opsummering. Inkognitofaner springes over.", 13, Ui.DIM));
            Switch sw = new Switch(c);
            sw.setText("Sidelæser til");
            sw.setTextColor(Ui.TEXT);
            sw.setChecked(a.reader.isOn());
            sw.setOnCheckedChangeListener((b, on) -> a.reader.setOn(on));
            Ui.pad(sw, c, 0, 12, 0, 12);
            body.addView(sw);
            Tab t = a.activeTab();
            Reader.Page p = t == null ? null : a.reader.pageFor(t.url);
            if (p == null || (p.sections.isEmpty() && p.pending.isEmpty())) {
                body.addView(Ui.text(c, a.reader.isOn() ? "Scroll ned på en side, så dukker opsummeringerne op her." : "Slå sidelæseren til for at komme i gang.", 14, Ui.TEXT));
                return;
            }
            if (!p.overall.isEmpty()) {
                body.addView(Ui.bold(c, "Overblik indtil nu" + ("ai".equals(p.overallVia) ? " (AI)" : ""), 14, Ui.ACC));
                LinearLayout card = Ui.card(c);
                card.addView(Ui.text(c, p.overall, 14, Ui.TEXT));
                body.addView(card);
            }
            body.addView(Ui.bold(c, "Afsnit du har læst (" + p.sections.size() + ")", 14, Ui.ACC));
            for (int i = p.sections.size() - 1; i >= 0; i--) {
                Reader.Sec s = p.sections.get(i);
                LinearLayout card = Ui.card(c);
                if (!s.h.isEmpty()) card.addView(Ui.bold(c, s.h, 12, Ui.DIM));
                card.addView(Ui.text(c, s.summary.isEmpty() ? "Læser …" : s.summary, 14, Ui.TEXT));
                if (!s.via.isEmpty()) card.addView(Ui.text(c, "ai".equals(s.via) ? "AI" : "Udtræk fra siden", 11, Ui.DIM));
                body.addView(card);
            }
            final Reader.Page pp = p;
            body.addView(Ui.btn(c, "Kopiér opsummeringen", v -> {
                StringBuilder sb = new StringBuilder(pp.title).append("\n\n");
                if (!pp.overall.isEmpty()) sb.append(pp.overall).append("\n\n");
                for (Reader.Sec s : pp.sections) sb.append("- ").append(s.h.isEmpty() ? "" : s.h + ": ").append(s.summary).append('\n');
                android.content.ClipboardManager cm = (android.content.ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(android.content.ClipData.newPlainText("Opsummering", sb.toString()));
                Toast.makeText(c, "Opsummeringen er kopieret", Toast.LENGTH_SHORT).show();
            }));
        };
        a.reader.setListener(() -> { if (d.isShowing()) paint[0].run(); });
        d.setOnDismissListener(x -> a.reader.setListener(null));
        paint[0].run();
        d.show();
    }

    // ------------------------------------------------------------------ Dream Mode
    private static final Set<String> GENERIC = new HashSet<>(java.util.Arrays.asList(
            ("google youtube facebook wikipedia encyklopædi login søg search github gmail reddit netflix twitter instagram amazon linkedin " +
                    "forside home undefined quantum browser indstillinger historik downloads bogmærker mail inbox side samt eller efter hvordan " +
                    "hvad hvem artikel video https http www com ny fane den frie").split(" ")));

    static List<String> interests(MainActivity a) {
        Map<String, Double> freq = new HashMap<>();
        JSONArray h = a.store.arr("history");
        for (int i = 0; i < h.length() && i < 300; i++) {
            JSONObject o = h.optJSONObject(i);
            if (o == null) continue;
            String url = o.optString("u");
            double w = i < 40 ? 1.5 : 1.0;
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("^https?://[a-z]{2,3}\\.wikipedia\\.org/wiki/([^?#]+)").matcher(url);
            if (m.find()) {
                try {
                    String t = java.net.URLDecoder.decode(m.group(1).replace("+", "%2B"), "UTF-8").replace('_', ' ');
                    if (t.length() > 2 && !t.startsWith("Speciel") && !t.startsWith("Special") && !t.startsWith("Forside"))
                        freq.merge(t, 3 * w, Double::sum);
                } catch (Exception ignored) { }
                continue;
            }
            String title = o.optString("t").replaceAll("\\s[–—|-]\\s.*$", "");
            for (String wd : title.toLowerCase(Locale.ROOT).split("[^\\p{L}]+")) {
                if (wd.length() >= 4 && !GENERIC.contains(wd)) freq.merge(wd, w, Double::sum);
            }
        }
        List<Map.Entry<String, Double>> es = new ArrayList<>(freq.entrySet());
        Collections.sort(es, (x, y) -> Double.compare(y.getValue(), x.getValue()));
        List<String> out = new ArrayList<>();
        for (int i = 0; i < es.size() && i < 12; i++) out.add(es.get(i).getKey());
        return out;
    }

    private static final class Card { String title, text, why, url; }

    static void dream(final MainActivity a) {
        final Context c = a;
        final List<String> auto = interests(a);
        final Set<String> off = new HashSet<>();
        final String[] lang = {a.store.str("dreamLang", "da")};
        final LinearLayout body = Ui.vbox(c);
        Ui.pad(body, c, 14, 4, 14, 20);
        final Dialog d = Ui.full(c, "Dream Mode", body, true);

        body.addView(Ui.text(c, "Dream Mode foreslår tilfældige, fascinerende Wikipedia-sider ud fra det, du selv læser. Interesserne bliver på telefonen, og kun et enkelt søgeord sendes til Wikipedia.", 13, Ui.DIM));
        body.addView(Ui.bold(c, "Dine interesser (tryk for at slå til/fra)", 14, Ui.ACC));
        final LinearLayout chips = Ui.vbox(c);
        body.addView(chips);
        final EditText add = new EditText(c);
        add.setHint("Tilføj en interesse, f.eks. rumfart");
        add.setHintTextColor(Ui.DIM);
        add.setTextColor(Ui.TEXT);
        add.setSingleLine(true);
        add.setInputType(InputType.TYPE_CLASS_TEXT);
        body.addView(add);
        final TextView status = Ui.text(c, "", 14, Ui.TEXT);
        final LinearLayout out = Ui.vbox(c);

        final Runnable[] paintChips = new Runnable[1];
        paintChips[0] = () -> {
            chips.removeAllViews();
            List<String> all = new ArrayList<>();
            JSONArray cu = a.store.arr("dreamInterests");
            for (int i = 0; i < cu.length(); i++) all.add(cu.optString(i));
            for (String s : auto) if (!all.contains(s)) all.add(s);
            if (all.isEmpty()) chips.addView(Ui.text(c, "Jeg har ikke set nok af din historik endnu. Tilføj nogle interesser, eller tryk Drøm for tilfældige sider.", 13, Ui.DIM));
            LinearLayout row = null;
            int width = 0;
            for (final String s : all) {
                if (row == null || width > 3) { row = Ui.hbox(c); chips.addView(row); width = 0; }
                final boolean on = !off.contains(s);
                TextView t = Ui.text(c, s, 13, on ? 0xFF1A1200 : Ui.TEXT);
                t.setBackground(Ui.round(c, on ? Ui.ACC : Ui.SURF2, 16));
                Ui.pad(t, c, 12, 6, 12, 6);
                LinearLayout.LayoutParams p = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                p.setMargins(0, Ui.dp(c, 4), Ui.dp(c, 6), 0);
                t.setLayoutParams(p);
                t.setOnClickListener(v -> { if (!off.remove(s)) off.add(s); paintChips[0].run(); });
                t.setOnLongClickListener(v -> {
                    JSONArray cur = a.store.arr("dreamInterests");
                    JSONArray nw = new JSONArray();
                    boolean removed = false;
                    for (int i = 0; i < cur.length(); i++) { if (s.equals(cur.optString(i))) removed = true; else nw.put(cur.optString(i)); }
                    if (removed) { a.store.setArr("dreamInterests", nw); paintChips[0].run(); }
                    return true;
                });
                row.addView(t);
                width++;
            }
        };
        paintChips[0].run();

        body.addView(Ui.btn(c, "Tilføj interesse", v -> {
            String s = add.getText().toString().trim();
            if (s.isEmpty()) return;
            JSONArray cur = a.store.arr("dreamInterests");
            JSONArray nw = new JSONArray().put(s);
            for (int i = 0; i < cur.length() && nw.length() < 20; i++) if (!s.equals(cur.optString(i))) nw.put(cur.optString(i));
            a.store.setArr("dreamInterests", nw);
            add.setText("");
            paintChips[0].run();
        }));

        final LinearLayout langRow = Ui.hbox(c);
        final TextView da = Ui.btn(c, "Dansk", null);
        final TextView en = Ui.btn(c, "Engelsk", null);
        final Runnable paintLang = () -> {
            da.setBackground(Ui.round(c, "da".equals(lang[0]) ? Ui.ACC : Ui.SURF2, 10));
            da.setTextColor("da".equals(lang[0]) ? 0xFF1A1200 : Ui.TEXT);
            en.setBackground(Ui.round(c, "en".equals(lang[0]) ? Ui.ACC : Ui.SURF2, 10));
            en.setTextColor("en".equals(lang[0]) ? 0xFF1A1200 : Ui.TEXT);
        };
        da.setOnClickListener(v -> { lang[0] = "da"; a.store.setStr("dreamLang", "da"); paintLang.run(); });
        en.setOnClickListener(v -> { lang[0] = "en"; a.store.setStr("dreamLang", "en"); paintLang.run(); });
        paintLang.run();
        Ui.pad(langRow, c, 0, 10, 0, 0);
        langRow.addView(da);
        langRow.addView(en);
        body.addView(langRow);

        final boolean[] running = {false};
        final LinearLayout btns = Ui.hbox(c);
        Ui.pad(btns, c, 0, 10, 0, 10);
        final Runnable[] go = new Runnable[1];
        final boolean[] openFirst = {false};
        go[0] = () -> {
            if (running[0]) return;
            running[0] = true;
            status.setText("Drømmer …");
            final List<String> terms = new ArrayList<>();
            for (String s : allInterests(a, auto)) if (!off.contains(s)) terms.add(s);
            final String lg = lang[0];
            Ui.bg(() -> {
                List<Card> res = null;
                String err = null;
                try { res = dreamFetch(a, terms, lg, 5); } catch (Exception e) { err = e.getMessage(); }
                final List<Card> fr = res;
                final String fe = err;
                Ui.main(() -> {
                    running[0] = false;
                    out.removeAllViews();
                    if (fe != null) { status.setText("Kunne ikke hente sider (" + fe + ")."); return; }
                    if (fr == null || fr.isEmpty()) { status.setText("Jeg fandt ikke noget nyt lige nu. Prøv igen, eller skift sprog."); return; }
                    status.setText("Her er nogle sider, du måske vil lide:");
                    List<Card> show = new ArrayList<>(fr);
                    if (openFirst[0]) {
                        Card f = show.remove(0);
                        markSeen(a, lg, f.title);
                        d.dismiss();
                        a.openUrl(f.url, true, false);
                        return;
                    }
                    for (final Card cd : show) out.addView(cardView(a, d, cd, lg, out));
                });
            });
        };
        btns.addView(Ui.primary(c, "Drøm", v -> { openFirst[0] = false; go[0].run(); }));
        btns.addView(Ui.btn(c, "Overrask mig", v -> { openFirst[0] = true; go[0].run(); }));
        body.addView(btns);
        body.addView(status);
        body.addView(out);
        d.show();
    }

    private static List<String> allInterests(MainActivity a, List<String> auto) {
        List<String> all = new ArrayList<>();
        JSONArray cu = a.store.arr("dreamInterests");
        for (int i = 0; i < cu.length(); i++) all.add(cu.optString(i));
        for (String s : auto) if (!all.contains(s)) all.add(s);
        return all;
    }

    private static void markSeen(MainActivity a, String lang, String title) {
        JSONArray cur = a.store.arr("dreamSeen");
        JSONArray nw = new JSONArray();
        for (int i = Math.max(0, cur.length() - 299); i < cur.length(); i++) nw.put(cur.optString(i));
        nw.put(lang + ":" + title);
        a.store.setArr("dreamSeen", nw);
    }

    private static android.view.View cardView(final MainActivity a, final Dialog d, final Card cd, final String lang, final LinearLayout parent) {
        final Context c = a;
        final LinearLayout card = Ui.card(c);
        card.addView(Ui.bold(c, cd.title, 16, Ui.TEXT));
        card.addView(Ui.text(c, brief(cd.text), 14, Ui.TEXT));
        TextView why = Ui.text(c, cd.why, 12, Ui.DIM);
        why.setTypeface(null, android.graphics.Typeface.ITALIC);
        card.addView(why);
        LinearLayout row = Ui.hbox(c);
        Ui.pad(row, c, 0, 8, 0, 0);
        row.addView(Ui.primary(c, "Åbn siden", v -> { markSeen(a, lang, cd.title); d.dismiss(); a.openUrl(cd.url, true, false); }));
        row.addView(Ui.btn(c, "Ikke nu", v -> { markSeen(a, lang, cd.title); parent.removeView(card); }));
        card.addView(row);
        return card;
    }

    private static String brief(String t) {
        String[] s = t.replace('\n', ' ').split("(?<=[.!?])\\s+");
        String out = s.length >= 2 ? s[0] + " " + s[1] : t;
        return out.length() > 330 ? out.substring(0, 327) + "…" : out;
    }

    private static String enc(String s) throws Exception { return URLEncoder.encode(s, "UTF-8"); }

    private static List<Card> dreamFetch(MainActivity a, List<String> terms, String lang, int want) throws Exception {
        Random rnd = new Random();
        List<String> shuffled = new ArrayList<>(terms);
        Collections.shuffle(shuffled, rnd);
        String base = "https://" + lang + ".wikipedia.org/w/api.php?action=query&format=json&formatversion=2&";
        Map<String, String> cands = new java.util.LinkedHashMap<>(); // titel -> hvorfor
        Set<String> seen = new HashSet<>();
        JSONArray sa = a.store.arr("dreamSeen");
        for (int i = 0; i < sa.length(); i++) seen.add(sa.optString(i));
        for (int k = 0; k < shuffled.size() && k < 3; k++) {
            String term = shuffled.get(k);
            String url = base + "list=search&srsearch=" + enc(term) + "&srlimit=8&srnamespace=0&sroffset=" + rnd.nextInt(20);
            JSONObject sq = new JSONObject(Ai.get(url)).optJSONObject("query");
            JSONArray hits = sq == null ? null : sq.optJSONArray("search");
            if (hits == null) continue;
            for (int i = 0; i < hits.length(); i++) {
                String t = hits.getJSONObject(i).optString("title");
                if (!cands.containsKey(t)) cands.put(t, "Fordi du interesserer dig for " + term);
            }
        }
        JSONObject rq = new JSONObject(Ai.get(base + "list=random&rnnamespace=0&rnlimit=8")).optJSONObject("query");
        if (rq != null && rq.optJSONArray("random") != null) {
            JSONArray r = rq.getJSONArray("random");
            for (int i = 0; i < r.length(); i++) {
                String t = r.getJSONObject(i).optString("title");
                if (!cands.containsKey(t)) cands.put(t, "Helt tilfældigt");
            }
        }
        List<String> titles = new ArrayList<>();
        for (String t : cands.keySet()) {
            if (seen.contains(lang + ":" + t) || t.matches("^(Liste over|List of|Kategori|Wikipedia).*")) continue;
            titles.add(t);
        }
        Collections.shuffle(titles, rnd);
        if (titles.size() > 18) titles = new ArrayList<>(titles.subList(0, 18));
        if (titles.isEmpty()) return new ArrayList<>();
        StringBuilder tj = new StringBuilder();
        for (String t : titles) { if (tj.length() > 0) tj.append('|'); tj.append(t); }
        String ex = base + "prop=extracts%7Cinfo&exintro=1&explaintext=1&exchars=520&exlimit=18&inprop=url&redirects=1&titles=" + enc(tj.toString());
        JSONObject q = new JSONObject(Ai.get(ex)).optJSONObject("query");
        JSONArray pages = q == null ? null : q.optJSONArray("pages");
        List<Card> mine = new ArrayList<>();
        List<Card> random = new ArrayList<>();
        if (pages != null) {
            for (int i = 0; i < pages.length(); i++) {
                JSONObject p = pages.getJSONObject(i);
                String text = p.optString("extract");
                String title = p.optString("title");
                if (text.length() < 150 || text.matches("(?is).*(kan henvise til|may refer to|flertydig).*")) continue;
                Card cd = new Card();
                cd.title = title;
                cd.text = text;
                String why = cands.get(title);
                cd.why = why == null ? "Helt tilfældigt" : why;
                cd.url = p.optString("fullurl", "https://" + lang + ".wikipedia.org/wiki/" + enc(title.replace(' ', '_')));
                if ("Helt tilfældigt".equals(cd.why)) random.add(cd); else mine.add(cd);
            }
        }
        List<Card> res = new ArrayList<>();
        int rn = Math.min(2, random.size());
        for (int i = 0; i < mine.size() && res.size() < want - rn; i++) res.add(mine.get(i));
        for (int i = 0; i < rn; i++) res.add(random.get(i));
        Collections.shuffle(res, rnd);
        return res.size() > want ? new ArrayList<>(res.subList(0, want)) : res;
    }

    // ------------------------------------------------------------------ tidszoner
    private static final String[][] CITIES = {
            {"Europe/Copenhagen", "København"}, {"Europe/London", "London"}, {"America/New_York", "New York"},
            {"America/Los_Angeles", "Los Angeles"}, {"Asia/Dubai", "Dubai"}, {"Asia/Bangkok", "Bangkok"},
            {"Asia/Tokyo", "Tokyo"}, {"Australia/Sydney", "Sydney"}};

    static String hm(String tzId, long now) {
        SimpleDateFormat f = new SimpleDateFormat("HH:mm", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone(tzId));
        return f.format(new Date(now));
    }

    static String diffText(String homeId, String hereId, long now) {
        int off = (TimeZone.getTimeZone(hereId).getOffset(now) - TimeZone.getTimeZone(homeId).getOffset(now)) / 60000;
        if (off == 0) return "Samme tid som hjemme";
        int ab = Math.abs(off);
        String h = ab / 60 + (ab % 60 == 0 ? "" : ":" + String.format(Locale.ROOT, "%02d", ab % 60)) + " t";
        return off > 0 ? "Her er " + h + " foran hjemme" : "Her er " + h + " bagud for hjemme";
    }

    static void timezones(final MainActivity a) {
        final Context c = a;
        final LinearLayout body = Ui.vbox(c);
        Ui.pad(body, c, 14, 4, 14, 20);
        final Dialog d = Ui.full(c, "Tidszoner", body, true);
        final Runnable[] paint = new Runnable[1];
        paint[0] = () -> {
            body.removeAllViews();
            long now = System.currentTimeMillis();
            String here = TimeZone.getDefault().getID();
            String home = a.store.str("homeTz", here);
            LinearLayout card = Ui.card(c);
            card.addView(Ui.text(c, "Her (" + here + ")", 12, Ui.DIM));
            card.addView(Ui.bold(c, hm(here, now), 30, Ui.TEXT));
            card.addView(Ui.text(c, "Hjemme (" + home + "): " + hm(home, now), 14, Ui.TEXT));
            card.addView(Ui.text(c, diffText(home, here, now), 13, Ui.ACC));
            body.addView(card);
            if (!home.equals(here)) {
                body.addView(Ui.btn(c, "Gør nuværende sted til hjem", v -> { a.store.setStr("homeTz", TimeZone.getDefault().getID()); paint[0].run(); }));
            }
            body.addView(Ui.text(c, "Telefonen skifter selv tidszone, når du rejser, og Quantum fortæller dig, når den ændrer sig.", 12, Ui.DIM));
            body.addView(Ui.bold(c, "Verdensure", 14, Ui.ACC));
            for (String[] ct : CITIES) {
                LinearLayout row = Ui.hbox(c);
                Ui.pad(row, c, 0, 8, 0, 8);
                row.addView(Ui.text(c, ct[1], 15, Ui.TEXT), Ui.weight(1));
                row.addView(Ui.bold(c, hm(ct[0], now), 15, Ui.TEXT));
                body.addView(row);
            }
        };
        paint[0].run();
        d.show();
    }

    // ------------------------------------------------------------------ privatliv
    static void privacy(final MainActivity a) {
        final Context c = a;
        final LinearLayout body = Ui.vbox(c);
        Ui.pad(body, c, 14, 4, 14, 20);
        final Dialog d = Ui.full(c, "Privacy Dashboard", body, true);
        final Runnable[] paint = new Runnable[1];
        paint[0] = () -> {
            body.removeAllViews();
            LinearLayout card = Ui.card(c);
            card.addView(Ui.text(c, "Blokeret i alt", 12, Ui.DIM));
            card.addView(Ui.bold(c, String.valueOf(a.blocker.total()), 32, Ui.ACC));
            Tab t = a.activeTab();
            card.addView(Ui.text(c, "På den her fane: " + (t == null ? 0 : t.blocked) + "   •   Liste: " + a.blocker.size() + " domæner", 13, Ui.TEXT));
            body.addView(card);

            Switch s1 = new Switch(c);
            s1.setText("Bloker reklamer og trackere");
            s1.setTextColor(Ui.TEXT);
            s1.setChecked(a.store.bool("adblock", true));
            s1.setOnCheckedChangeListener((b, on) -> a.store.setBool("adblock", on));
            Ui.pad(s1, c, 0, 8, 0, 8);
            body.addView(s1);
            Switch s2 = new Switch(c);
            s2.setText("Fjern sporings-parametre fra links");
            s2.setTextColor(Ui.TEXT);
            s2.setChecked(a.store.bool("stripParams", true));
            s2.setOnCheckedChangeListener((b, on) -> a.store.setBool("stripParams", on));
            Ui.pad(s2, c, 0, 8, 0, 8);
            body.addView(s2);
            if (t != null && t.url != null && t.url.startsWith("http")) {
                final String host = android.net.Uri.parse(t.url).getHost();
                if (host != null) {
                    Switch s3 = new Switch(c);
                    s3.setText("Tillad reklamer på " + Blocker.reg(host));
                    s3.setTextColor(Ui.TEXT);
                    s3.setChecked(a.blocker.allow.contains(Blocker.reg(host)));
                    s3.setOnCheckedChangeListener((b, on) -> { if (on != a.blocker.allow.contains(Blocker.reg(host))) a.blocker.toggleAllow(host); });
                    Ui.pad(s3, c, 0, 8, 0, 8);
                    body.addView(s3);
                }
            }
            body.addView(Ui.bold(c, "Mest blokerede", 14, Ui.ACC));
            List<Map.Entry<String, Integer>> es = new ArrayList<>(a.blocker.byDomain.entrySet());
            Collections.sort(es, (x, y) -> y.getValue() - x.getValue());
            if (es.isEmpty()) body.addView(Ui.text(c, "Intet blokeret endnu. Gå på nettet, så fylder det op.", 13, Ui.DIM));
            for (int i = 0; i < es.size() && i < 10; i++) {
                LinearLayout row = Ui.hbox(c);
                Ui.pad(row, c, 0, 5, 0, 5);
                row.addView(Ui.text(c, es.get(i).getKey(), 14, Ui.TEXT), Ui.weight(1));
                row.addView(Ui.text(c, String.valueOf(es.get(i).getValue()), 14, Ui.DIM));
                body.addView(row);
            }
            body.addView(Ui.btn(c, "Nulstil tælleren", v -> {
                a.blocker.byDomain.clear();
                a.blocker.sessionCount = 0;
                a.store.setLng("blockedTotalBase", 0);
                a.store.setObj("blockedDomains", new JSONObject());
                paint[0].run();
            }));
        };
        paint[0].run();
        d.show();
    }

    // ------------------------------------------------------------------ indstillinger
    static void settings(final MainActivity a) {
        final Context c = a;
        final LinearLayout body = Ui.vbox(c);
        Ui.pad(body, c, 14, 4, 14, 20);
        final Dialog d = Ui.full(c, "Indstillinger", body, true);

        body.addView(Ui.bold(c, "Søgemaskine", 14, Ui.ACC));
        final String[] names = {"Google", "DuckDuckGo", "Bing", "Ecosia"};
        final String[] urls = {"https://www.google.com/search?q=", "https://duckduckgo.com/?q=", "https://www.bing.com/search?q=", "https://www.ecosia.org/search?q="};
        final TextView cur = Ui.text(c, "", 14, Ui.TEXT);
        final Runnable showCur = () -> {
            String u = a.store.str("search", urls[0]);
            for (int i = 0; i < urls.length; i++) if (urls[i].equals(u)) cur.setText("Nu: " + names[i]);
        };
        showCur.run();
        body.addView(cur);
        body.addView(Ui.btn(c, "Skift søgemaskine", v -> {
            Runnable[] acts = new Runnable[names.length];
            for (int i = 0; i < names.length; i++) {
                final int k = i;
                acts[i] = () -> { a.store.setStr("search", urls[k]); showCur.run(); };
            }
            Ui.choose(c, "Søgemaskine", names, acts);
        }));

        Switch dark = new Switch(c);
        dark.setText("Gør lyse sider mørke (hvis telefonen kan)");
        dark.setTextColor(Ui.TEXT);
        dark.setChecked(a.store.bool("forceDark", false));
        dark.setOnCheckedChangeListener((b, on) -> { a.store.setBool("forceDark", on); a.applyDark(); });
        Ui.pad(dark, c, 0, 14, 0, 8);
        body.addView(dark);

        Switch desk = new Switch(c);
        desk.setText("Startside = ny fane-siden");
        desk.setTextColor(Ui.TEXT);
        desk.setChecked(a.store.bool("newtabHome", true));
        desk.setOnCheckedChangeListener((b, on) -> a.store.setBool("newtabHome", on));
        Ui.pad(desk, c, 0, 8, 0, 8);
        body.addView(desk);

        body.addView(Ui.bold(c, "Data", 14, Ui.ACC));
        body.addView(Ui.btn(c, "Importér bogmærker og historik", v -> importer(a)));
        body.addView(Ui.btn(c, "Adgangskoder", v -> passwords(a)));
        body.addView(Ui.btn(c, Account.loggedIn(a.store) ? "Konto: " + a.store.str("accountEmail", "") : "Log ind (Google/Microsoft)", v -> account(a)));
        body.addView(Ui.btn(c, "Ryd historik, cache og cookies", v ->
                Ui.dlg(c).setTitle("Ryd browserdata?").setMessage("Det logger dig ud af sider, du er logget ind på. Bogmærker beholdes.")
                        .setPositiveButton("Ryd", (dd, w) -> a.clearData())
                        .setNegativeButton("Annullér", null).show()));

        body.addView(Ui.bold(c, "Om", 14, Ui.ACC));
        body.addView(Ui.text(c, "Quantum Browser til Android, version 1.0.\nAI kører på din egen Cloudflare-server. Din kontokode: "
                + a.store.str("key", "") + "\nDen samme kode kan bruges på andre enheder.", 13, Ui.DIM));
        d.show();
    }
}
