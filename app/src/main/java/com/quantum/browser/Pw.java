package com.quantum.browser;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URI;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Adgangskoder: krypteres med en nøgle i Android Keystore (forlader ikke telefonens sikre lager) og gemmes lokalt. */
final class Pw {
    private static final String ALIAS = "quantum_pw";
    private final Store store;

    Pw(Store store) { this.store = store; }

    static final class Item {
        String id, origin, user, pw; // pw = krypteret (base64)
        long ts;
        String host() { return hostOf(origin); }
    }

    static String hostOf(String url) {
        try {
            String h = new URI(url).getHost();
            return h == null ? "" : h.toLowerCase().replaceFirst("^www\\.", "");
        } catch (Exception e) { return ""; }
    }

    static String originOf(String url) {
        try {
            URI u = new URI(url);
            if (u.getHost() == null || !("http".equals(u.getScheme()) || "https".equals(u.getScheme()))) return "";
            return u.getScheme() + "://" + u.getHost() + (u.getPort() > 0 ? ":" + u.getPort() : "");
        } catch (Exception e) { return ""; }
    }

    // ---- kryptering ----
    private SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (!ks.containsAlias(ALIAS)) {
            KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            g.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256).build());
            return g.generateKey();
        }
        return (SecretKey) ks.getKey(ALIAS, null);
    }

    String enc(String plain) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, key());
        byte[] iv = c.getIV();
        byte[] ct = c.doFinal(plain.getBytes("UTF-8"));
        byte[] all = new byte[iv.length + ct.length];
        System.arraycopy(iv, 0, all, 0, iv.length);
        System.arraycopy(ct, 0, all, iv.length, ct.length);
        return Base64.encodeToString(all, Base64.NO_WRAP);
    }

    String dec(String b64) throws Exception {
        byte[] all = Base64.decode(b64, Base64.NO_WRAP);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, all, 0, 12));
        return new String(c.doFinal(all, 12, all.length - 12), "UTF-8");
    }

    boolean available() {
        try { key(); return true; } catch (Exception e) { return false; }
    }

    // ---- lager ----
    List<Item> all() {
        List<Item> out = new ArrayList<>();
        JSONArray a = store.arr("pw");
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            Item it = new Item();
            it.id = o.optString("id"); it.origin = o.optString("o"); it.user = o.optString("u"); it.pw = o.optString("p"); it.ts = o.optLong("ts");
            out.add(it);
        }
        return out;
    }

    private void write(List<Item> items) {
        JSONArray a = new JSONArray();
        try {
            for (Item it : items) a.put(new JSONObject().put("id", it.id).put("o", it.origin).put("u", it.user).put("p", it.pw).put("ts", it.ts));
        } catch (Exception ignored) { }
        store.setArr("pw", a);
    }

    List<Item> forHost(String host) {
        List<Item> out = new ArrayList<>();
        if (host == null || host.isEmpty()) return out;
        for (Item it : all()) if (host.equals(it.host())) out.add(it);
        return out;
    }

    Item find(String origin, String user) {
        String h = hostOf(origin);
        for (Item it : all()) if (h.equals(it.host()) && it.user.equals(user)) return it;
        return null;
    }

    /** Gemmer eller opdaterer. Kaster ved fejl. */
    void save(String origin, String user, String pw) throws Exception {
        String o = originOf(origin);
        if (o.isEmpty() || pw == null || pw.isEmpty()) throw new Exception("Ugyldigt websted eller tom adgangskode");
        user = user == null ? "" : user;
        List<Item> items = all();
        String h = hostOf(o);
        for (Item it : items) {
            if (h.equals(it.host()) && it.user.equals(user)) { it.pw = enc(pw); it.ts = System.currentTimeMillis(); write(items); return; }
        }
        Item n = new Item();
        n.id = UUID.randomUUID().toString(); n.origin = o; n.user = user; n.pw = enc(pw); n.ts = System.currentTimeMillis();
        items.add(n);
        write(items);
    }

    void update(String id, String user, String pw) throws Exception {
        List<Item> items = all();
        for (Item it : items) if (it.id.equals(id)) {
            if (user != null) it.user = user;
            if (pw != null && !pw.isEmpty()) it.pw = enc(pw);
            it.ts = System.currentTimeMillis();
        }
        write(items);
    }

    void remove(String id) {
        List<Item> items = all();
        List<Item> out = new ArrayList<>();
        for (Item it : items) if (!it.id.equals(id)) out.add(it);
        write(out);
    }

    // ---- "aldrig for dette websted" ----
    boolean never(String host) {
        JSONArray a = store.arr("pwNever");
        for (int i = 0; i < a.length(); i++) if (host.equals(a.optString(i))) return true;
        return false;
    }

    void setNever(String host, boolean on) {
        JSONArray a = store.arr("pwNever");
        JSONArray out = new JSONArray();
        for (int i = 0; i < a.length(); i++) if (!host.equals(a.optString(i))) out.put(a.optString(i));
        if (on) out.put(host);
        store.setArr("pwNever", out);
    }

    // ---- CSV (Chrome/Edge-eksport: name,url,username,password) ----
    static boolean looksLikeCsv(String text) {
        int nl = text.indexOf('\n');
        String head = (nl < 0 ? text : text.substring(0, nl)).toLowerCase();
        return head.contains("password") && head.contains("url");
    }

    static List<List<String>> parseCsv(String t) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean q = false;
        if (t.startsWith("﻿")) t = t.substring(1);
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (q) {
                if (c == '"') { if (i + 1 < t.length() && t.charAt(i + 1) == '"') { cur.append('"'); i++; } else q = false; }
                else cur.append(c);
            } else if (c == '"') q = true;
            else if (c == ',') { row.add(cur.toString()); cur.setLength(0); }
            else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < t.length() && t.charAt(i + 1) == '\n') i++;
                row.add(cur.toString()); cur.setLength(0);
                boolean any = false;
                for (String s : row) if (!s.isEmpty()) any = true;
                if (any) rows.add(row);
                row = new ArrayList<>();
            } else cur.append(c);
        }
        row.add(cur.toString());
        for (String s : row) if (!s.isEmpty()) { rows.add(row); break; }
        return rows;
    }

    /** Returnerer {tilføjet, sprunget over}. */
    int[] importCsv(String text) throws Exception {
        List<List<String>> rows = parseCsv(text);
        if (rows.size() < 2) throw new Exception("Filen er tom.");
        List<String> head = new ArrayList<>();
        for (String s : rows.get(0)) head.add(s.trim().toLowerCase());
        int iu = -1, in = -1, ip = -1;
        for (int i = 0; i < head.size(); i++) {
            String h = head.get(i);
            if (iu < 0 && (h.equals("url") || h.equals("login_uri") || h.equals("origin") || h.equals("website"))) iu = i;
            if (in < 0 && (h.equals("username") || h.equals("login_username") || h.equals("user"))) in = i;
            if (ip < 0 && (h.equals("password") || h.equals("login_password"))) ip = i;
        }
        if (iu < 0 || ip < 0) throw new Exception("Filen skal have kolonnerne url, username og password.");
        int added = 0, skipped = 0;
        for (int r = 1; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            try {
                String url = iu < row.size() ? row.get(iu) : "";
                String pw = ip < row.size() ? row.get(ip) : "";
                String user = in >= 0 && in < row.size() ? row.get(in) : "";
                if (originOf(url).isEmpty() || pw.isEmpty()) { skipped++; continue; }
                save(url, user, pw);
                added++;
            } catch (Exception e) { skipped++; }
        }
        return new int[]{added, skipped};
    }

    static String generate(int len) {
        String set = "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789!#$%&*?-_";
        java.security.SecureRandom r = new java.security.SecureRandom();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < len; i++) b.append(set.charAt(r.nextInt(set.length())));
        return b.toString();
    }
}
