package com.catline.app;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.webkit.WebView;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Atualizador Over-The-Air (OTA) seguro para o bundle HTML do Cat Line.
 * Preserva a origem file:///android_asset/ e o localStorage, valida SHA-256
 * e faz rollback automatico para o asset embutido em caso de falha no boot.
 */
public final class OtaUpdater {
    public static final String MANIFEST_URL = "https://marxpao.github.io/cat-line/ota/version.json";
    public static final String ALLOWED_PREFIX = "https://marxpao.github.io/cat-line/";
    public static final String ASSET_BASE_URL = "file:///android_asset/";
    public static final String ASSET_ENTRY_URL = "file:///android_asset/index.html";

    private static final String PREFS_NAME = "catline_ota";
    private static final String KEY_BOOT_STRIKES = "boot_strikes";
    private static final String KEY_LAST_CHECK = "last_check_ms";
    private static final long CHECK_INTERVAL_MS = 15L * 60L * 1000L;
    private static final int MAX_MANIFEST_BYTES = 64 * 1024;
    private static final int MAX_BUNDLE_BYTES = 8 * 1024 * 1024;
    private static final AtomicBoolean CHECKING = new AtomicBoolean(false);

    private OtaUpdater() {}

    public static void loadIntoWebView(Context ctx, WebView webView) {
        if (ctx == null || webView == null) return;
        String html = loadBestHtml(ctx);
        if (html != null) {
            webView.loadDataWithBaseURL(ASSET_BASE_URL, html, "text/html", "UTF-8", null);
        } else {
            webView.loadUrl(ASSET_ENTRY_URL);
        }
    }

    public static synchronized String loadBestHtml(Context ctx) {
        File dir = getOtaDir(ctx);
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String apkVersion = getApkVersionName(ctx);

        File pendingFile = new File(dir, "pending.html");
        File pendingVerFile = new File(dir, "pending_version.txt");
        File activeFile = new File(dir, "bundle.html");
        File activeVerFile = new File(dir, "version.txt");

        if (pendingFile.exists() && pendingVerFile.exists()) {
            String pendingVer = readSmallText(pendingVerFile);
            String currentVer = activeVerFile.exists() ? readSmallText(activeVerFile) : apkVersion;
            if (compareVersions(pendingVer, apkVersion) > 0 && compareVersions(pendingVer, currentVer) >= 0) {
                if (activeFile.exists()) activeFile.delete();
                if (pendingFile.renameTo(activeFile)) {
                    writeSmallText(activeVerFile, pendingVer);
                    pendingVerFile.delete();
                    prefs.edit().putInt(KEY_BOOT_STRIKES, 0).apply();
                }
            } else {
                pendingFile.delete();
                pendingVerFile.delete();
            }
        }

        if (activeFile.exists() && activeVerFile.exists()) {
            String activeVer = readSmallText(activeVerFile);
            int strikes = prefs.getInt(KEY_BOOT_STRIKES, 0);
            if (strikes >= 2 || compareVersions(activeVer, apkVersion) <= 0) {
                activeFile.delete();
                activeVerFile.delete();
                prefs.edit().putInt(KEY_BOOT_STRIKES, 0).apply();
                return null;
            }
            String html = readTextFile(activeFile, MAX_BUNDLE_BYTES);
            if (isValidBundleHtml(html)) {
                prefs.edit().putInt(KEY_BOOT_STRIKES, strikes + 1).apply();
                return html;
            }
            activeFile.delete();
            activeVerFile.delete();
            prefs.edit().putInt(KEY_BOOT_STRIKES, 0).apply();
        }
        return null;
    }

    public static void markBootOk(Context ctx) {
        if (ctx == null) return;
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
           .edit()
           .putInt(KEY_BOOT_STRIKES, 0)
           .apply();
    }

    public static void checkInBackground(final Context ctx, final WebView webView, final boolean force) {
        if (ctx == null) return;
        final Context appCtx = ctx.getApplicationContext();
        SharedPreferences prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        long lastCheck = prefs.getLong(KEY_LAST_CHECK, 0L);
        if (!force && (now - lastCheck) < CHECK_INTERVAL_MS) return;
        if (!CHECKING.compareAndSet(false, true)) return;

        Thread worker = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    performCheckAndDownload(appCtx, webView);
                } finally {
                    CHECKING.set(false);
                }
            }
        }, "CatLineOtaWorker");
        worker.setDaemon(true);
        worker.start();
    }

    private static void performCheckAndDownload(Context ctx, WebView webView) {
        try {
            String manifestJson = fetchText(MANIFEST_URL + "?t=" + System.currentTimeMillis(), MAX_MANIFEST_BYTES);
            JSONObject manifest = new JSONObject(manifestJson);
            String remoteVersion = manifest.optString("version", "").trim();
            String remoteSha = manifest.optString("sha256", "").trim().toLowerCase();
            String bundleUrl = manifest.optString("url", "").trim();
            int minNativeCode = manifest.optInt("minNativeCode", 0);

            String apkVersion = getApkVersionName(ctx);
            int apkCode = getApkVersionCode(ctx);
            File dir = getOtaDir(ctx);
            String activeVer = readSmallText(new File(dir, "version.txt"));
            String pendingVer = readSmallText(new File(dir, "pending_version.txt"));

            String highest = apkVersion;
            if (compareVersions(activeVer, highest) > 0) highest = activeVer;
            if (compareVersions(pendingVer, highest) > 0) highest = pendingVer;

            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
               .edit()
               .putLong(KEY_LAST_CHECK, System.currentTimeMillis())
               .apply();

            if (remoteVersion.isEmpty() || compareVersions(remoteVersion, highest) <= 0) {
                notifyStatus(webView, "up_to_date", highest);
                return;
            }
            if (minNativeCode > apkCode) {
                notifyStatus(webView, "apk_required", remoteVersion);
                return;
            }
            if (!bundleUrl.startsWith(ALLOWED_PREFIX) || remoteSha.length() != 64) {
                notifyStatus(webView, "error", remoteVersion);
                return;
            }

            File tmpFile = new File(dir, "bundle.html.tmp");
            String actualSha = downloadWithSha256(bundleUrl + "?v=" + remoteVersion, tmpFile, MAX_BUNDLE_BYTES);
            if (!remoteSha.equalsIgnoreCase(actualSha)) {
                tmpFile.delete();
                notifyStatus(webView, "error", remoteVersion);
                return;
            }

            String downloadedHtml = readTextFile(tmpFile, MAX_BUNDLE_BYTES);
            if (!isValidBundleHtml(downloadedHtml)) {
                tmpFile.delete();
                notifyStatus(webView, "error", remoteVersion);
                return;
            }

            File pendingFile = new File(dir, "pending.html");
            if (pendingFile.exists()) pendingFile.delete();
            if (!tmpFile.renameTo(pendingFile)) {
                tmpFile.delete();
                notifyStatus(webView, "error", remoteVersion);
                return;
            }
            writeSmallText(new File(dir, "pending_version.txt"), remoteVersion);
            notifyReady(webView, remoteVersion);
        } catch (Exception ignored) {
            notifyStatus(webView, "offline", "");
        }
    }

    public static void applyUpdateNow(final Activity activity, final WebView webView) {
        if (activity == null || webView == null) return;
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                loadIntoWebView(activity, webView);
            }
        });
    }

    public static void resetToEmbedded(final Activity activity, final WebView webView) {
        if (activity == null || webView == null) return;
        File dir = getOtaDir(activity);
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) f.delete();
        }
        activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_BOOT_STRIKES, 0)
                .apply();
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                webView.loadUrl(ASSET_ENTRY_URL);
            }
        });
    }

    public static String getStatusJson(Context ctx) {
        try {
            File dir = getOtaDir(ctx);
            String apkVersion = getApkVersionName(ctx);
            int apkCode = getApkVersionCode(ctx);
            File activeFile = new File(dir, "bundle.html");
            File activeVerFile = new File(dir, "version.txt");
            File pendingFile = new File(dir, "pending.html");
            File pendingVerFile = new File(dir, "pending_version.txt");

            String activeVer = (activeFile.exists() && activeVerFile.exists()) ? readSmallText(activeVerFile) : apkVersion;
            String pendingVer = (pendingFile.exists() && pendingVerFile.exists()) ? readSmallText(pendingVerFile) : "";
            boolean usingOta = activeFile.exists() && compareVersions(activeVer, apkVersion) > 0;
            long lastCheck = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getLong(KEY_LAST_CHECK, 0L);

            JSONObject obj = new JSONObject();
            obj.put("apkVersion", apkVersion);
            obj.put("apkVersionCode", apkCode);
            obj.put("activeVersion", usingOta ? activeVer : apkVersion);
            obj.put("pendingVersion", pendingVer);
            obj.put("usingOta", usingOta);
            obj.put("lastCheckMs", lastCheck);
            return obj.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    public static int compareVersions(String a, String b) {
        String[] pa = (a == null ? "" : a).replaceAll("[^0-9.]", "").split("\\.");
        String[] pb = (b == null ? "" : b).replaceAll("[^0-9.]", "").split("\\.");
        int len = Math.max(pa.length, pb.length);
        for (int i = 0; i < len; i++) {
            int va = (i < pa.length && pa[i].length() > 0) ? parseIntSafe(pa[i]) : 0;
            int vb = (i < pb.length && pb[i].length() > 0) ? parseIntSafe(pb[i]) : 0;
            if (va != vb) return va > vb ? 1 : -1;
        }
        return 0;
    }

    private static int parseIntSafe(String s) {
        try {
            return Integer.parseInt(s);
        } catch (Exception e) {
            return 0;
        }
    }

    private static void notifyReady(final WebView webView, final String version) {
        if (webView == null) return;
        final String js = "window.onCatLineOtaReady && window.onCatLineOtaReady(" + JSONObject.quote(version) + ");";
        webView.post(new Runnable() {
            @Override
            public void run() {
                webView.evaluateJavascript(js, null);
            }
        });
    }

    private static void notifyStatus(final WebView webView, final String status, final String version) {
        if (webView == null) return;
        try {
            JSONObject obj = new JSONObject();
            obj.put("status", status);
            obj.put("version", version);
            final String js = "window.onCatLineOtaStatus && window.onCatLineOtaStatus(" + obj.toString() + ");";
            webView.post(new Runnable() {
                @Override
                public void run() {
                    webView.evaluateJavascript(js, null);
                }
            });
        } catch (Exception ignored) {}
    }

    private static File getOtaDir(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "ota");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private static String getApkVersionName(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return pi.versionName != null ? pi.versionName : "0.0.0";
        } catch (Exception e) {
            return "0.0.0";
        }
    }

    private static int getApkVersionCode(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= 28) {
                return (int) pi.getLongVersionCode();
            }
            return pi.versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    private static boolean isValidBundleHtml(String html) {
        if (html == null || html.length() < 10000) return false;
        String lower = html.toLowerCase();
        return lower.contains("<html") && lower.contains("</html>");
    }

    private static String fetchText(String rawUrl, int maxBytes) throws Exception {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(rawUrl).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(12000);
            conn.setUseCaches(false);
            conn.setRequestProperty("Cache-Control", "no-cache");
            if (conn.getResponseCode() != 200) throw new IllegalStateException("HTTP " + conn.getResponseCode());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int total = 0;
            try (InputStream in = conn.getInputStream()) {
                int r;
                while ((r = in.read(buf)) != -1) {
                    total += r;
                    if (total > maxBytes) throw new IllegalStateException("Manifest too large");
                    out.write(buf, 0, r);
                }
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String downloadWithSha256(String rawUrl, File dest, int maxBytes) throws Exception {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(rawUrl).openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(20000);
            conn.setUseCaches(false);
            conn.setRequestProperty("Cache-Control", "no-cache");
            if (conn.getResponseCode() != 200) throw new IllegalStateException("HTTP " + conn.getResponseCode());
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[8192];
            int total = 0;
            try (InputStream in = conn.getInputStream(); FileOutputStream out = new FileOutputStream(dest)) {
                int r;
                while ((r = in.read(buf)) != -1) {
                    total += r;
                    if (total > maxBytes) throw new IllegalStateException("Bundle too large");
                    md.update(buf, 0, r);
                    out.write(buf, 0, r);
                }
            }
            byte[] digest = md.digest();
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                int v = b & 0xff;
                if (v < 16) hex.append('0');
                hex.append(Integer.toHexString(v));
            }
            return hex.toString();
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readSmallText(File f) {
        if (f == null || !f.exists()) return "";
        String txt = readTextFile(f, 1024);
        return txt != null ? txt.trim() : "";
    }

    private static void writeSmallText(File f, String content) {
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write((content == null ? "" : content).getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {}
    }

    private static String readTextFile(File f, int maxBytes) {
        if (f == null || !f.exists() || f.length() > maxBytes) return null;
        try (FileInputStream in = new FileInputStream(f); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int total = 0;
            int r;
            while ((r = in.read(buf)) != -1) {
                total += r;
                if (total > maxBytes) return null;
                out.write(buf, 0, r);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }
}
