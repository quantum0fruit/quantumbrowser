package com.quantum.browser;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** Konto: login med Google/Microsoft via serveren, og synkronisering af bogmærker med computeren. */
final class Account {
    static JSONObject req(String method, String path, String key, JSONObject body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(Ai.SERVER + path).openConnection();
        try {
            c.setRequestMethod(method);
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            if (key != null) c.setRequestProperty("x-key", key);
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("content-type", "application/json");
                try (OutputStream os = c.getOutputStream()) { os.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
            }
            int st = c.getResponseCode();
            InputStream is = st >= 400 ? c.getErrorStream() : c.getInputStream();
            String txt = is == null ? "" : Importer.readAll(is, 4 * 1024 * 1024);
            try { return new JSONObject(txt); } catch (Exception e) { throw new Exception("Serveren svarede uventet (" + st + ")"); }
        } catch (java.io.IOException e) {
            throw new Exception("Kunne ikke nå serveren. Tjek din forbindelse.");
        } finally {
            c.disconnect();
        }
    }

    static boolean loggedIn(Store s) { return !s.str("accountEmail", "").isEmpty(); }

    /** Gemmer kontoen. */
    static void apply(Store s, JSONObject poll) {
        s.setStr("key", poll.optString("key"));
        String e = poll.optString("email");
        if (e.isEmpty()) e = poll.optString("name", "Logget ind");
        s.setStr("accountEmail", e.isEmpty() ? "Logget ind" : e);
        s.setStr("accountProvider", poll.optString("provider"));
    }

    static void logout(Store s) {
        s.setStr("key", Store.newKey());
        s.setStr("accountEmail", "");
        s.setStr("accountProvider", "");
    }

    /** Fletter bogmærker med serveren (samme format som computeren) og sender resultatet tilbage. Blokerende. Returnerer antal bogmærker. */
    static int syncBookmarks(Store s) throws Exception {
        String key = s.str("key", "");
        Map<String, JSONObject> byUrl = new LinkedHashMap<>();
        JSONObject r = req("GET", "/api/sync/bookmarks", key, null);
        if (r.optBoolean("ok")) {
            JSONArray remote = new JSONArray(r.optString("data", "[]"));
            for (int i = 0; i < remote.length(); i++) {
                JSONObject o = remote.optJSONObject(i);
                if (o == null) continue;
                String u = o.optString("url");
                if (!Importer.web(u) || byUrl.containsKey(u)) continue;
                JSONObject n = new JSONObject().put("t", o.optString("title", u)).put("u", u).put("ts", o.optLong("ts"));
                if (o.has("id")) n.put("id", o.get("id"));
                byUrl.put(u, n);
            }
        } else if (!r.optString("error").toLowerCase().contains("findes ikke")) throw new Exception(r.optString("error", "Fejl"));
        JSONArray local = s.arr("bookmarks");
        long base = System.currentTimeMillis();
        for (int i = 0; i < local.length(); i++) {
            JSONObject o = local.optJSONObject(i);
            if (o == null) continue;
            String u = o.optString("u");
            if (!Importer.web(u) || byUrl.containsKey(u)) continue;
            byUrl.put(u, new JSONObject().put("t", o.optString("t", u)).put("u", u).put("id", base + i).put("ts", o.optLong("ts", base)));
        }
        JSONArray merged = new JSONArray();
        JSONArray out = new JSONArray();
        int n = 0;
        for (JSONObject o : byUrl.values()) {
            if (n++ >= Importer.MAX_BOOKMARKS) break;
            merged.put(o);
            out.put(new JSONObject().put("id", o.opt("id")).put("url", o.optString("u")).put("title", o.optString("t")).put("icon", "").put("ts", o.optLong("ts")));
        }
        s.setArr("bookmarks", merged);
        JSONObject put = req("PUT", "/api/sync/bookmarks", key, new JSONObject().put("data", out.toString()).put("updated", System.currentTimeMillis()));
        if (!put.optBoolean("ok")) throw new Exception(put.optString("error", "Kunne ikke gemme på serveren"));
        return merged.length();
    }
}
