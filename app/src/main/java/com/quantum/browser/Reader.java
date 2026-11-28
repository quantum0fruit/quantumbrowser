package com.quantum.browser;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** AI-sidelæser: følger med, mens du scroller, og laver løbende opsummeringer af afsnittene du kommer forbi. */
final class Reader {
    interface Host { Tab active(); }

    static final class Item { int i; String t; String h; }
    static final class Sec { String h = ""; String text = ""; String summary = ""; String via = ""; }
    static final class Page {
        String url; String title = "";
        final List<Sec> sections = new ArrayList<>();
        final List<Item> pending = new ArrayList<>();
        int maxI = -1; boolean read;
        String overall = ""; String overallVia = ""; int overallN;
    }

    private static final String SIG_JS = "Math.round(scrollY)+':'+document.body.scrollHeight+':'+document.readyState";
    private static final String READ_JS = """
        (function(){
          var r=document.querySelector('article, main, [role=main]')||document.body;
          var els=[].slice.call(r.querySelectorAll('h1,h2,h3,p,li')).filter(function(e){return !e.closest('nav,header,footer,aside,form,[role=navigation]');});
          var vh=innerHeight, heading='', items=[];
          els.forEach(function(e,i){
            var t=(e.innerText||'').trim();
            if(/^H/.test(e.tagName)){heading=t.slice(0,120);return;}
            if(t.length<40)return;
            var b=e.getBoundingClientRect();
            items.push({i:i,t:t.slice(0,1200),h:heading,seen:b.top<vh*0.85});
          });
          return JSON.stringify({title:document.title,items:items.slice(0,600)});
        })()
        """;

    private final Store store;
    private final Ai ai;
    private final Host host;
    private final Map<String, Page> pages = new LinkedHashMap<>();
    private final ExecutorService queue = Executors.newSingleThreadExecutor();
    private boolean on;
    private boolean busy;
    private String lastSig = "";
    private Runnable listener;

    Reader(Store store, Ai ai, Host host) {
        this.store = store;
        this.ai = ai;
        this.host = host;
        this.on = store.bool("aiReader", false);
        if (on) schedule();
    }

    boolean isOn() { return on; }

    void setOn(boolean v) {
        on = v;
        store.setBool("aiReader", v);
        if (v) { lastSig = ""; schedule(); }
    }

    void setListener(Runnable r) { listener = r; }

    private void changed() {
        final Runnable l = listener;
        if (l != null) Ui.main(l);
    }

    Page pageFor(String url) { return pages.get(url); }

    void reset(String url) { pages.remove(url); changed(); }

    private void schedule() {
        Ui.later(new Runnable() {
            @Override public void run() {
                if (!on) return;
                tick();
                Ui.later(this, 2200);
            }
        }, 800);
    }

    private Page state(String url, String title) {
        Page p = pages.get(url);
        if (p == null) {
            p = new Page();
            p.url = url;
            pages.put(url, p);
            if (pages.size() > 30) {
                String first = pages.keySet().iterator().next();
                pages.remove(first);
            }
        }
        if (title != null && !title.isEmpty()) p.title = title;
        return p;
    }

    private static String unwrap(String v) {
        if (v == null || v.equals("null")) return null;
        try {
            Object o = new JSONTokener(v).nextValue();
            return o instanceof String ? (String) o : null;
        } catch (Exception e) {
            return null;
        }
    }

    private void tick() {
        if (busy) return;
        final Tab t = host.active();
        if (t == null || t.wv == null || t.incognito || t.url == null || !t.url.startsWith("http")) return;
        busy = true;
        final String url = t.url;
        t.wv.evaluateJavascript(SIG_JS, sigRaw -> {
            final String sig = url + "|" + sigRaw;
            final boolean idle = sig.equals(lastSig);
            lastSig = sig;
            final Page p = state(url, t.title);
            if (!idle || !p.read) {
                t.wv.evaluateJavascript(READ_JS, raw -> {
                    try {
                        String js = unwrap(raw);
                        if (js != null) {
                            JSONObject d = new JSONObject(js);
                            p.read = true;
                            String ttl = d.optString("title", "");
                            if (!ttl.isEmpty()) p.title = ttl;
                            JSONArray items = d.optJSONArray("items");
                            if (items != null) {
                                for (int k = 0; k < items.length(); k++) {
                                    JSONObject o = items.getJSONObject(k);
                                    int idx = o.optInt("i", -1);
                                    if (o.optBoolean("seen") && idx > p.maxI) {
                                        p.maxI = idx;
                                        Item it = new Item();
                                        it.i = idx;
                                        it.t = o.optString("t");
                                        it.h = o.optString("h");
                                        p.pending.add(it);
                                    }
                                }
                            }
                        }
                    } catch (Exception ignored) { }
                    decide(p, idle);
                    busy = false;
                });
            } else {
                decide(p, true);
                busy = false;
            }
        });
    }

    private void decide(Page p, boolean idle) {
        int n = 0;
        for (Item it : p.pending) n += it.t.length();
        if (n >= 700 || (idle && n >= 250)) flush(p);
        else if (!idle) changed();
    }

    private void flush(final Page p) {
        StringBuilder text = new StringBuilder();
        String heading = null;
        while (!p.pending.isEmpty() && text.length() < 2200) {
            Item it = p.pending.remove(0);
            if (heading == null) heading = it.h;
            text.append(it.t).append('\n');
        }
        if (text.length() == 0) return;
        final Sec s = new Sec();
        s.h = heading == null ? "" : heading;
        s.text = text.toString().trim();
        p.sections.add(s);
        changed();
        queue.execute(() -> {
            summarise(p, s);
            if (p.sections.size() == 2 || p.sections.size() - p.overallN >= 3) overall(p);
        });
    }

    private void summarise(Page p, Sec s) {
        if (!ai.temporarilyDown()) {
            try {
                JSONArray m = new JSONArray().put(new JSONObject().put("role", "user").put("content",
                        "Opsummér dette afsnit fra siden \"" + p.title + "\" i højst 2 korte sætninger på dansk. Skriv kun opsummeringen.\n\n" + s.text));
                String r = ai.ask(m, 130);
                if (!r.isEmpty()) { s.summary = r; s.via = "ai"; changed(); return; }
            } catch (Exception ignored) { }
        }
        s.summary = extractive(s.text);
        s.via = "udtræk";
        changed();
    }

    private void overall(Page p) {
        List<String> parts = new ArrayList<>();
        for (Sec s : p.sections) if (!s.summary.isEmpty()) parts.add(s.summary);
        if (parts.size() < 2) return;
        p.overallN = p.sections.size();
        if (!ai.temporarilyDown()) {
            try {
                StringBuilder sb = new StringBuilder("Her er opsummeringer af afsnit fra siden \"" + p.title
                        + "\", som jeg har læst indtil nu. Lav et samlet overblik i 2-3 sætninger på dansk.\n\n");
                for (int i = 0; i < parts.size(); i++) sb.append(i + 1).append(". ").append(parts.get(i)).append('\n');
                String q = sb.length() > 9000 ? sb.substring(0, 9000) : sb.toString();
                String r = ai.ask(new JSONArray().put(new JSONObject().put("role", "user").put("content", q)), 220);
                if (!r.isEmpty()) { p.overall = r; p.overallVia = "ai"; changed(); return; }
            } catch (Exception ignored) { }
        }
        StringBuilder o = new StringBuilder();
        for (int i = 0; i < parts.size() && i < 3; i++) {
            if (i > 0) o.append(' ');
            o.append(firstSentence(parts.get(i)));
        }
        p.overall = o.toString();
        p.overallVia = "udtræk";
        changed();
    }

    static String firstSentence(String t) {
        String[] s = t.split("(?<=[.!?])\\s+");
        return s.length > 0 ? s[0] : t;
    }

    /** Uden AI: de første fornuftige sætninger fra teksten, ordret. */
    static String extractive(String text) {
        String[] sents = text.replace('\n', ' ').split("(?<=[.!?])\\s+");
        StringBuilder out = new StringBuilder();
        for (String s : sents) {
            s = s.trim();
            if (s.length() < 50) continue;
            if (out.length() > 0) out.append(' ');
            out.append(s.length() > 220 ? s.substring(0, 217) + "…" : s);
            if (out.length() > 120) break;
        }
        if (out.length() == 0) {
            String t = text.trim();
            return t.length() > 200 ? t.substring(0, 197) + "…" : t;
        }
        return out.toString();
    }

    static String extractiveOf(String text, int sentences) {
        String[] sents = text.replace('\n', ' ').split("(?<=[.!?])\\s+");
        StringBuilder out = new StringBuilder();
        int n = 0;
        for (String s : sents) {
            s = s.trim();
            if (s.length() < 50) continue;
            if (n > 0) out.append("\n");
            out.append("• ").append(s.length() > 260 ? s.substring(0, 257) + "…" : s);
            if (++n >= sentences) break;
        }
        return out.length() == 0 ? text.substring(0, Math.min(300, text.length())) : out.toString();
    }
}
