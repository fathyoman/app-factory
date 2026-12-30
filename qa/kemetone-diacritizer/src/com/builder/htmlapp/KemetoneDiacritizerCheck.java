/* Desktop checks for the diacritizer.
 *
 * The rule the class has to keep: speech comes out whatever happens. So the first checks are the
 * fallback — no model, empty text, a null — and they must still return marked text, never throw.
 *
 * The model itself is not in the repo (2.5 MB, downloaded at runtime). When KEMETONE_DIAC_DIR
 * points at an app files dir that already holds tts/kemetone/diac/rawi_v2.int8.onnx and
 * rawi_v2.vocab.json, the coverage and the time are measured instead of asserted from a comment;
 * without it the run says SKIP and still passes.
 */
package com.builder.htmlapp;

import java.io.File;

public final class KemetoneDiacritizerCheck {

    private static int failures = 0;
    private static final String HARAKAT = "\u064B\u064C\u064D\u064E\u064F\u0650\u0651\u0652";

    private static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS: " : "FAIL: ") + what);
        if (!ok) { failures++; }
    }

    private static int marked(String text) {
        int n = 0;
        for (String w : text.split("\\s+")) {
            for (int i = 0; i < w.length(); i++) {
                if (HARAKAT.indexOf(w.charAt(i)) >= 0) { n++; break; }
            }
        }
        return n;
    }

    private static int words(String text) { return text.trim().split("\\s+").length; }

    public static void main(String[] args) {
        String shortText = "أهلا يا فتحي، أنا نوفا، الصوت المصري شغال.";
        String longText = "بيان رد وقال إن تحسين كمتون مش شغله، ومش هيعمله غير لو إنت قلتله بنفسك. "
                + "فأنا بدأت فيه بنفسي من غير ما أستنى. لو عايزه هو اللي يعمله، قوللي وأنا أوقف. "
                + "وعايز كمان أعرف إيه اللي ناقص في الصوت علشان أقدر أقولك رأيي بصراحة.";

        /* ---- الحد الأدنى: التشكيل القديم بيكمّل ---- */
        String fallback = KemetoneArabicTashkeel.applyEgyptian(shortText);
        check(marked(fallback) > 0, "المشكّل القديم بيحط حركات: " + marked(fallback) + " كلمة من " + words(shortText));
        check(KemetoneDiacritizer.diacritize(shortText) != null, "المشكّل بيرجع نص ومش بيرمي");
        check("".equals(KemetoneDiacritizer.diacritize("")), "النص الفاضي بيرجع فاضي");
        check(KemetoneDiacritizer.bare("مُحَمَّدٌ") .equals("محمد"), "الحروف العريانة: شيل الحركات والهمزة المستقلة");

        String dir = System.getenv("KEMETONE_DIAC_DIR");
        File model = dir == null ? null : new File(new File(new File(new File(dir, "tts"), "kemetone"), "diac"),
                "rawi_v2.int8.onnx");
        if (model == null || !model.isFile()) {
            System.out.println("SKIP: مفيش موديل على القرص (KEMETONE_DIAC_DIR) — التغطية والزمن مش مقاسين");
            if (failures > 0) { System.out.println("FAILURES: " + failures); System.exit(1); }
            System.out.println("ALL OK");
            return;
        }

        KemetoneDiacritizer.warm(new File(dir));
        for (int i = 0; i < 200 && !KemetoneDiacritizer.ready(); i++) {
            try { Thread.sleep(25); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
        check(KemetoneDiacritizer.ready(), "الموديل اتفتح: " + KemetoneDiacritizer.lastError());
        if (!KemetoneDiacritizer.ready()) { System.out.println("FAILURES: " + failures); System.exit(1); }

        String out = KemetoneDiacritizer.diacritize(longText);
        int cov = marked(out);
        check(cov >= words(longText) - 2, "التغطية على النص الطويل: " + cov + "/" + words(longText));

        long t0 = System.nanoTime();
        for (int i = 0; i < 5; i++) { KemetoneDiacritizer.diacritize(longText); }
        long longMs = (System.nanoTime() - t0) / 5_000_000L;
        t0 = System.nanoTime();
        for (int i = 0; i < 20; i++) { KemetoneDiacritizer.diacritize(shortText); }
        long shortMs = (System.nanoTime() - t0) / 20_000_000L;
        System.out.println("TIME: طويل " + longMs + " مللي · قصير " + shortMs + " مللي");
        check(longMs < 500, "زمن النص الطويل أقل من نص ثانية: " + longMs + " مللي");

        if (failures > 0) { System.out.println("FAILURES: " + failures); System.exit(1); }
        System.out.println("ALL OK");
    }
}
