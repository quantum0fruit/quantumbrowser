package com.quantum.browser;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Importér bogmærker og historik: bookmarks.html (alle browsere), Chromes "Bookmarks"-fil, eller Quantum-overførsel fra computeren. */
final class Importer {
    static final int MAX_BOOKMARKS = 3000;
    static final int MAX_HISTORY = 400;

    /** Resultat: bogmærker og historik som {t,u,ts}. */
    static final class Result {
        final JSONArray bookmarks = new JSONArray();
        final JSONArray history = new JSONArray();
    }

    static boolean web(String u) { return u != null && (u.startsWith("http://") || u.startsWith("https://")); }

    static String readAll(InputStream is, int max) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) {
            bo.write(buf, 0, n);
            if (bo.size() > max) throw new Exception("Filen er for stor.");
        }
        return new String(bo.toByteArray(), StandardCharsets.UTF_8);
    }

    static String decode(String s) {
        return s.replaceAll("<[^>]+>", "").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&#039;", "'").trim();
    }

    private static void addBm(Result r, String title, String url, long ts, Set<String> seen) throws Exception {
        if (!web(url) || r.bookmarks.length() >= MAX_BOOKMARKS || !seen.add(url)) return;
        r.bookmarks.put(new JSONObject().put("t", title == null || title.isEmpty() ? url : (title.length() > 300 ? title.substring(0, 300) : title)).put("u", url).put("ts", ts));
    }

    static Result parseHtml(String text) throws Exception {
        Result r = new Result();
        Set<String> seen = new HashSet<>();
        Matcher m = Pattern.compile("<A\\s+([^>]*)>([\\s\\S]*?)</A>", Pattern.CASE_INSENSITIVE).matcher(text);
        Pattern href = Pattern.compile("HREF=\"([^\"]*)\"", Pattern.CASE_INSENSITIVE);
        Pattern add = Pattern.compile("ADD_DATE=\"(\\d+)\"", Pattern.CASE_INSENSITIVE);
        while (m.find()) {
            Matcher h = href.matcher(m.group(1));
            if (!h.find()) continue;
            long ts = 0;
            Matcher a = add.matcher(m.group(1));
            if (a.find()) { try { ts = Long.parseLong(a.group(1)) * 1000L; } catch (Exception ignored) { } }
            addBm(r, decode(m.group(2)), decode(h.group(1)), ts, seen);
        }
        return r;
    }

    private static void walk(JSONObject n, Result r, Set<String> seen) throws Exception {
        if (n == null) return;
        if ("url".equals(n.optString("type"))) {
            long ts = 0;
            try { ts = Long.parseLong(n.optString("date_added", "0")) / 1000L - 11644473600000L; } catch (Exception ignored) { }
            addBm(r, n.optString("name"), n.optString("url"), Math.max(ts, 0), seen);
        }
        JSONArray ch = n.optJSONArray("children");
        if (ch != null) for (int i = 0; i < ch.length(); i++) walk(ch.optJSONObject(i), r, seen);
    }

    static Result parseJson(String text) throws Exception {
        JSONObject o = new JSONObject(text);
        Result r = new Result();
        Set<String> seen = new HashSet<>();
        JSONObject roots = o.optJSONObject("roots");
        if (roots != null) {
            java.util.Iterator<String> it = roots.keys();
            while (it.hasNext()) walk(roots.optJSONObject(it.next()), r, seen);
            return r;
        }
        if (o.optInt("quantum", 0) == 1) {
            JSONArray b = o.optJSONArray("bookmarks");
            if (b != null) for (int i = 0; i < b.length(); i++) { JSONObject x = b.optJSONObject(i); if (x != null) addBm(r, x.optString("t"), x.optString("u"), x.optLong("ts"), seen); }
            JSONArray h = o.optJSONArray("history");
            if (h != null) for (int i = 0; i < h.length() && r.history.length() < MAX_HISTORY; i++) {
                JSONObject x = h.optJSONObject(i);
                if (x != null && web(x.optString("u"))) r.history.put(new JSONObject().put("t", x.optString("t")).put("u", x.optString("u")).put("ts", x.optLong("ts")));
            }
            return r;
        }
        throw new Exception("Filen ligner ikke en bogmærkefil.");
    }

    static Result parse(String text) throws Exception {
        String t = text.trim();
        if (t.startsWith("<")) return parseHtml(t);
        if (t.startsWith("{")) return parseJson(t);
        throw new Exception("Filen ligner ikke en bogmærkefil.");
    }

    /** Henter overførslen fra computeren (koden = computerens kontokode). Blokerende. */
    static Result fetchTransfer(String code) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(Ai.SERVER + "/api/sync/transfer").openConnection();
        try {
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setRequestProperty("x-key", code);
            int status = c.getResponseCode();
            String txt = readAll(status >= 400 ? c.getErrorStream() : c.getInputStream(), 4 * 1024 * 1024);
            JSONObject o;
            try { o = new JSONObject(txt); } catch (Exception e) { throw new Exception("Serveren svarede uventet (" + status + ")"); }
            if (!o.optBoolean("ok")) throw new Exception(status == 404 ? "Der ligger intet til den kode. Tryk \"Send til telefonen\" på computeren først." : o.optString("error", "Fejl " + status));
            return parseJson(o.optString("data"));
        } catch (java.io.IOException e) {
            throw new Exception("Kunne ikke nå serveren. Tjek din forbindelse.");
        } finally {
            c.disconnect();
        }
    }

    /** Sletter overførslen igen. Blokerende, fejl ignoreres. */
    static void deleteTransfer(String code) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(Ai.SERVER + "/api/sync/transfer").openConnection();
            c.setRequestMethod("DELETE");
            c.setConnectTimeout(10000);
            c.setReadTimeout(10000);
            c.setRequestProperty("x-key", code);
            c.getResponseCode();
            c.disconnect();
        } catch (Exception ignored) { }
    }

    /** Fletter ind i butikken. Returnerer {nye bogmærker, nye historiklinjer}. */
    static int[] merge(Store s, Result r) throws Exception {
        Set<String> have = new HashSet<>();
        JSONArray bm = s.arr("bookmarks");
        for (int i = 0; i < bm.length(); i++) have.add(bm.optJSONObject(i).optString("u"));
        int nb = 0;
        for (int i = 0; i < r.bookmarks.length() && bm.length() < MAX_BOOKMARKS; i++) {
            JSONObject o = r.bookmarks.getJSONObject(i);
            if (have.add(o.optString("u"))) { bm.put(new JSONObject().put("t", o.optString("t")).put("u", o.optString("u"))); nb++; }
        }
        if (nb > 0) s.setArr("bookmarks", bm);

        JSONArray hi = s.arr("history");
        Set<String> hh = new HashSet<>();
        for (int i = 0; i < hi.length(); i++) hh.add(hi.optJSONObject(i).optString("u"));
        int nh = 0;
        JSONArray add = new JSONArray();
        for (int i = 0; i < r.history.length(); i++) {
            JSONObject o = r.history.getJSONObject(i);
            if (hh.add(o.optString("u"))) { add.put(o); nh++; }
        }
        if (nh > 0) {
            java.util.List<JSONObject> all = new java.util.ArrayList<>();
            for (int i = 0; i < hi.length(); i++) all.add(hi.getJSONObject(i));
            for (int i = 0; i < add.length(); i++) all.add(add.getJSONObject(i));
            java.util.Collections.sort(all, (x, y) -> Long.compare(y.optLong("ts"), x.optLong("ts")));
            JSONArray out = new JSONArray();
            for (int i = 0; i < all.size() && i < 600; i++) out.put(all.get(i));
            s.setArr("history", out);
        }
        return new int[]{nb, nh};
    }
}
