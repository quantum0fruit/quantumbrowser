package com.quantum.browser;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.security.SecureRandom;
import java.util.TimeZone;

/** Alt der gemmes på telefonen: indstillinger, bogmærker, historik, statistik. */
final class Store {
    final SharedPreferences sp;

    Store(Context c) {
        sp = c.getSharedPreferences("quantum", Context.MODE_PRIVATE);
        SharedPreferences.Editor e = sp.edit();
        if (!sp.contains("key")) e.putString("key", newKey());
        String tz = TimeZone.getDefault().getID();
        if (!sp.contains("homeTz")) e.putString("homeTz", tz);
        if (!sp.contains("lastTz")) e.putString("lastTz", tz);
        e.apply();
    }

    static String newKey() {
        String a = "abcdefghjkmnpqrstuvwxyz23456789";
        SecureRandom r = new SecureRandom();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 27; i++) {
            if (i > 0 && i % 9 == 0) b.append('-');
            b.append(a.charAt(r.nextInt(a.length())));
        }
        return b.toString();
    }

    boolean bool(String k, boolean def) { return sp.getBoolean(k, def); }
    void setBool(String k, boolean v) { sp.edit().putBoolean(k, v).apply(); }
    String str(String k, String def) { return sp.getString(k, def); }
    void setStr(String k, String v) { sp.edit().putString(k, v).apply(); }
    long lng(String k, long def) { return sp.getLong(k, def); }
    void setLng(String k, long v) { sp.edit().putLong(k, v).apply(); }

    JSONArray arr(String k) {
        try { return new JSONArray(sp.getString(k, "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    void setArr(String k, JSONArray a) { sp.edit().putString(k, a.toString()).apply(); }

    JSONObject obj(String k) {
        try { return new JSONObject(sp.getString(k, "{}")); } catch (Exception e) { return new JSONObject(); }
    }

    void setObj(String k, JSONObject o) { sp.edit().putString(k, o.toString()).apply(); }

    // ---- bogmærker ----
    boolean isBookmarked(String url) {
        JSONArray a = arr("bookmarks");
        for (int i = 0; i < a.length(); i++) if (url.equals(a.optJSONObject(i).optString("u"))) return true;
        return false;
    }

    void toggleBookmark(String title, String url) {
        JSONArray a = arr("bookmarks");
        JSONArray out = new JSONArray();
        boolean had = false;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (url.equals(o.optString("u"))) { had = true; continue; }
            out.put(o);
        }
        if (!had) {
            try { out.put(new JSONObject().put("t", title == null || title.isEmpty() ? url : title).put("u", url)); } catch (Exception ignored) { }
        }
        setArr("bookmarks", out);
    }

    void removeBookmark(String url) {
        JSONArray a = arr("bookmarks");
        JSONArray out = new JSONArray();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (!url.equals(o.optString("u"))) out.put(o);
        }
        setArr("bookmarks", out);
    }

    // ---- historik ----
    void addHistory(String title, String url) {
        if (url == null || !url.startsWith("http")) return;
        JSONArray a = arr("history");
        JSONArray out = new JSONArray();
        try {
            out.put(new JSONObject().put("t", title == null || title.isEmpty() ? url : title).put("u", url).put("ts", System.currentTimeMillis()));
            for (int i = 0; i < a.length() && out.length() < 400; i++) {
                JSONObject o = a.optJSONObject(i);
                if (!url.equals(o.optString("u"))) out.put(o);
            }
        } catch (Exception ignored) { }
        setArr("history", out);
    }
}
