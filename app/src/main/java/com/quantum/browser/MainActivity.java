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
    private static final int REQ_IMPORT = 72;
    private static final int REQ_AUTH = 73;
    Pw pw;
    private final Runnable pwSyncTask = () -> pwSyncNow(null);
    void schedulePwSync() { Ui.cancel(pwSyncTask); Ui.later(pwSyncTask, 5000); }
    /** Synkroniserer adgangskoder i baggrunden, hvis man er logget ind og har valgt en synk-adgangskode. cb (kan være null) får fejltekst eller null + resultat på hovedtråden. */
    void pwSyncNow(final java.util.function.BiConsumer<String, Pw.SyncResult> cb) {
        if (!Account.loggedIn(store) || !pw.hasPass()) { if (cb != null) Ui.main(() -> cb.accept("nopass", null)); return; }
        new Thread(() -> {
            String err = null; Pw.SyncResult r = null;
            try { r = pw.syncWithServer(cb != null); }
            catch (Exception e) { err = "wrongpass".equals(e.getMessage()) ? "Forkert synk-adgangskode (den skal være den samme på alle enheder)." : String.valueOf(e.getMessage()); }
            final String fe = err; final Pw.SyncResult fr = r;
            Ui.main(() -> { if (cb != null) cb.accept(fe, fr); });
        }).start();
    }
    private String pwScript = "";
    private Runnable pendingAuth;
    Runnable importDone;
    String lastGoogleHeaderUrl;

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
    private Icon lockIcon, reloadIcon, backIcon, fwdIcon;
    private LinearLayout shieldChip;
    private TextView shieldNum;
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
        pw = new Pw(store);
        pw.onChange = () -> { store.setBool("pwDirty", true); schedulePwSync(); };
        if (Account.loggedIn(store)) new Thread(() -> { try { Account.syncBookmarks(store); } catch (Exception ignored) { } try { if (pw.hasPass()) pw.syncWithServer(false); } catch (Exception ignored) { } }).start();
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
    private View cell(Icon ic, View.OnClickListener l) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(Ui.ripple(this, Color.TRANSPARENT, 24));
        f.setOnClickListener(l);
        f.addView(ic, new FrameLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24), Gravity.CENTER));
        return f;
    }

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        LinearLayout col = Ui.vbox(this);

        // ---- øverst: adresselinjen som en pille
        LinearLayout topWrap = Ui.vbox(this);
        Ui.pad(topWrap, this, 10, 8, 10, 6);
        LinearLayout pill = Ui.hbox(this);
        pill.setBackground(Ui.round(this, Ui.SURF, 24));
        Ui.pad(pill, this, 14, 0, 4, 0);

        lockIcon = new Icon(this, Icon.SEARCH, Ui.DIM);
        pill.addView(lockIcon, Ui.lp(Ui.dp(this, 18), Ui.dp(this, 18)));

        omni = new EditText(this);
        omni.setSingleLine(true);
        omni.setHint("Søg eller skriv en adresse");
        omni.setHintTextColor(Ui.DIM);
        omni.setTextColor(Ui.TEXT);
        omni.setTextSize(15);
        omni.setBackground(null);
        Ui.pad(omni, this, 10, 0, 6, 0);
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
        pill.addView(omni, Ui.weight(1));

        shieldChip = Ui.hbox(this);
        shieldChip.setBackground(Ui.ripple(this, 0x33F2A93B, 14));
        Ui.pad(shieldChip, this, 8, 4, 10, 4);
        shieldChip.addView(new Icon(this, Icon.SHIELD, Ui.ACC), Ui.lp(Ui.dp(this, 16), Ui.dp(this, 16)));
        shieldNum = Ui.bold(this, "0", 12, Ui.ACC);
        Ui.pad(shieldNum, this, 4, 0, 0, 0);
        shieldChip.addView(shieldNum);
        shieldChip.setVisibility(View.GONE);
        shieldChip.setOnClickListener(v -> Panels.privacy(this));
        LinearLayout.LayoutParams sp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.setMargins(0, 0, Ui.dp(this, 4), 0);
        pill.addView(shieldChip, sp);

        reloadIcon = new Icon(this, Icon.RELOAD, Ui.TEXT);
        FrameLayout rw = new FrameLayout(this);
        rw.setBackground(Ui.ripple(this, Color.TRANSPARENT, 20));
        rw.addView(reloadIcon, new FrameLayout.LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20), Gravity.CENTER));
        rw.setOnClickListener(v -> {
            if (active == null || active.wv == null) return;
            if (active.progress > 0 && active.progress < 100) active.wv.stopLoading(); else active.wv.reload();
        });
        pill.addView(rw, Ui.lp(Ui.dp(this, 40), Ui.dp(this, 40)));
        topWrap.addView(pill, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 46)));
        col.addView(topWrap);

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgressTintList(ColorStateList.valueOf(Ui.ACC));
        bar.setVisibility(View.INVISIBLE);
        col.addView(bar, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 3)));

        content = new FrameLayout(this);
        col.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // ---- nederst: navigation inden for tommelfingerens rækkevidde
        View line = new View(this);
        line.setBackgroundColor(0x22FFFFFF);
        col.addView(line, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, 1));
        LinearLayout nav = Ui.hbox(this);
        nav.setBackgroundColor(0xFF12183A);
        backIcon = new Icon(this, Icon.BACK, Ui.TEXT);
        fwdIcon = new Icon(this, Icon.FORWARD, Ui.TEXT);
        nav.addView(cell(backIcon, v -> { if (active != null && active.wv != null && active.wv.canGoBack()) active.wv.goBack(); }), Ui.weight(1));
        nav.addView(cell(fwdIcon, v -> { if (active != null && active.wv != null && active.wv.canGoForward()) active.wv.goForward(); }), Ui.weight(1));
        nav.addView(cell(new Icon(this, Icon.HOME, Ui.TEXT), v -> { if (active != null && active.wv != null) active.wv.loadUrl(NEWTAB); }), Ui.weight(1));

        tabsBtn = Ui.bold(this, "1", 12, Ui.TEXT);
        tabsBtn.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable ob = new android.graphics.drawable.GradientDrawable();
        ob.setCornerRadius(Ui.dp(this, 7));
        ob.setStroke(Ui.dp(this, 2), Ui.TEXT);
        tabsBtn.setBackground(ob);
        FrameLayout tw = new FrameLayout(this);
        tw.setBackground(Ui.ripple(this, Color.TRANSPARENT, 24));
        tw.setOnClickListener(v -> showTabs());
        tw.addView(tabsBtn, new FrameLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24), Gravity.CENTER));
        nav.addView(tw, Ui.weight(1));

        nav.addView(cell(new Icon(this, Icon.MENU, Ui.TEXT), v -> mainMenu()), Ui.weight(1));
        col.addView(nav, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 54)));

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
        boolean blank = active.isNewTab() || active.url == null || active.url.isEmpty();
        if (!omni.hasFocus()) omni.setText(blank ? "" : prettyUrl(active.url));
        if (active.incognito) lockIcon.set(Icon.GHOST, Ui.ACC);
        else if (blank) lockIcon.set(Icon.SEARCH, Ui.DIM);
        else if (active.url.startsWith("https")) lockIcon.set(Icon.LOCK, 0xFF7BD88F);
        else lockIcon.set(Icon.WARN, 0xFFFF8A65);

        if (active.blocked > 0 && !blank) {
            shieldChip.setVisibility(View.VISIBLE);
            shieldNum.setText(String.valueOf(active.blocked));
        } else {
            shieldChip.setVisibility(View.GONE);
        }
        boolean loading = active.progress > 0 && active.progress < 100;
        reloadIcon.set(loading ? Icon.CLOSE : Icon.RELOAD, Ui.TEXT);
        bar.setVisibility(loading ? View.VISIBLE : View.INVISIBLE);
        if (loading) bar.setProgress(active.progress);
        boolean cb = active.wv != null && active.wv.canGoBack();
        boolean cf = active.wv != null && active.wv.canGoForward();
        backIcon.setAlpha(cb ? 1f : 0.3f);
        fwdIcon.setAlpha(cf ? 1f : 0.3f);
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
        if (active != null && active != t) capture(active);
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
        if (defaultUa == null) defaultUa = s.getUserAgentString().replace("; wv", "").replace("Version/4.0 ", "");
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
        if (!tab.incognito) wv.addJavascriptInterface(new PwBridge(tab), "QPW");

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
                new Sheet(this, "Billede")
                        .row(Icon.DOWNLOAD, "Gem billedet", () -> download(extra, defaultUa, null, null))
                        .row(Icon.GLOBE, "Åbn billedet i ny fane", () -> newTab(extra, tab.incognito))
                        .show();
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
                    // Google afviser WebView-login pga. headeren X-Requested-With (app-navnet). Send den tom på Googles login-sider.
                    if (req.isForMainFrame() && req.getUrl().getHost() != null && req.getUrl().getHost().endsWith("google.com") && !"POST".equals(req.getMethod())
                            && (req.getUrl().getHost().startsWith("accounts.") || req.getUrl().getPath().startsWith("/signin") || req.getUrl().getPath().startsWith("/ServiceLogin"))
                            && !url.equals(lastGoogleHeaderUrl)) {
                        lastGoogleHeaderUrl = url;
                        java.util.Map<String, String> hdr = new java.util.HashMap<>();
                        hdr.put("X-Requested-With", "");
                        view.loadUrl(url, hdr);
                        return true;
                    }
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
                tab.fillAsked = false;
                tab.blocked = 0;
                tab.progress = 5;
                if (url != null && url.startsWith("file:///android_asset/newtab")) tab.title = "Ny fane";
                if (tab == active) updateUi();
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                tab.url = url;
                if (!tab.incognito && url != null && url.startsWith("http") && store.bool("pwOn", true)) view.evaluateJavascript(pwScript(), null);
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
        if (req == REQ_AUTH) {
            Runnable r = pendingAuth;
            pendingAuth = null;
            if (res == RESULT_OK && r != null) r.run();
            return;
        }
        if (req == REQ_IMPORT) {
            if (res == RESULT_OK && data != null && data.getData() != null) {
                final Uri uri = data.getData();
                Panels.importFile(this, uri);
            }
            return;
        }
        if (req == REQ_FILE && fileCb != null) {
            fileCb.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
            fileCb = null;
        }
    }

    // ---------------------------------------------------------------- adgangskoder
    private String pwScript() {
        if (pwScript.isEmpty()) {
            try (java.io.InputStream is = getAssets().open("pw.js")) { pwScript = Importer.readAll(is, 200000); } catch (Exception ignored) { }
        }
        return pwScript;
    }

    /** Beder om telefonens skærmlås, før noget følsomt vises. Hvis telefonen ikke har skærmlås, køres handlingen direkte. */
    void authThen(Runnable r) {
        try {
            android.app.KeyguardManager km = (android.app.KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
            if (km != null && km.isDeviceSecure()) {
                Intent i = km.createConfirmDeviceCredentialIntent("Bekræft, at det er dig", "For at se adgangskoder");
                if (i != null) { pendingAuth = r; startActivityForResult(i, REQ_AUTH); return; }
            }
        } catch (Exception ignored) { }
        r.run();
    }

    private void offerSave(final Tab t, String json) {
        try {
            if (!store.bool("pwOn", true) || t.incognito || t != active || isFinishing()) return;
            JSONObject o = new JSONObject(json);
            final String origin = o.optString("origin"), user = o.optString("user"), pass = o.optString("pw");
            if (pass.isEmpty() || pass.length() > 500 || !Pw.hostOf(origin).equals(Pw.hostOf(t.url))) return;
            final String host = Pw.hostOf(origin);
            if (pw.never(host)) return;
            final Pw.Item ex = pw.find(origin, user);
            if (ex != null) { try { if (pass.equals(pw.dec(ex.pw))) return; } catch (Exception ignored) { } }
            if (!pw.available()) { Toast.makeText(this, "Adgangskoder kan ikke gemmes: telefonens kryptering er ikke tilgængelig.", Toast.LENGTH_LONG).show(); return; }
            final boolean upd = ex != null;
            Ui.later(() -> {
                if (isFinishing()) return;
                Ui.dlg(this).setTitle(upd ? "Opdatér adgangskoden?" : "Vil du gemme adgangskoden?")
                        .setMessage(host + (user.isEmpty() ? "" : "\n" + user) + "\n\nGemmes krypteret på telefonen.")
                        .setPositiveButton(upd ? "Opdatér" : "Gem", (d, w) -> {
                            try { pw.save(origin, user, pass); Toast.makeText(this, upd ? "Adgangskoden er opdateret" : "Adgangskoden er gemt", Toast.LENGTH_SHORT).show(); }
                            catch (Exception e) { Toast.makeText(this, "Kunne ikke gemme: " + e.getMessage(), Toast.LENGTH_LONG).show(); }
                        })
                        .setNeutralButton("Aldrig her", (d, w) -> { pw.setNever(host, true); Toast.makeText(this, "Spørger ikke igen på " + host, Toast.LENGTH_SHORT).show(); })
                        .setNegativeButton("Ikke nu", null).show();
            }, 700);
        } catch (Exception ignored) { }
    }

    private void offerFill(final Tab t) {
        if (!store.bool("pwOn", true) || t.incognito || t != active || t.fillAsked || isFinishing() || t.wv == null) return;
        final java.util.List<Pw.Item> items = pw.forHost(Pw.hostOf(t.url));
        if (items.isEmpty()) return;
        t.fillAsked = true;
        String[] labels = new String[items.size()];
        Runnable[] acts = new Runnable[items.size()];
        for (int i = 0; i < items.size(); i++) {
            final Pw.Item it = items.get(i);
            labels[i] = it.user.isEmpty() ? "(intet brugernavn)" : it.user;
            acts[i] = () -> {
                try {
                    String pass = pw.dec(it.pw);
                    if (t.wv != null && Pw.hostOf(t.url).equals(it.host())) t.wv.evaluateJavascript("window.__qpwFill(" + JSONObject.quote(it.user) + "," + JSONObject.quote(pass) + ")", null);
                } catch (Exception e) { Toast.makeText(this, "Kunne ikke hente adgangskoden", Toast.LENGTH_SHORT).show(); }
            };
        }
        Ui.choose(this, "Gemte logins: " + Pw.hostOf(t.url), labels, acts);
    }

    private final class PwBridge {
        final Tab tab;
        PwBridge(Tab tab) { this.tab = tab; }
        @JavascriptInterface public void submit(final String json) { runOnUiThread(() -> offerSave(tab, json)); }
        @JavascriptInterface public void focus() { runOnUiThread(() -> offerFill(tab)); }
    }

    void pickImportFile() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, REQ_IMPORT);
        } catch (Exception e) {
            Toast.makeText(this, "Kunne ikke åbne filvælgeren", Toast.LENGTH_SHORT).show();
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
        final boolean inc = active != null && active.incognito;
        new Sheet(this, prettyUrl(url))
                .row(Icon.PLUS, "Åbn i ny fane", () -> newTab(url, inc))
                .row(Icon.GHOST, "Åbn i ny inkognitofane", () -> newTab(url, true))
                .row(Icon.COPY, "Kopiér link", () -> copy(url))
                .row(Icon.SHARE, "Del link", () -> share(url))
                .show();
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
        @JavascriptInterface public String stats() { return ok() ? String.valueOf(blocker.total()) : "0"; }
        @JavascriptInterface public void tz() { if (ok()) runOnUiThread(() -> Panels.timezones(MainActivity.this)); }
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
        new Sheet(this, null)
                .quick(Icon.PLUS, "Ny fane", () -> newTab(null, false))
                .quick(Icon.GHOST, "Inkognito", () -> newTab(null, true))
                .quick(marked ? Icon.STAR_FILL : Icon.STAR, marked ? "Fjern" : "Bogmærke", () -> {
                    if (!web) { Toast.makeText(this, "Åbn en side først", Toast.LENGTH_SHORT).show(); return; }
                    store.toggleBookmark(t.title, t.url);
                    Toast.makeText(this, marked ? "Bogmærke fjernet" : "Gemt i bogmærker", Toast.LENGTH_SHORT).show();
                })
                .quick(Icon.SHARE, "Del", () -> { if (web) share(t.url); })
                .row(Icon.BOOKMARK, "Bogmærker", () -> Panels.bookmarks(this))
                .row(Icon.CLOCK, "Historik", () -> Panels.history(this))
                .row(Icon.GLOBE, Account.loggedIn(store) ? store.str("accountEmail", "") : "Log ind", Account.loggedIn(store) ? "Konto og synkronisering" : "Med Google eller Microsoft", () -> Panels.account(this))
                .row(Icon.SHIELD, "Adgangskoder", "Gemte logins, krypteret på telefonen", () -> Panels.passwords(this))
                .row(Icon.DOWNLOAD, "Importér data", "Fra Chrome, Edge, Firefox eller computeren", () -> Panels.importer(this))
                .row(Icon.DOWNLOAD, "Downloads", () -> { try { startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)); } catch (Exception ignored) { } })
                .sub(Icon.SPARKLE, "AI og opdagelse", this::aiMenu)
                .sub(Icon.GRID, "Værktøjer", this::toolsMenu)
                .sub(Icon.GLOBE, "Side", this::pageMenu)
                .row(Icon.SLIDERS, "Indstillinger", () -> Panels.settings(this))
                .show();
    }

    private void aiMenu() {
        new Sheet(this, "AI og opdagelse")
                .row(Icon.BACK, "Tilbage", this::mainMenu)
                .row(Icon.CHAT, "AI-chat", "Spørg om siden eller hvad som helst", () -> AiChat.show(this))
                .row(Icon.BOLT, "AI-sidelæser", reader.isOn() ? "Er tændt: løbende resumé, mens du scroller" : "Løbende resumé, mens du scroller", () -> { reader.setOn(true); Panels.reader(this); })
                .row(Icon.SPARKLE, "Dream Mode", "Fascinerende sider ud fra dine interesser", () -> Panels.dream(this))
                .show();
    }

    private void toolsMenu() {
        new Sheet(this, "Værktøjer")
                .row(Icon.BACK, "Tilbage", this::mainMenu)
                .row(Icon.SHIELD, "Privacy Dashboard", blocker.total() + " reklamer og trackere blokeret", () -> Panels.privacy(this))
                .row(Icon.CLOCK, "Tidszoner", "Hjemme, her og verdensure", () -> Panels.timezones(this))
                .show();
    }

    private void pageMenu() {
        final Tab t = active;
        final boolean web = t != null && t.url != null && t.url.startsWith("http");
        new Sheet(this, "Side")
                .row(Icon.BACK, "Tilbage", this::mainMenu)
                .row(Icon.RELOAD, "Genindlæs", () -> { if (t != null && t.wv != null) t.wv.reload(); })
                .row(Icon.COPY, "Kopiér link", () -> { if (web) copy(t.url); })
                .row(Icon.SEARCH, "Find på siden", this::findInPage)
                .row(Icon.DESKTOP, "Skrivebordsversion", (t != null && t.desktop) ? "Til" : "Fra", () -> {
                    if (t == null || t.wv == null) return;
                    t.desktop = !t.desktop;
                    t.wv.getSettings().setUserAgentString(t.desktop ? DESKTOP_UA : defaultUa);
                    t.wv.reload();
                })
                .show();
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

    /** Lille billede af siden til faneoversigten. */
    private void capture(Tab t) {
        try {
            if (t == null || t.wv == null || t.incognito || t.isNewTab()) return;
            int w = t.wv.getWidth(), h = t.wv.getHeight();
            if (w <= 0 || h <= 0 || t.wv.getVisibility() != View.VISIBLE) return;
            float sc = 360f / w;
            int bh = Math.min(Math.round(h * sc), 300);
            Bitmap b = Bitmap.createBitmap(360, Math.max(bh, 1), Bitmap.Config.ARGB_8888);
            android.graphics.Canvas cv = new android.graphics.Canvas(b);
            cv.scale(sc, sc);
            t.wv.draw(cv);
            t.thumb = b;
        } catch (Throwable ignored) { }
    }

    private void showTabs() {
        capture(active);
        final Context c = this;
        final LinearLayout body = Ui.vbox(c);
        Ui.pad(body, c, 12, 4, 12, 16);
        final Dialog d = Ui.full(c, tabs.size() == 1 ? "1 fane" : tabs.size() + " faner", body, true);
        int screenW = getResources().getDisplayMetrics().widthPixels;
        final int cardW = (screenW - Ui.dp(c, 24) - Ui.dp(c, 10)) / 2;
        LinearLayout row = null;
        for (int i = 0; i < tabs.size(); i++) {
            final Tab t = tabs.get(i);
            if (i % 2 == 0) {
                row = Ui.hbox(c);
                row.setBaselineAligned(false);
                LinearLayout.LayoutParams rp = Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rp.bottomMargin = Ui.dp(c, 10);
                body.addView(row, rp);
            }
            LinearLayout card = Ui.vbox(c);
            android.graphics.drawable.GradientDrawable cbg = Ui.round(c, Ui.SURF, 14);
            if (t == active) cbg.setStroke(Ui.dp(c, 2), Ui.ACC);
            card.setBackground(cbg);
            Ui.pad(card, c, 6, 6, 6, 4);

            FrameLayout thumb = new FrameLayout(c);
            thumb.setBackground(Ui.round(c, t.incognito ? 0xFF14102B : Ui.SURF2, 10));
            thumb.setClipToOutline(true);
            if (t.thumb != null && !t.incognito) {
                android.widget.ImageView iv = new android.widget.ImageView(c);
                iv.setImageBitmap(t.thumb);
                iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
                thumb.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            } else {
                int ic = t.incognito ? Icon.GHOST : (t.isNewTab() ? Icon.SEARCH : Icon.GLOBE);
                thumb.addView(new Icon(c, ic, t.incognito ? Ui.ACC : Ui.DIM), new FrameLayout.LayoutParams(Ui.dp(c, 34), Ui.dp(c, 34), Gravity.CENTER));
            }
            card.addView(thumb, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, Math.round((cardW - Ui.dp(c, 12)) * 0.78f)));

            LinearLayout head = Ui.hbox(c);
            TextView title = Ui.text(c, t.title == null || t.title.isEmpty() ? "Ny fane" : t.title, 13, Ui.TEXT);
            title.setSingleLine(true);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            Ui.pad(title, c, 4, 0, 0, 0);
            head.addView(title, Ui.weight(1));
            FrameLayout xw = new FrameLayout(c);
            xw.setBackground(Ui.ripple(c, Color.TRANSPARENT, 16));
            xw.addView(new Icon(c, Icon.CLOSE, Ui.DIM), new FrameLayout.LayoutParams(Ui.dp(c, 16), Ui.dp(c, 16), Gravity.CENTER));
            xw.setOnClickListener(v -> { closeTab(t); d.dismiss(); showTabs(); });
            head.addView(xw, Ui.lp(Ui.dp(c, 32), Ui.dp(c, 32)));
            card.addView(head);
            card.setOnClickListener(v -> { d.dismiss(); switchTo(t); });

            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(cardW, ViewGroup.LayoutParams.WRAP_CONTENT);
            cp.rightMargin = i % 2 == 0 ? Ui.dp(c, 10) : 0;
            row.addView(card, cp);
        }
        LinearLayout btns = Ui.hbox(c);
        Ui.pad(btns, c, 0, 6, 0, 0);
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
