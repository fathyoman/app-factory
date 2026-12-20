package com.builder.htmlapp;

/**
 * نسبة سرعة توليد الصوت: ثواني الصوت اللي طلعت ÷ الثواني اللي التوليد خدها.
 *
 * <p>ليه ده مهم: لو النسبة أقل من 1، التوليد أبطأ من الزمن الحقيقي — يعني كل جملة بتتولد في وقت
 * أطول من مدتها، والانتظار قبل ما تسمع بيزيد. ولو أكبر من 1، التوليد أسرع من التشغيل، والانتظار
 * مجرد وقت البداية. الرقم ده كان ناقص، فالكلام عن «بطء المكتبة» كان استنتاج مش قياس.
 *
 * <p>مفيش أنواع أندرويد هنا: بيتّست على JVM.
 */
public final class SpeedFactor {

    private SpeedFactor() { }

    /** ثواني الصوت من عدد العيّنات ومعدل العينة. */
    public static double audioSeconds(long samples, int rateHz) {
        long rate = rateHz > 0 ? rateHz : 24000;
        return samples / (double) rate;
    }

    /** النسبة. أقل من 1 = أبطأ من الزمن الحقيقي. صفر لما الزمن مش معروف. */
    public static double ratio(long samples, int rateHz, long wallMs) {
        if (wallMs <= 0 || samples <= 0) { return 0; }
        return audioSeconds(samples, rateHz) / (wallMs / 1000.0);
    }

    /** سطر واحد يتقال في الشاشة والسجل: مدة الصوت، الزمن، والنسبة. */
    public static String line(long samples, int rateHz, long wallMs) {
        double audio = audioSeconds(samples, rateHz);
        double r = ratio(samples, rateHz, wallMs);
        String verdict = r <= 0 ? "النسبة مش معروفة"
                : (r < 1 ? "أبطأ من الزمن الحقيقي" : "أسرع من الزمن الحقيقي");
        return String.format(java.util.Locale.US, "%.1f ث صوت في %.1f ث (%.2f× — %s)",
                audio, wallMs / 1000.0, r, verdict);
    }
}
