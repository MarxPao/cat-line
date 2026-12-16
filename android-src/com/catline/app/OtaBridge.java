package com.catline.app;

import android.app.Activity;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

/**
 * Ponte JavaScript para o atualizador OTA (window.AndroidOta).
 */
public class OtaBridge {
    private final Activity activity;
    private final WebView webView;

    public OtaBridge(Activity activity, WebView webView) {
        this.activity = activity;
        this.webView = webView;
    }

    @JavascriptInterface
    public void markBootOk() {
        OtaUpdater.markBootOk(activity);
    }

    @JavascriptInterface
    public String getStatus() {
        return OtaUpdater.getStatusJson(activity);
    }

    @JavascriptInterface
    public void checkNow() {
        OtaUpdater.checkInBackground(activity, webView, true);
    }

    @JavascriptInterface
    public void applyUpdateNow() {
        OtaUpdater.applyUpdateNow(activity, webView);
    }

    @JavascriptInterface
    public void resetToEmbedded() {
        OtaUpdater.resetToEmbedded(activity, webView);
    }
}
