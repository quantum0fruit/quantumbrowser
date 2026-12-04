package com.quantum.browser;

import android.webkit.WebView;

final class Tab {
    private static int counter = 0;
    final int id = ++counter;
    WebView wv;
    boolean incognito;
    boolean desktop;
    volatile String url = "";
    String title = "";
    boolean fillAsked;
    int blocked;
    int progress;
    android.graphics.Bitmap thumb;

    boolean isNewTab() {
        return url != null && url.startsWith("file:///android_asset/newtab");
    }
}
