package com.quantum.browser;

import android.app.Activity;
import android.app.DownloadManager;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Message;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.URLUtil;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.ByteArrayInputStream;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

public class MainActivity extends Activity {
    static final String NEWTAB = "file:///android_asset/newtab.html";
    static final String DESKTOP_UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";
    private static final String PAGE_JS = "(function(){var r=document.querySelector('article, main, [role=main]')||document.body;"
            + "var ps=[].slice.call(r.querySelectorAll('h1,h2,h3,p,li')).filter(function(e){return !e.closest('nav,header,footer,aside,form');})"
            + ".map(function(p){return (p.innerText||'').trim();}).filter(function(t){return t.length>25;});return ps.join('\\n').slice(0,9000);})()";
    private static final int REQ_FILE = 71;

    Store store;
    Blocker blocker;
    Ai ai;
    Reader reader;

    private final List<Tab> tabs = new ArrayList<>();
    private Tab active;
    private FrameLayout root;
    private FrameLayout content;
    private EditText omni;
    private TextView tabsBtn;
    private ProgressBar bar;
    private View customView;
    private WebChromeClient.CustomViewCallback customCb;
    private ValueCallback<Uri[]> fileCb;
    private String defaultUa;

    // ------------------------------------------------------------------ livscyklus
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        blocker = new Blocker(store);
        blocker.load(this);
        ai = new Ai(store);
        reader = new Reader(store, ai, () -> active);
        buildUi();
        Intent in = getIntent();
        Uri data = in == null ? null : in.getData();
        if (data != null && data.toString().startsWith("http")) newTab(data.toString(), false);
        else newTab(null, false);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        Uri data = intent == null ? null : intent.getData();
        if (data != null && data.toString().startsWith("http")) newTab(data.toString(), false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        String now = TimeZone.getDefault().getID();
        String last = store.str("lastTz", now);
        if (!now.equals(last)) {
            store.setStr("lastTz", now);
            String home = store.str("homeTz", now);
            Toast.makeText(this, "Ny tidszone: " + now + ". " + Panels.diffText(home, now, System.currentTimeMillis()), Toast.LENGTH_LONG).show();
        }
        for (Tab t : tabs) if (t.wv != null) t.wv.onResume();
    }

    @Override
    protected void onPause() {
        super.onPause();
        blocker.flush();
        blocker.commitTotal();
        for (Tab t : tabs) if (t.wv != null) t.wv.onPause();
    }

    // ------------------------------------------------------------------ brugerflade
    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        LinearLayout col = Ui.vbox(this);

        LinearLayout top = Ui.hbox(this);
        Ui.pad(top, this, 8, 6, 4, 6);

        tabsBtn = Ui.bold(this, "1", 13, Ui.TEXT);
        tabsBtn.setGravity(Gravity.CENTER);
        tabsBtn.setBackground(Ui.round(this, Ui.SURF2, 8));
        tabsBtn.setOnClickListener(v -> showTabs());
        top.addView(tabsBtn, Ui.lp(Ui.dp(this, 34), Ui.dp(this, 34)));

        omni = new EditText(this);
        omni.setSingleLine(true);
        omni.setHint("Søg eller skriv en adresse");
        omni.setHintTextColor(Ui.DIM);
        omni.setTextColor(Ui.TEXT);
        omni.setTextSize(15);
        omni.setBackground(Ui.round(this, Ui.SURF, 20));
        Ui.pad(omni, this, 16, 8, 16, 8);
        omni.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        omni.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        omni.setOnEditorActionListener((v, actionId, ev) -> {
            if (actionId == EditorInfo.IME_ACTION_GO || (ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                go(omni.getText().toString());
                omni.clearFocus();
                hideKeyboard();
                return true;
            }
            return false;
        });
        omni.setOnFocusChangeListener((v, has) -> {
            if (has) {
                if (active != null && !active.isNewTab()) omni.setText(active.url);
                omni.selectAll();
            } else {
                updateUi();
            }
        });
        LinearLayout.LayoutParams op = Ui.weight(1);
        op.setMargins(Ui.dp(this, 8), 0, Ui.dp(this, 4), 0);
        top.addView(omni, op);

        TextView menu = Ui.text(this, "⋮", 24, Ui.TEXT);
        menu.setGravity(Gravity.CENTER);
        menu.setOnClickListener(v -> mainMenu());
        top.addView(menu, Ui.lp(Ui.dp(this, 40), Ui.dp(this, 40)));
        col.addView(top);

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgressTintList(ColorStateList.valueOf(Ui.ACC));
        bar.setVisibility(View.GONE);
        col.addView(bar, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 3)));

        content = new FrameLayout(this);
        col.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);
    }

    private void hideKeyboard() {
        InputMethodManager m = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (m != null) m.hideSoftInputFromWindow(omni.getWindowToken(), 0);
    }

    Tab activeTab() { return active; }

    void updateUi() {
        tabsBtn.setText(String.valueOf(tabs.size()));
        if (active == null) return;
        if (!omni.hasFocus()) {
            if (active.isNewTab() || active.url.isEmpty()) {
                omni.setText("");
            } else {
                String shown = prettyUrl(active.url);
                omni.setText(active.incognito ? "🕶 " + shown : shown);
            }
        }
        if (active.progress > 0 && active.progress < 100) {
            bar.setVisibility(View.VISIBLE);
            bar.setProgress(active.progress);
        } else {
            bar.setVisibility(View.GONE);
        }
    }

    static String prettyUrl(String u) {
        if (u == null) return "";
        String s = u.replaceFirst("^https?://", "").replaceFirst("^www\\.", "");
        if (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    // ------------------------------------------------------------------ faner
    private Tab createTab(boolean incognito) {
        final Tab t = new Tab();
        t.incognito = incognito;
        t.wv = makeWebView(t);
        t.wv.setVisibility(View.GONE);
        content.addView(t.wv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        tabs.add(t);
        return t;
    }

    Tab newTab(String url, boolean incognito) {
        Tab t = createTab(incognito);
        switchTo(t);
        if (url == null) t.wv.loadUrl(NEWTAB);
        else t.wv.loadUrl(url);
        return t;
    }

    void switchTo(Tab t) {
        for (Tab x : tabs) if (x.wv != null) x.wv.setVisibility(x == t ? View.VISIBLE : View.GONE);
        active = t;
        if (t.wv != null) t.wv.requestFocus();
        omni.clearFocus();
        updateUi();
    }

    void closeTab(Tab t) {
        int i = tabs.indexOf(t);
        if (i < 0) return;
        tabs.remove(t);
        content.removeView(t.wv);
        if (t.incognito) {
            t.wv.clearHistory();
            t.wv.clearCache(true);
        }
        t.wv.destroy();
        t.wv = null;
        if (tabs.isEmpty()) {
            newTab(null, false);
        } else if (active == t) {
            switchTo(tabs.get(Math.min(i, tabs.size() - 1)));
        }
        updateUi();
    }

    /** Åbn en adresse. inNewTab=true åbner i en ny fane. */
    void openUrl(String url, boolean inNewTab, boolean incognito) {
        if (inNewTab || active == null) newTab(url, incognito);
        else active.wv.loadUrl(url);
    }

    private void go(String input) {
        String s = input.trim();
        if (s.isEmpty()) return;
        String url;
        if (s.matches("(?i)^(https?|file|about|data)://?.*") || s.startsWith("about:")) url = s;
        else if (!s.contains(" ") && (s.contains(".") || s.startsWith("localhost")) && !s.endsWith(".")) url = "https://" + s;
        else {
            try { url = store.str("search", "https://www.google.com/search?q=") + URLEncoder.encode(s, "UTF-8"); }
            catch (Exception e) { url = "https://www.google.com/search?q=" + s; }
        }
        if (active == null) newTab(url, false);
        else active.wv.loadUrl(url);
    }

    // ------------------------------------------------------------------ WebView
    private WebView makeWebView(final Tab tab) {
        final WebView wv = new WebView(this);
        WebSettings s = wv.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setLoadsImagesAutomatically(true);
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setAllowContentAccess(false);
        if (defaultUa == null) defaultUa = s.getUserAgentString().replace("; wv", "");
        s.setUserAgentString(defaultUa);
        if (tab.incognito) {
            s.setCacheMode(WebSettings.LOAD_NO_CACHE);
            s.setSaveFormData(false);
            CookieManager.getInstance().setAcceptThirdPartyCookies(wv, false);
        } else {
            CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true);
        }
        if (Build.VERSION.SDK_INT >= 29 && store.bool("forceDark", false)) s.setForceDark(WebSettings.FORCE_DARK_ON);
        wv.setBackgroundColor(Ui.BG);
        wv.addJavascriptInterface(new Bridge(tab), "Q");

        wv.setDownloadListener((url, ua, cd, mime, len) -> download(url, ua, cd, mime));
        wv.setOnLongClickListener(v -> {
            WebView.HitTestResult r = ((WebView) v).getHitTestResult();
            int type = r.getType();
            final String extra = r.getExtra();
            if (extra != null && (type == WebView.HitTestResult.SRC_ANCHOR_TYPE || type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE)) {
                linkMenu(extra);
                return true;
            }
            if (extra != null && type == WebView.HitTestResult.IMAGE_TYPE) {
                Ui.choose(this, "Billede", new String[]{"Gem billedet", "Åbn billedet i ny fane"}, new Runnable[]{
                        () -> download(extra, defaultUa, null, null), () -> newTab(extra, tab.incognito)});
                return true;
            }
            return false;
        });

        wv.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                String url = req.getUrl().toString();
                String scheme = req.getUrl().getScheme();
                if ("http".equals(scheme) || "https".equals(scheme)) {
                    if (req.isForMainFrame() && store.bool("stripParams", true)) {
                        String clean = Blocker.strip(url);
                        if (clean != null) { view.loadUrl(clean); return true; }
                    }
                    return false;
                }
                if ("file".equals(scheme) || "about".equals(scheme) || "data".equals(scheme) || "blob".equals(scheme)) return false;
                try {
                    Intent in = "intent".equals(scheme) ? Intent.parseUri(url, Intent.URI_INTENT_SCHEME) : new Intent(Intent.ACTION_VIEW, req.getUrl());
                    startActivity(in);
                } catch (Exception ignored) { }
                return true;
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                try {
                    Uri u = req.getUrl();
                    String sc = u.getScheme();
                    if (!req.isForMainFrame() && ("http".equals(sc) || "https".equals(sc))) {
                        String host = u.getHost();
                        String pageHost = null;
                        String cur = tab.url;
                        if (cur != null && cur.startsWith("http")) pageHost = Uri.parse(cur).getHost();
                        if (blocker.shouldBlock(host, pageHost)) {
                            tab.blocked++;
                            blocker.count(host);
                            return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
                        }
                    }
                } catch (Exception ignored) { }
                return null;
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap fav) {
                tab.url = url;
                tab.blocked = 0;
                tab.progress = 5;
                if (url != null && url.startsWith("file:///android_asset/newtab")) tab.title = "Ny fane";
                if (tab == active) updateUi();
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                tab.url = url;
                tab.progress = 100;
                String ttl = view.getTitle();
                if (ttl != null && !ttl.isEmpty() && !tab.isNewTab()) tab.title = ttl;
                if (!tab.incognito && url != null && url.startsWith("http")) store.addHistory(tab.title, url);
                if (tab == active) updateUi();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest req, WebResourceError err) {
                if (!req.isForMainFrame()) return;
                String url = req.getUrl().toString();
                String html = "<html><head><meta name='viewport' content='width=device-width, initial-scale=1'></head>"
                        + "<body style='background:#0E1226;color:#E8EAF6;font-family:sans-serif;padding:32px'>"
                        + "<h2>Siden kunne ikke åbnes</h2><p style='color:#9AA3C7'>" + android.text.TextUtils.htmlEncode(String.valueOf(err.getDescription()))
                        + "</p><p><a style='color:#F2A93B' href='" + android.text.TextUtils.htmlEncode(url) + "'>Prøv igen</a></p></body></html>";
                view.loadDataWithBaseURL(url, html, "text/html", "utf-8", url);
            }
        });

        wv.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int p) {
                tab.progress = p;
                if (tab == active) updateUi();
            }

            @Override
            public void onReceivedTitle(WebView view, String title) {
                if (title != null && !tab.isNewTab()) tab.title = title;
            }

            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                Tab nt = createTab(tab.incognito);
                switchTo(nt);
                WebView.WebViewTransport tr = (WebView.WebViewTransport) resultMsg.obj;
                tr.setWebView(nt.wv);
                resultMsg.sendToTarget();
                return true;
            }

            @Override
            public void onCloseWindow(WebView window) {
                for (Tab x : new ArrayList<>(tabs)) if (x.wv == window) closeTab(x);
            }

            @Override
            public void onShowCustomView(View view, CustomViewCallback cb) {
                if (customView != null) { cb.onCustomViewHidden(); return; }
                customView = view;
                customCb = cb;
                root.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
            }

            @Override
            public void onHideCustomView() {
                if (customView == null) return;
                root.removeView(customView);
                customView = null;
                getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
                if (customCb != null) customCb.onCustomViewHidden();
                customCb = null;
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                try {
                    startActivityForResult(params.createIntent(), REQ_FILE);
                } catch (Exception e) {
                    fileCb = null;
                    return false;
                }
                return true;
            }
        });
        return wv;
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_FILE && fileCb != null) {
            fileCb.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
            fileCb = null;
        }
    }

    private void download(String url, String ua, String cd, String mime) {
        if (Build.VERSION.SDK_INT <= 28 && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 5);
            Toast.makeText(this, "Giv adgang til lagring, og prøv igen", Toast.LENGTH_LONG).show();
            return;
        }
        try {
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
            if (mime != null) r.setMimeType(mime);
            String cookie = CookieManager.getInstance().getCookie(url);
            if (cookie != null) r.addRequestHeader("cookie", cookie);
            if (ua != null) r.addRequestHeader("User-Agent", ua);
            String name = URLUtil.guessFileName(url, cd, mime);
            r.setTitle(name);
            r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
            ((DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE)).enqueue(r);
            Toast.makeText(this, "Henter " + name, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Kunne ikke hente filen", Toast.LENGTH_SHORT).show();
        }
    }

    private void linkMenu(final String url) {
        Ui.choose(this, prettyUrl(url), new String[]{"Åbn i ny fane", "Åbn i ny inkognitofane", "Kopiér link", "Del link"}, new Runnable[]{
                () -> newTab(url, false), () -> newTab(url, true), () -> copy(url), () -> share(url)});
    }

    private void copy(String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("Link", text));
        Toast.makeText(this, "Kopieret", Toast.LENGTH_SHORT).show();
    }

    private void share(String text) {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, text);
        startActivity(Intent.createChooser(i, "Del"));
    }

    // ------------------------------------------------------------------ bro til ny fane-siden
    final class Bridge {
        private final Tab tab;
        Bridge(Tab t) { tab = t; }

        private boolean ok() { return tab.isNewTab(); }

        @JavascriptInterface public void go(final String q) { if (ok()) runOnUiThread(() -> MainActivity.this.go(q)); }
        @JavascriptInterface public void ai() { if (ok()) runOnUiThread(() -> AiChat.show(MainActivity.this)); }
        @JavascriptInterface public void dream() { if (ok()) runOnUiThread(() -> Panels.dream(MainActivity.this)); }
        @JavascriptInterface public void privacy() { if (ok()) runOnUiThread(() -> Panels.privacy(MainActivity.this)); }

        @JavascriptInterface
        public String tiles() {
            if (!ok()) return "[]";
            JSONArray out = new JSONArray();
            JSONArray bm = store.arr("bookmarks");
            for (int i = 0; i < bm.length() && out.length() < 8; i++) out.put(bm.optJSONObject(i));
            JSONArray h = store.arr("history");
            for (int i = 0; i < h.length() && out.length() < 8; i++) {
                JSONObject o = h.optJSONObject(i);
                if (o == null) continue;
                boolean dup = false;
                for (int k = 0; k < out.length(); k++) {
                    if (o.optString("u").equals(out.optJSONObject(k).optString("u"))) dup = true;
                }
                if (!dup) out.put(o);
            }
            return out.toString();
        }
    }

    // ------------------------------------------------------------------ hjælp til sider
    void pageText(Tab t, final ValueCallback<String> cb) {
        if (t == null || t.wv == null) { cb.onReceiveValue(""); return; }
        t.wv.evaluateJavascript(PAGE_JS, raw -> {
            String out = "";
            try {
                if (raw != null && !raw.equals("null")) {
                    Object o = new JSONTokener(raw).nextValue();
                    if (o instanceof String) out = (String) o;
                }
            } catch (Exception ignored) { }
            cb.onReceiveValue(out);
        });
    }

    void applyDark() {
        if (Build.VERSION.SDK_INT < 29) return;
        boolean on = store.bool("forceDark", false);
        for (Tab t : tabs) if (t.wv != null) t.wv.getSettings().setForceDark(on ? WebSettings.FORCE_DARK_ON : WebSettings.FORCE_DARK_OFF);
    }

    void clearData() {
        for (Tab t : tabs) if (t.wv != null) { t.wv.clearCache(true); t.wv.clearHistory(); }
        CookieManager.getInstance().removeAllCookies(null);
        CookieManager.getInstance().flush();
        WebStorage.getInstance().deleteAllData();
        store.setArr("history", new JSONArray());
        Toast.makeText(this, "Browserdata er ryddet", Toast.LENGTH_SHORT).show();
    }

    // ------------------------------------------------------------------ menuer
    private void mainMenu() {
        final Tab t = active;
        final boolean web = t != null && t.url != null && t.url.startsWith("http");
        final boolean marked = web && store.isBookmarked(t.url);
        String[] labels = {
                "Ny fane", "Ny inkognitofane",
                marked ? "Fjern bogmærke" : "Gem bogmærke",
                "Bogmærker", "Historik", "Downloads",
                "AI og opdagelse  ›", "Værktøjer  ›", "Side  ›", "Indstillinger"};
        Runnable[] acts = {
                () -> newTab(null, false), () -> newTab(null, true),
                () -> {
                    if (!web) { Toast.makeText(this, "Åbn en side først", Toast.LENGTH_SHORT).show(); return; }
                    store.toggleBookmark(t.title, t.url);
                    Toast.makeText(this, marked ? "Bogmærke fjernet" : "Gemt i bogmærker", Toast.LENGTH_SHORT).show();
                },
                () -> Panels.bookmarks(this), () -> Panels.history(this),
                () -> { try { startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)); } catch (Exception ignored) { } },
                this::aiMenu, this::toolsMenu, this::pageMenu, () -> Panels.settings(this)};
        Ui.choose(this, null, labels, acts);
    }

    private void aiMenu() {
        Ui.choose(this, "AI og opdagelse", new String[]{"AI-chat", reader.isOn() ? "AI-sidelæser (er tændt)" : "AI-sidelæser (løbende resumé)", "Dream Mode"}, new Runnable[]{
                () -> AiChat.show(this),
                () -> { reader.setOn(true); Panels.reader(this); },
                () -> Panels.dream(this)});
    }

    private void toolsMenu() {
        Ui.choose(this, "Værktøjer", new String[]{"Privacy Dashboard (" + blocker.total() + " blokeret)", "Tidszoner"}, new Runnable[]{
                () -> Panels.privacy(this), () -> Panels.timezones(this)});
    }

    private void pageMenu() {
        final Tab t = active;
        final boolean web = t != null && t.url != null && t.url.startsWith("http");
        Ui.choose(this, "Side", new String[]{"Genindlæs", "Del siden", "Kopiér link", "Find på siden",
                (t != null && t.desktop) ? "Slå skrivebordsversion fra" : "Skrivebordsversion"}, new Runnable[]{
                () -> { if (t != null && t.wv != null) t.wv.reload(); },
                () -> { if (web) share(t.url); },
                () -> { if (web) copy(t.url); },
                this::findInPage,
                () -> {
                    if (t == null || t.wv == null) return;
                    t.desktop = !t.desktop;
                    t.wv.getSettings().setUserAgentString(t.desktop ? DESKTOP_UA : defaultUa);
                    t.wv.reload();
                }});
    }

    private void findInPage() {
        final Tab t = active;
        if (t == null || t.wv == null) return;
        final EditText in = new EditText(this);
        in.setSingleLine(true);
        in.setTextColor(Ui.TEXT);
        in.setHint("Find på siden");
        in.setHintTextColor(Ui.DIM);
        Ui.dlg(this).setTitle("Find på siden").setView(in)
                .setPositiveButton("Find", (d, w) -> {
                    t.wv.findAllAsync(in.getText().toString());
                    Toast.makeText(this, "Brug Find igen for at søge efter noget andet", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Ryd", (d, w) -> t.wv.clearMatches()).show();
    }

    private void showTabs() {
        final Context c = this;
        final LinearLayout body = Ui.vbox(c);
        Ui.pad(body, c, 12, 4, 12, 16);
        final Dialog d = Ui.full(c, "Faner (" + tabs.size() + ")", body, true);
        for (final Tab t : new ArrayList<>(tabs)) {
            LinearLayout row = Ui.hbox(c);
            row.setBackground(Ui.round(c, t == active ? Ui.SURF2 : Ui.SURF, 10));
            Ui.pad(row, c, 12, 8, 4, 8);
            LinearLayout.LayoutParams rp = Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rp.setMargins(0, Ui.dp(c, 6), 0, 0);
            row.setLayoutParams(rp);
            LinearLayout txt = Ui.vbox(c);
            TextView title = Ui.bold(c, (t.incognito ? "🕶 " : "") + (t.title == null || t.title.isEmpty() ? "Ny fane" : t.title), 15, Ui.TEXT);
            title.setSingleLine(true);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            TextView url = Ui.text(c, t.isNewTab() ? "Ny fane" : prettyUrl(t.url), 12, Ui.DIM);
            url.setSingleLine(true);
            url.setEllipsize(android.text.TextUtils.TruncateAt.END);
            txt.addView(title);
            txt.addView(url);
            row.addView(txt, Ui.weight(1));
            TextView x = Ui.text(c, "✕", 18, Ui.TEXT);
            x.setGravity(Gravity.CENTER);
            x.setOnClickListener(v -> { closeTab(t); d.dismiss(); if (tabs.size() > 0) showTabs(); });
            row.addView(x, Ui.lp(Ui.dp(c, 48), Ui.dp(c, 40)));
            txt.setOnClickListener(v -> { d.dismiss(); switchTo(t); });
            body.addView(row);
        }
        LinearLayout btns = Ui.hbox(c);
        Ui.pad(btns, c, 0, 14, 0, 0);
        btns.addView(Ui.primary(c, "+ Ny fane", v -> { d.dismiss(); newTab(null, false); }));
        btns.addView(Ui.btn(c, "+ Inkognito", v -> { d.dismiss(); newTab(null, true); }));
        body.addView(btns);
        d.show();
    }

    // ------------------------------------------------------------------ tilbage-knap
    @Override
    public void onBackPressed() {
        if (customView != null) {
            if (customCb != null) customCb.onCustomViewHidden();
            root.removeView(customView);
            customView = null;
            customCb = null;
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
            return;
        }
        if (omni.hasFocus()) { omni.clearFocus(); hideKeyboard(); return; }
        if (active != null && active.wv != null && active.wv.canGoBack()) {
            active.wv.goBack();
            return;
        }
        if (tabs.size() > 1 && active != null) { closeTab(active); return; }
        super.onBackPressed();
    }
}
