package com.quantum.browser;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** AI via din egen Cloudflare-server (samme som computerversionen). */
final class Ai {
    static final String SERVER = "https://quantum-sync.madebykids111.workers.dev";
    static final String SYSTEM = "Du er Quantum, en hjælpsom assistent i en browser. Svar kort og klart på dansk, medmindre brugeren skriver på et andet sprog. Opfind ikke fakta, og sig til, hvis du er i tvivl.";

    private final Store store;
    private volatile long downUntil;

    Ai(Store store) { this.store = store; }

    boolean temporarilyDown() { return System.currentTimeMillis() < downUntil; }

    /** Blokerende kald - brug fra en baggrundstråd. */
    String ask(JSONArray messages, int maxTokens) throws Exception {
        JSONArray all = new JSONArray();
        all.put(new JSONObject().put("role", "system").put("content", SYSTEM));
        for (int i = 0; i < messages.length(); i++) all.put(messages.get(i));
        JSONObject body = new JSONObject().put("messages", all).put("max_tokens", maxTokens);
        HttpURLConnection c = (HttpURLConnection) new URL(SERVER + "/api/ai").openConnection();
        try {
            c.setRequestMethod("POST");
            c.setConnectTimeout(15000);
            c.setReadTimeout(60000);
            c.setDoOutput(true);
            c.setRequestProperty("content-type", "application/json");
            c.setRequestProperty("x-key", store.str("key", ""));
            OutputStream os = c.getOutputStream();
            os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            os.close();
            int code = c.getResponseCode();
            InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String txt = read(is);
            JSONObject o;
            try { o = new JSONObject(txt); } catch (Exception e) { throw new Exception("Serveren svarede uventet (" + code + ")"); }
            if (!o.optBoolean("ok")) {
                downUntil = System.currentTimeMillis() + 60000;
                throw new Exception(o.optString("error", "Fejl " + code));
            }
            return o.optString("text", "").trim();
        } catch (java.io.IOException e) {
            downUntil = System.currentTimeMillis() + 60000;
            throw new Exception("Kunne ikke nå serveren. Tjek din forbindelse.");
        } finally {
            c.disconnect();
        }
    }

    static String read(InputStream is) throws java.io.IOException {
        if (is == null) return "";
        BufferedReader r = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        String l;
        while ((l = r.readLine()) != null) sb.append(l).append('\n');
        r.close();
        return sb.toString();
    }

    /** Hent tekst fra en URL (bruges til Wikipedia). */
    static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent", "QuantumBrowser/1.0 (Android)");
            return read(c.getInputStream());
        } finally {
            c.disconnect();
        }
    }
}
