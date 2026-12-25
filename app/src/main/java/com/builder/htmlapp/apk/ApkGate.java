package com.builder.htmlapp.apk;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * بوابة فحص النسخة قبل التسطيب — القرار كله هنا، من غير أي حاجة من أندرويد.
 *
 * الخدمة بتنزّل في الخلفية زي الأول؛ اللي اتغيّر إن الملف بقى بيتفحص قبل ما يوصل للمثبّت، مش بعده:
 * نفس شهادة التوقيع، ونسخة أحدث، وصفحة كاملة جوه الـAPK، ومفيش دالة كانت في الصفحة الشغالة
 * واختفت في الجديدة. أي بند مش قادر يتأكد = رفض، والسبب بيتقال بالعربي.
 *
 * الملف ده ما بيعرفش أندرويد عن قصد: بيتستى في JVM على zip حقيقي، والقرار نفسه مش محتاج جهاز.
 */
public final class ApkGate {

    /** الصفحة اللي التطبيق بيرسمها. */
    public static final String PAGE = "assets/www/app.html";
    /** أقل حجم لصفحة Nova سليمة؛ الصفحة الحقيقية أكبر من ميجا. */
    public static final int MIN_PAGE_BYTES = 50 * 1024;

    private static final Pattern FN = Pattern.compile("function\\s+([A-Za-z_$][A-Za-z0-9_$]*)\\s*\\(");

    private ApkGate() { }

    /** نتيجة الفحص: قرار، أسبابه، وسطور التقرير اللي بتتعرض أو تتبعت. */
    public static final class Verdict {
        public final boolean ok;
        public final List<String> why;
        public final List<String> lines;

        Verdict(boolean ok, List<String> why, List<String> lines) {
            this.ok = ok;
            this.why = why;
            this.lines = lines;
        }

        /** الأسباب في سطر واحد، للرسالة اللي بتظهر لفتحي. */
        public String reason() { return join(why, " · "); }

        /** التقرير كامل، سطر في كل سطر. */
        public String report() {
            StringBuilder b = new StringBuilder("فحص النسخة قبل التسطيب\n");
            for (String l : lines) b.append(l).append('\n');
            b.append("النتيجة: ").append(ok ? "مطابقة" : "مرفوضة").append('\n');
            if (!why.isEmpty()) b.append("السبب: ").append(join(why, " · ")).append('\n');
            return b.toString();
        }
    }

    /**
     * القرار. [newSigners] و[curSigners] بصمات sha256 للشهادات، و[newPage]/[curPage] نص الصفحة
     * الجديدة واللي شغالة دلوقتي.
     */
    public static Verdict check(
            String newPackage, String curPackage,
            long newVersionCode, long curVersionCode,
            List<String> newSigners, List<String> curSigners,
            String newPage, String curPage) {

        List<String> why = new ArrayList<String>();
        List<String> lines = new ArrayList<String>();

        lines.add("الحزمة: " + safe(newPackage) + " — نسخة " + newVersionCode);
        lines.add("النسخة اللي عندك: " + curVersionCode);

        if (newPackage == null || newPackage.length() == 0) {
            why.add("الملف من غير اسم حزمة");
        } else if (curPackage != null && curPackage.length() > 0 && !newPackage.equals(curPackage)) {
            why.add("الملف بتاع حزمة تانية (" + newPackage + ")");
        }

        List<String> ns = newSigners == null ? new ArrayList<String>() : newSigners;
        List<String> cs = curSigners == null ? new ArrayList<String>() : curSigners;
        lines.add("التوقيع: " + (ns.isEmpty() ? "مفيش" : shortSha(ns.get(0))));
        if (ns.isEmpty()) {
            why.add("الملف من غير توقيع");
        } else if (cs.isEmpty()) {
            why.add("مقدرتش أقرا توقيع النسخة الشغالة");
        } else if (!cs.contains(ns.get(0))) {
            why.add("التوقيع مختلف عن النسخة اللي عندك");
        }

        if (newVersionCode <= 0) {
            why.add("مش عارف رقم نسخة الملف");
        } else if (curVersionCode <= 0) {
            why.add("مش عارف رقم النسخة اللي عندك");
        } else if (newVersionCode < curVersionCode) {
            why.add("النسخة الجديدة أقدم (" + newVersionCode + " أصغر من " + curVersionCode + ")");
        } else if (newVersionCode == curVersionCode) {
            why.add("نفس نسخة اللي عندك (" + curVersionCode + ") — مفيش حاجة جديدة تتسطّب");
        }

        if (newPage == null || newPage.length() < MIN_PAGE_BYTES) {
            why.add("مفيش صفحة كاملة جوه الملف — مش هثبت APK من غير ما أشوف اللي جواه");
            lines.add("الصفحة: مش موجودة");
        } else {
            lines.add("الصفحة: " + (newPage.length() / 1024) + " كيلو");
            if (newPage.indexOf("</html>") < 0) why.add("الصفحة ناقصة الآخر");
            if (curPage != null && curPage.length() > 0) {
                List<String> missing = missingFunctions(curPage, newPage);
                lines.add("دوال في الشغالة ومش في الجديدة: " + (missing.isEmpty() ? "مفيش" : join(missing, ", ")));
                if (!missing.isEmpty()) {
                    List<String> top = missing.size() > 5 ? missing.subList(0, 5) : missing;
                    why.add("دوال اختفت: " + join(top, ", ") + (missing.size() > 5 ? " وغيرها" : ""));
                }
            }
        }

        lines.add("الفحص الميكانيكي: " + (why.isEmpty() ? "مطابق" : "رفض"));
        return new Verdict(why.isEmpty(), why, lines);
    }

    /** رفض صريح بسبب واحد — للمسارات اللي مابتوصلش لـ[check] أصلًا (ملف مش مقروء، نسخة مش معروفة). */
    public static Verdict reject(String reason) {
        List<String> why = new ArrayList<String>();
        List<String> lines = new ArrayList<String>();
        why.add(reason);
        lines.add("الفحص الميكانيكي: رفض — " + reason);
        return new Verdict(false, why, lines);
    }

    /** أسماء الدوال اللي في [cur] ومش في [next]، مرتبة، ومن غير تكرار. */
    public static List<String> missingFunctions(String cur, String next) {
        Set<String> a = functions(cur);
        Set<String> b = functions(next);
        List<String> out = new ArrayList<String>();
        for (String f : a) if (!b.contains(f)) out.add(f);
        return out;
    }

    /** أسماء الدوال في صفحة، بترتيب أول ظهور. */
    public static Set<String> functions(String page) {
        Set<String> out = new LinkedHashSet<String>();
        if (page == null) return out;
        Matcher m = FN.matcher(page);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    /** صفحة الـAPK من الملف نفسه، أو null لو مفيش. قراءة بس، وحد أقصى عشان ملف غريب ما يعلّقش. */
    public static String pageOf(File apk) {
        ZipFile z = null;
        try {
            z = new ZipFile(apk);
            ZipEntry e = z.getEntry(PAGE);
            if (e == null) return null;
            if (e.getSize() > 64L * 1024L * 1024L) return null;
            InputStream in = z.getInputStream(e);
            try {
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) >= 0) bo.write(buf, 0, n);
                return new String(bo.toByteArray(), "UTF-8");
            } finally {
                in.close();
            }
        } catch (Throwable t) {
            return null;
        } finally {
            if (z != null) try { z.close(); } catch (Throwable ignored) { }
        }
    }

    private static String shortSha(String s) {
        return s.length() > 16 ? s.substring(0, 16) + "…" : s;
    }

    private static String safe(String s) { return s == null ? "؟" : s; }

    private static String join(List<String> xs, String sep) {
        StringBuilder b = new StringBuilder();
        for (String x : xs) {
            if (b.length() > 0) b.append(sep);
            b.append(x);
        }
        return b.toString();
    }
}
