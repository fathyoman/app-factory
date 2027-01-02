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
        final String sha = intent == null ? "" : intent.getStringExtra("sha256");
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
                work(url, token, name, sha);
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

    /**
     * مدخلات البوابة من الملف اللي نزل ومن النسخة الشغالة. أي حاجة مش قادرة تتقرأ بترجع فاضية،
     * والبوابة بترفضها — الفشل هنا معناه «مش متأكد»، ومش متأكد = مايثبتش.
     */
    private com.builder.htmlapp.apk.ApkGate.Verdict gateVerdict(java.io.File apk, int newVc, int myVc) throws Exception {
        PackageManager pm = getPackageManager();
        int flag = Build.VERSION.SDK_INT >= 28
            ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        java.util.List<String> newSig = com.builder.htmlapp.apk.ApkInstallGate.signers(pm.getPackageArchiveInfo(apk.getAbsolutePath(), flag));
        java.util.List<String> curSig = com.builder.htmlapp.apk.ApkInstallGate.signers(pm.getPackageInfo(getPackageName(), flag));
        String newPage = com.builder.htmlapp.apk.ApkGate.pageOf(apk);
        String curPage = com.builder.htmlapp.apk.ApkGate.pageOf(new java.io.File(getApplicationInfo().sourceDir));
        PackageInfo ai = pm.getPackageArchiveInfo(apk.getAbsolutePath(), 0);
        String pkg = ai == null ? null : ai.packageName;
        return com.builder.htmlapp.apk.ApkGate.check(pkg, getPackageName(), newVc, myVc, newSig, curSig, newPage, curPage);
    }

    /** بصمات sha256 لكل شهادة توقيع في حزمة، أو قايمة فاضية لو مش قادر يقرا. */
    private static java.util.List<String> signers(PackageInfo info) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        if (info == null) return out;
        try {
            android.content.pm.Signature[] arr;
            if (Build.VERSION.SDK_INT >= 28) {
                android.content.pm.SigningInfo si = info.signingInfo;
                arr = si == null ? null
                    : (si.hasMultipleSigners() ? si.getApkContentsSigners() : si.getSigningCertificateHistory());
            } else {
                arr = info.signatures;
            }
            if (arr == null) return out;
            for (android.content.pm.Signature sg : arr) {
                java.security.MessageDigest d = java.security.MessageDigest.getInstance("SHA-256");
                byte[] h = d.digest(sg.toByteArray());
                StringBuilder b = new StringBuilder();
                for (byte x : h) b.append(String.format("%02x", x));
                out.add(b.toString());
            }
        } catch (Throwable ignored) { }
        return out;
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

    /** A mobile link stalls; one stall must not throw away a 110 MB download. */
    private static final int CONNECT_TIMEOUT_MS = 45000;
    private static final int READ_TIMEOUT_MS = 180000;
    private static final int MAX_ATTEMPTS = 3;

    private HttpURLConnection open(String url, String token, boolean withAuth, long fromByte) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(CONNECT_TIMEOUT_MS);
        c.setReadTimeout(READ_TIMEOUT_MS);
        if (fromByte > 0) { c.setRequestProperty("Range", "bytes=" + fromByte + "-"); }
        if (withAuth && token != null && token.length() > 0) {
            c.setRequestProperty("Authorization", "Bearer " + token);
            c.setRequestProperty("Accept", "application/vnd.github+json");
        }
        return c;
    }

    /* SHA-256 of a file, lower-case hex. */
    private static String sha256Of(java.io.File f) throws Throwable {
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
        java.io.FileInputStream fs = new java.io.FileInputStream(f);
        try {
            byte[] b = new byte[65536];
            int n;
            while ((n = fs.read(b)) > 0) { md.update(b, 0, n); }
        } finally { try { fs.close(); } catch (Throwable ignored) {} }
        byte[] d = md.digest();
        StringBuilder sb = new StringBuilder();
        for (byte x : d) { sb.append(String.format("%02x", x & 0xff)); }
        return sb.toString();
    }

    private void work(String url, String token, String name, String sha) throws Throwable {
        if (url == null || token == null) { fail("بيانات ناقصة"); return; }
        progress(0, "بنزّل");
        File zip = new File(getCacheDir(), "nova-update.zip");
        File apk = new File(getCacheDir(), "nova-update.apk");
        if (zip.exists()) { try { zip.delete(); } catch (Throwable ignored) {} }

        long total = -1;
        long got = 0;
        String lastWhy = "";
        boolean done = false;
        byte[] buf = new byte[65536];
        int n;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS && !done; attempt++) {
            if (attempt > 1) {
                progress(total > 0 ? (int) (got * 100 / total) : 0,
                         "بعيد المحاولة " + attempt + " من " + MAX_ATTEMPTS);
                try { Thread.sleep(attempt == 2 ? 2000L : 5000L); } catch (Throwable ignored) {}
            }
            HttpURLConnection c = null;
            try {
                // Follow redirects by hand so the token never leaves github.com/api.github.com.
                String cur = url;
                int code = 0;
                for (int hops = 0; hops < 5; hops++) {
                    c = open(cur, token, hops == 0, got);
                    code = c.getResponseCode();
                    if (code >= 300 && code < 400) {
                        String loc = c.getHeaderField("Location");
                        c.disconnect();
                        c = null;
                        if (loc == null) { fail("تحويل غلط"); return; }
                        cur = loc;
                        continue;
                    }
                    break;
                }
                if (c == null) { fail("تحويل غلط"); return; }
                if (code == 416) {
                    // The server says that range is already satisfied: nothing left to fetch.
                    if (total > 0 && got >= total) { done = true; break; }
                    try { zip.delete(); } catch (Throwable ignored) {}
                    got = 0; total = -1;
                    lastWhy = "الرابط رفض استكمال التحميل، فبدأت من الأول";
                    continue;
                }
                if (code != 200 && code != 206) { fail("GitHub رد " + code); c.disconnect(); return; }
                if (code == 200 && got > 0) {
                    // The range was ignored, so the body starts at byte zero again: restart the file.
                    try { zip.delete(); } catch (Throwable ignored) {}
                    got = 0; total = -1;
                }
                if (total <= 0) {
                    long cl = c.getContentLength();
                    if (code == 206) {
                        String cr = c.getHeaderField("Content-Range");
                        if (cr != null && cr.indexOf('/') > 0) {
                            try { total = Long.parseLong(cr.substring(cr.indexOf('/') + 1).trim()); } catch (Throwable ignored) {}
                        }
                        if (total <= 0 && cl > 0) { total = got + cl; }
                    } else if (cl > 0) {
                        total = cl;
                    }
                }
                InputStream in = c.getInputStream();
                OutputStream out = new FileOutputStream(zip, got > 0);
                int lastPct = -1;
                try {
                    while ((n = in.read(buf)) >= 0) {
                        out.write(buf, 0, n);
                        got += n;
                        if (total > 0) {
                            int pct = (int) (got * 100 / total);
                            if (pct != lastPct && pct % 5 == 0) { lastPct = pct; progress(pct, "بنزّل"); }
                        }
                    }
                } finally {
                    try { out.close(); } catch (Throwable ignored) {}
                    try { in.close(); } catch (Throwable ignored) {}
                    c.disconnect();
                }
                if (total > 0 && got < total) { lastWhy = "التحميل وقف قبل الآخر"; continue; }
                done = true;
            } catch (java.net.SocketTimeoutException st) {
                lastWhy = got > 0
                    ? "التنزيل وقف " + (READ_TIMEOUT_MS / 1000) + " ثانية من غير أي بيانات (read timeout)"
                    : "الاتصال بـ GitHub عدّى وقته " + (CONNECT_TIMEOUT_MS / 1000) + " ثانية (connect timeout)";
                if (c != null) { try { c.disconnect(); } catch (Throwable ignored) {} }
            } catch (java.io.IOException io) {
                lastWhy = "شبكة: " + (io.getMessage() == null ? io.getClass().getSimpleName() : io.getMessage());
                if (c != null) { try { c.disconnect(); } catch (Throwable ignored) {} }
            }
        }
        if (!done) {
            fail("التحميل فشل بعد " + MAX_ATTEMPTS + " محاولات. آخر سبب: " + lastWhy
                + (got > 0 ? " (نزّل " + got + " بايت من " + (total > 0 ? String.valueOf(total) : "غير معروف") + ")" : ""));
            return;
        }

        /* The file about to be installed must be the one that was published. A mobile link stalls
           (see MAX_ATTEMPTS above), and a truncated 111 MB download would otherwise reach the
           installer looking like a normal update. */
        if (sha != null && sha.length() > 0) {
            progress(100, "بتأكد من بصمة الملف");
            /* named gotSha: `got` in this method is the downloaded byte count */
            String gotSha;
            try { gotSha = sha256Of(zip); }
            catch (Throwable t) { fail("مقدرتش أحسب بصمة الملف اللي نزل: " + t.getClass().getSimpleName()); return; }
            if (!gotSha.equalsIgnoreCase(sha.trim())) {
                fail("الملف اللي نزل مش مطابق للنسخة المنشورة (المتوقع " + sha.trim().substring(0, Math.min(12, sha.trim().length()))
                    + "... واللي نزل " + gotSha.substring(0, Math.min(12, gotSha.length())) + "...). مش هثبته، جرب تنزيل تاني.");
                return;
            }
        }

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
        /* كود مفهوم بدل جملة عربية: الصفحة كانت بتعتبر أي رسالة فيها «أحدث نسخة» نجاح، فكان
           الرفض والطمأنة نفس الجملة. ومعاه رقم النسخة اللي على الجهاز، عشان الرسالة تقول الرقم
           اللي أندرويد شايفه مش رقم الصفحة. */
        if (newVc == myVc) { fail("SAME_VERSION|" + myVc); return; }

        /* بوابة الفحص قبل التسطيب: نفس شهادة التوقيع، صفحة كاملة جوه الملف، ومفيش دالة كانت في
           الصفحة الشغالة واختفت. أي بند مش قادر يتأكد = رفض، مش قبول. (البند اللي طلبه الأب
           ٢٤ ديسمبر: التنزيل في الخلفية زي الأول، والفحص قبل المثبّت.) */
        com.builder.htmlapp.apk.ApkGate.Verdict gate;
        try { gate = gateVerdict(apk, newVc, myVc); }
        catch (Throwable t) {
            fail("الفحص نفسه وقع (" + t.getClass().getSimpleName() + ")، ومش هثبت نسخة من غير فحص.");
            return;
        }
        if (!gate.ok) {
            fail("الفحص رفض النسخة: " + gate.reason());
            return;
        }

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
