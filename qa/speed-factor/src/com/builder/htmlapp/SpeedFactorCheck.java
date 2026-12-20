/* Desktop checks for native-tts/SpeedFactor.java.
 *
 * The number Nova was missing: how long the audio is against how long it took to generate. Under 1
 * means generation is slower than real time, which is the only case where a bigger buffer or
 * chunking helps. These checks hold the arithmetic to that meaning.
 */
package com.builder.htmlapp;

public final class SpeedFactorCheck {
    private static int failures = 0;
    private static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS: " : "FAIL: ") + what);
        if (!ok) { failures++; }
    }
    public static void main(String[] a) {
        /* 48000 samples at 24 kHz = 2 seconds of audio; generated in 4000 ms = 0.5x. */
        double r = SpeedFactor.ratio(48000, 24000, 4000);
        check(Math.abs(r - 0.5) < 1e-6, "نص الصوت في ضعف الزمن = 0.5× (طلع " + r + ")");
        check(SpeedFactor.line(48000, 24000, 4000).contains("أبطأ من الزمن الحقيقي"), "السطر بيقول أبطأ لما النسبة أقل من 1");

        double fast = SpeedFactor.ratio(48000, 24000, 1000);
        check(Math.abs(fast - 2.0) < 1e-6, "ضعف الصوت في ثانية = 2× (طلع " + fast + ")");
        check(SpeedFactor.line(48000, 24000, 1000).contains("أسرع من الزمن الحقيقي"), "السطر بيقول أسرع لما النسبة أكبر من 1");

        check(SpeedFactor.ratio(0, 24000, 1000) == 0, "من غير عيّنات النسبة صفر مش قسمة على صفر");
        check(SpeedFactor.ratio(24000, 24000, 0) == 0, "من غير زمن النسبة صفر");
        check(SpeedFactor.line(24000, 24000, 0).contains("مش معروفة"), "الزمن المجهول بيتقال مش بيتخمّن");
        check(Math.abs(SpeedFactor.ratio(24000, 0, 1000) - 1.0) < 1e-6, "معدل صفر بيرجع لمعدل 24k");

        System.out.println(failures == 0 ? "ALL OK" : "FAILURES: " + failures);
        if (failures != 0) { System.exit(1); }
    }
}
