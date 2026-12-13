package com.builder.htmlapp;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Foreground-safe Nova APK updater.
 * Downloads the artifact zip natively (survives WebView backgrounding),
 * unzips the first entry, verifies package id and versionCode against the
 * installed app, writes the APK via MediaStore and fires ACTION_VIEW.
 * Every failure path reports back to the web layer and never throws.
 */
public class ApkUpdateService extends Service {
    private static final String CH = "updates";
    private static final int NID = 42;
    private volatile boolean running = false;

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(final Intent intent, int flags, int startId) {
        if (running) { return START_NOT_STICKY; }
        running = true;
        final String url = intent == null ? null : intent.getStringExtra("url");
        final String token = intent == null ? null : intent.getStringExtra("token");
        final String name = intent == null ? "Nova-update.apk" : intent.getStringExtra("name");
        try { goForeground(0, "Starting"); } catch (Throwable ignored) {}
        final PowerManager.WakeLock wl;
        PowerManager.WakeLock tmp = null;
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            tmp = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nova:apkupdate");
            tmp.acquire(15 * 60 * 1000L);
        } catch (Throwable ignored) {}
        wl = tmp;
        new Thread(new Runnable() { public void run() {
            try {
                work(url, token, name);
            } catch (Throwable t) {
                fail("خطأ: " + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage()));
            } finally {
                try { if (wl != null && wl.isHeld()) { wl.release(); } } catch (Throwable ignored) {}
                running = false;
                try { stopForeground(true); } catch (Throwable ignored) {}
                stopSelf();
            }
        }}, "apk-update").start();
        return START_NOT_STICKY;
    }

    private void goForeground(int pct, String stage) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(CH, "App updates", NotificationManager.IMPORTANCE_LOW));
        }
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
            ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        b.setContentTitle("Nova update").setContentText(stage + (pct > 0 ? " " + pct + "%" : ""))
         .setSmallIcon(android.R.drawable.stat_sys_download)
         .setOngoing(true).setOnlyAlertOnce(true);
        if (pct > 0) { b.setProgress(100, pct, false); }
        startForeground(NID, b.build());
    }

    private void progress(int pct, String stage) {
        try { goForeground(pct, stage); } catch (Throwable ignored) {}
        try { MainActivity.reportUpdateProgress(pct, stage); } catch (Throwable ignored) {}
    }

    private void fail(String msg) {
        try { MainActivity.reportUpdateError(msg); } catch (Throwable ignored) {}
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(new NotificationChannel(CH, "App updates", NotificationManager.IMPORTANCE_LOW));
            }
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH) : new Notification.Builder(this);
            b.setContentTitle("Nova update failed").setContentText(msg)
             .setSmallIcon(android.R.drawable.stat_notify_error).setAutoCancel(true);
            nm.notify(NID + 1, b.build());
        } catch (Throwable ignored) {}
    }

    private HttpURLConnection open(String url, String token, boolean withAuth) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(30000);
        c.setReadTimeout(60000);
        if (withAuth && token != null && token.length() > 0) {
            c.setRequestProperty("Authorization", "Bearer " + token);
            c.setRequestProperty("Accept", "application/vnd.github+json");
        }
        return c;
    }

    private void work(String url, String token, String name) throws Throwable {
        if (url == null || token == null) { fail("بيانات ناقصة"); return; }
        progress(0, "بنزّل");
        // Follow redirects manually so the token never leaves github.com/api.github.com.
        String cur = url;
        HttpURLConnection c = null;
        for (int hops = 0; hops < 5; hops++) {
            c = open(cur, token, hops == 0);
            int code = c.getResponseCode();
            if (code >= 300 && code < 400) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null) { fail("تحويل غلط"); return; }
                cur = loc;
                continue;
            }
            if (code != 200) { fail("GitHub رد " + code); c.disconnect(); return; }
            break;
        }
        if (c == null) { fail("تحويل غلط"); return; }

        File zip = new File(getCacheDir(), "nova-update.zip");
        File apk = new File(getCacheDir(), "nova-update.apk");
        long total = c.getContentLength();
        InputStream in = c.getInputStream();
        OutputStream out = new FileOutputStream(zip);
        byte[] buf = new byte[65536];
        long got = 0;
        int lastPct = -1;
        int n;
        while ((n = in.read(buf)) >= 0) {
            out.write(buf, 0, n);
            got += n;
            if (total > 0) {
                int pct = (int) (got * 100 / total);
                if (pct != lastPct && pct % 5 == 0) { lastPct = pct; progress(pct, "بنزّل"); }
            }
        }
        out.close(); in.close(); c.disconnect();
        if (total > 0 && got != total) { fail("التحميل وقف في النص"); return; }

        progress(100, "بجهز التثبيت");
        boolean found = false;
        /* A published release asset is the APK itself; an Actions artifact is a zip that holds it.
           If what we downloaded is already this app's APK, use it as it is instead of looking for an
           APK inside it, which is what made a release download fail with "no APK in the file". */
        PackageInfo direct = getPackageManager().getPackageArchiveInfo(zip.getAbsolutePath(), 0);
        if (direct != null && direct.packageName != null && direct.packageName.equals(getPackageName())) {
            apk = zip;
            found = true;
        }
        if (!found) {
            ZipInputStream zin = new ZipInputStream(new FileInputStream(zip));
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                if (e.getName() != null && e.getName().toLowerCase().endsWith(".apk")) {
                    OutputStream ao = new FileOutputStream(apk);
                    while ((n = zin.read(buf)) >= 0) { ao.write(buf, 0, n); }
                    ao.close();
                    found = true;
                    break;
                }
            }
            zin.close();
        }
        if (!found) { fail("مفيش APK جوه الملف"); return; }

        // Refuse anything that is not an in-place update of this very app.
        PackageManager pm = getPackageManager();
        PackageInfo ai = pm.getPackageArchiveInfo(apk.getAbsolutePath(), 0);
        if (ai == null || ai.packageName == null || !ai.packageName.equals(getPackageName())) {
            fail("الملف مش بتاع التطبيق ده" + (ai == null ? "" : " (" + ai.packageName + ")"));
            return;
        }
        int newVc = Build.VERSION.SDK_INT >= 28 ? (int) ai.getLongVersionCode() : ai.versionCode;
        int myVc;
        try {
            PackageInfo me = pm.getPackageInfo(getPackageName(), 0);
            myVc = Build.VERSION.SDK_INT >= 28 ? (int) me.getLongVersionCode() : me.versionCode;
        } catch (Throwable t) { myVc = 0; }
        if (newVc < myVc) { fail("النسخة اللي نزّلتها أقدم من اللي عندك (" + newVc + " أصغر من " + myVc + ")، فمش هينفع تركّبها فوقها"); return; }
        if (newVc == myVc) { fail("إنت على أحدث نسخة (" + myVc + "). مفيش بيلد أحدث على main دلوقتي."); return; }

        progress(100, "بفتح شاشة التثبيت");
        String safe = (name == null || name.length() == 0) ? "app.apk" : name.replaceAll("[^A-Za-z0-9._-]", "_");
        android.content.ContentValues v = new android.content.ContentValues();
        v.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, safe);
        v.put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive");
        v.put(android.provider.MediaStore.Downloads.IS_PENDING, 1);
        Uri uri = getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        if (uri == null) { fail("Save failed"); return; }
        OutputStream os = getContentResolver().openOutputStream(uri);
        FileInputStream fis = new FileInputStream(apk);
        while ((n = fis.read(buf)) >= 0) { os.write(buf, 0, n); }
        fis.close(); os.close();
        v.clear(); v.put(android.provider.MediaStore.Downloads.IS_PENDING, 0);
        getContentResolver().update(uri, v, null, null);
        try { zip.delete(); apk.delete(); } catch (Throwable ignored) {}

        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
            try { MainActivity.reportUpdateDone(); } catch (Throwable ignored) {}
        } catch (Throwable t) {
            fail("Install failed");
        }
    }
}
