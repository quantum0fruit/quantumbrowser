package com.quantum.browser;

import android.content.Context;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Blokerer reklamer og trackere fra en indbygget liste (kun tredjepart, så siderne selv virker). */
final class Blocker {
    private final Set<String> hosts = new HashSet<>(100000);
    private volatile boolean ready;
    final Map<String, Integer> byDomain = new ConcurrentHashMap<>();
    volatile long sessionCount;
    private final Store store;
    final Set<String> allow = new HashSet<>();

    Blocker(Store store) {
        this.store = store;
        JSONObject o = store.obj("blockedDomains");
        Iterator<String> it = o.keys();
        while (it.hasNext()) {
            String k = it.next();
            byDomain.put(k, o.optInt(k));
        }
        org.json.JSONArray al = store.arr("allowSites");
        for (int i = 0; i < al.length(); i++) allow.add(al.optString(i));
    }

    void load(final Context c) {
        Ui.bg(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getAssets().open("blocklist.txt")))) {
                String l;
                Set<String> tmp = new HashSet<>(100000);
                while ((l = r.readLine()) != null) {
                    l = l.trim();
                    if (!l.isEmpty() && l.charAt(0) != '#') tmp.add(l);
                }
                synchronized (hosts) { hosts.addAll(tmp); }
                ready = true;
            } catch (Exception ignored) { }
        });
    }

    int size() { synchronized (hosts) { return hosts.size(); } }

    boolean enabled() { return store.bool("adblock", true); }

    static String reg(String host) {
        String[] p = host.split("\\.");
        int n = p.length;
        if (n <= 2) return host;
        if (p[n - 1].length() == 2 && p[n - 2].length() <= 3) return p[n - 3] + "." + p[n - 2] + "." + p[n - 1];
        return p[n - 2] + "." + p[n - 1];
    }

    private boolean listed(String host) {
        synchronized (hosts) {
            String h = host;
            while (true) {
                if (hosts.contains(h)) return true;
                int i = h.indexOf('.');
                if (i < 0) return false;
                String rest = h.substring(i + 1);
                if (rest.indexOf('.') < 0) return false;
                h = rest;
            }
        }
    }

    /** Skal den her forespørgsel blokeres? requestHost = hvor den går hen, pageHost = siden du er på. */
    boolean shouldBlock(String requestHost, String pageHost) {
        if (!ready || requestHost == null || requestHost.isEmpty() || !enabled()) return false;
        if (pageHost != null && !pageHost.isEmpty()) {
            if (allow.contains(reg(pageHost))) return false;
            if (reg(requestHost).equals(reg(pageHost))) return false; // første part
        }
        return listed(requestHost);
    }

    void count(String requestHost) {
        sessionCount++;
        String k = reg(requestHost);
        Integer old = byDomain.get(k);
        byDomain.put(k, old == null ? 1 : old + 1);
    }

    void flush() {
        try {
            JSONObject o = new JSONObject();
            // gem kun de 150 mest blokerede
            java.util.List<Map.Entry<String, Integer>> list = new java.util.ArrayList<>(byDomain.entrySet());
            java.util.Collections.sort(list, (a, b) -> b.getValue() - a.getValue());
            for (int i = 0; i < list.size() && i < 150; i++) o.put(list.get(i).getKey(), list.get(i).getValue());
            store.setObj("blockedDomains", o);
            store.setLng("blockedTotal", store.lng("blockedTotalBase", 0) + sessionCount);
        } catch (Exception ignored) { }
    }

    long total() { return store.lng("blockedTotalBase", 0) + sessionCount; }

    void commitTotal() {
        store.setLng("blockedTotalBase", total());
        sessionCount = 0;
    }

    void toggleAllow(String host) {
        String k = reg(host);
        if (!allow.remove(k)) allow.add(k);
        org.json.JSONArray a = new org.json.JSONArray();
        for (String s : allow) a.put(s);
        store.setArr("allowSites", a);
    }

    static final String[] STRIP = {"utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content", "utm_id",
            "fbclid", "gclid", "dclid", "msclkid", "mc_eid", "igshid", "yclid", "_hsenc", "_hsmi", "mkt_tok", "ref_src"};

    /** Fjerner sporings-parametre (utm_*, fbclid …). Returnerer null, hvis intet skulle fjernes. */
    static String strip(String url) {
        try {
            android.net.Uri u = android.net.Uri.parse(url);
            if (u.getQuery() == null || u.isOpaque()) return null;
            boolean changed = false;
            android.net.Uri.Builder b = u.buildUpon().clearQuery();
            for (String name : u.getQueryParameterNames()) {
                boolean drop = false;
                for (String s : STRIP) if (s.equals(name)) { drop = true; break; }
                if (drop) { changed = true; continue; }
                for (String v : u.getQueryParameters(name)) b.appendQueryParameter(name, v);
            }
            return changed ? b.build().toString() : null;
        } catch (Exception e) {
            return null;
        }
    }
}
