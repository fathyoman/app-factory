package com.builder.htmlapp.apk;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * بوابة التسطيب على مستوى جافا.
 *
 * ليه الملف ده: `Android.installApk` كانت مكشوفة للصفحة من غير أي بوابة في جافا — أي صفحة
 * (أو أي سكربت جواها) تقدر تناديها وتركّب APK. البوابة القديمة كانت على مسار
 * `updateApkNative` → `ApkUpdateService` بس. دلوقتي القرار واحد ومكانه واحد: كل مسار تسطيب
 * بيمرّ من هنا، والحكم هو نفس `ApkGate.check` (نفس الحزمة، نفس شهادة التوقيع، نسخة أحدث،
 * صفحة كاملة، ومفيش دالة اختفت).
 *
 * القرار نفسه في ApkGate (من غير أندرويد وبيتست على الـJVM)؛ اللي هنا قراءة الملفات بس.
 */
public final class ApkInstallGate {

    private ApkInstallGate() { }

    /**
     * يقرا الملف والنسخة الشغالة ويطلع الحكم. أي حاجة مش قادرة تتقرأ = رفض، مش موافقة.
     * ملف مش موجود أو مش APK = رفض بالسبب.
     */
    public static ApkGate.Verdict verify(Context ctx, File apk) {
        PackageManager pm = ctx.getPackageManager();
        int flag = android.os.Build.VERSION.SDK_INT >= 28
            ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        PackageInfo mine;
        try {
            mine = pm.getPackageInfo(ctx.getPackageName(), flag);
        } catch (Throwable t) {
            return ApkGate.reject("مقدرتش أقرا نسختي الحالية — مش هثبت حاجة مش متأكد منها");
        }
        PackageInfo theirs = null;
        try {
            theirs = pm.getPackageArchiveInfo(apk.getAbsolutePath(), flag);
        } catch (Throwable t) {
            theirs = null;
        }
        if (theirs == null) {
            return ApkGate.reject("الملف مش APK سليم — مش هثبته");
        }
        long newVc = android.os.Build.VERSION.SDK_INT >= 28 ? theirs.getLongVersionCode() : theirs.versionCode;
        long myVc = android.os.Build.VERSION.SDK_INT >= 28 ? mine.getLongVersionCode() : mine.versionCode;
        String newPage = ApkGate.pageOf(apk);
        String curPage = ApkGate.pageOf(new File(ctx.getApplicationInfo().sourceDir));
        return ApkGate.check(
            theirs.packageName, ctx.getPackageName(),
            newVc, myVc,
            signers(theirs), signers(mine),
            newPage, curPage);
    }

    /** بصمات sha256 لكل شهادة توقيع في حزمة، أو قايمة فاضية لو مش قادر يقرا. */
    public static List<String> signers(PackageInfo info) {
        List<String> out = new ArrayList<String>();
        if (info == null) return out;
        try {
            android.content.pm.Signature[] arr;
            if (android.os.Build.VERSION.SDK_INT >= 28) {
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
}
