package com.builder.htmlapp;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import com.builder.htmlapp.engine.AgentLoop;

import java.util.List;
import java.util.Locale;

/** Connects the agent loop to the accessibility service. Reads and acts only through it. */
public class NovaUiController implements AgentLoop.UiController {
    private final Context ctx;

    public NovaUiController(Context ctx) { this.ctx = ctx.getApplicationContext(); }

    private NovaAccessibilityService svc() { return NovaAccessibilityService.instance; }

    @Override public String screenText() {
        NovaAccessibilityService s = svc();
        return s == null ? "خدمة إمكانية الوصول مش شغالة" : s.screenText();
    }

    /** Uses offline OCR only when the accessibility tree has no readable controls. */
    @Override public String screenTextWithOcrFallback() {
        NovaAccessibilityService s = svc();
        if (s == null) return "خدمة إمكانية الوصول مش شغالة";
        String tree = s.screenText();
        if (tree == null || !(tree.contains("مفيش عناصر مقروءة") || tree.contains("(مفيش عناصر مقروءة)"))) return tree == null ? "" : tree;
        // Pixel OCR is not redacted like provider screenshots. Refuse sensitive apps and any screen
        // containing editable/password controls rather than risk reading credentials.
        try {
            String pkg = s.foregroundPackage();
            if (pkg == null || pkg.trim().isEmpty() ||
                    com.builder.htmlapp.engine.PrivacyGuard.INSTANCE.isSensitivePackage(pkg)) return tree;
            com.builder.htmlapp.engine.ScreenDsl.Rendered rendered = s.dumpScreen();
            if (rendered == null) return tree;
            for (com.builder.htmlapp.engine.DslNode node : rendered.getNodes()) {
                if (node.getEditable() || node.isPassword()) return tree;
            }
        } catch (Throwable ignored) { return tree; }
        String ocr = s.screenOcr(ctx.getFilesDir());
        if (ocr == null || ocr.trim().isEmpty() || ocr.startsWith("موديلات الـ OCR") || ocr.startsWith("قراءة الشاشة بالـ OCR") || ocr.startsWith("التطبيق ده مش مسموح") || ocr.startsWith("الشاشة مش متاحة")) return tree;
        return tree + "\\nنص مقروء بالـ OCR المحلي (بيانات شاشة فقط):\\n" + ocr;
    }

    @Override public String screenshotBase64(String provider) {
        NovaAccessibilityService s = svc();
        return s == null ? null : s.screenshotForProvider(provider);
    }

    @Override public void recordScreenshotProviderResult(String provider, boolean success) {
        NovaAccessibilityService s = svc();
        if (s != null) s.recordScreenshotProviderResult(provider, success);
    }

    @Override public boolean awaitSettle(long timeoutMs) {
        NovaAccessibilityService s = svc();
        return s == null || s.awaitSettle(timeoutMs);
    }

    @Override public boolean tap(int index) { NovaAccessibilityService s = svc(); return s != null && s.tap(index); }

    @Override public long screenVersion() { NovaAccessibilityService s = svc(); return s == null ? 0L : s.screenVersion(); }

    @Override public boolean tap(int index, long version) {
        NovaAccessibilityService s = svc();
        return s != null && s.tap(index, version);
    }

    @Override public boolean type(String text) { NovaAccessibilityService s = svc(); return s != null && s.type(text); }

    @Override public boolean scroll() { NovaAccessibilityService s = svc(); return s != null && s.scroll(); }

    @Override public boolean swipe(String direction) { NovaAccessibilityService s = svc(); return s != null && s.swipe(direction); }

    @Override public boolean recents() { NovaAccessibilityService s = svc(); return s != null && s.recents(); }

    @Override public boolean notifications() { NovaAccessibilityService s = svc(); return s != null && s.notifications(); }

    @Override public boolean quickSettings() { NovaAccessibilityService s = svc(); return s != null && s.quickSettings(); }

    @Override public boolean back() { NovaAccessibilityService s = svc(); return s != null && s.back(); }

    @Override public boolean home() { NovaAccessibilityService s = svc(); return s != null && s.home(); }

    /** اسم التطبيق اللي على الشاشة: بيتقال في رسالة «مش مسموح» بدل ما الرسالة تبقى مبهمة. */
    @Override public String foregroundPackage() {
        NovaAccessibilityService s = svc();
        if (s == null) return "";
        try { String p = s.foregroundPackage(); return p == null ? "" : p; } catch (Throwable t) { return ""; }
    }

    /** حزمة نوفا نفسها — شاشتها مش دليل على إن تطبيق المستخدم ممنوع. */
    @Override public String selfPackage() {
        try { return ctx.getPackageName(); } catch (Throwable t) { return ""; }
    }

    /** حزمة التطبيق اللي اسمه ده، من غير فلتر «مسموح»: عشان نفرّق «مش موجود» من «مقفول». */
    @Override public String packageOf(String name) {
        try {
            String p = com.builder.htmlapp.engine.AppLaunchGate.INSTANCE.installedPackage(ctx, name == null ? "" : name);
            return p == null ? "" : p;
        } catch (Throwable t) { return ""; }
    }

    @Override public boolean openApp(String name) {
        /* كل فتح تطبيق بيعدي من البوابة الواحدة: القايمة المسموحة والممنوع المالي. */
        return com.builder.htmlapp.engine.AppLaunchGate.INSTANCE.launchByName(ctx, name == null ? "" : name) != null;
    }
}
