package com.builder.htmlapp.audio

import java.util.Locale

/**
 * The arithmetic of the audio self-test, kept away from Android so it can be tested on a desktop JVM.
 *
 * The test plays one known sentence and compares two numbers that should be equal: the frames that
 * were written to the track, and the frames the track says it played before it was stopped. The
 * difference is the part of the sentence that never reached the speaker - the "it cuts at the end"
 * complaint, as a number instead of an impression.
 *
 * The phone's own head position is the only source for the second number, and on some devices it
 * reads zero forever. When it does, the line says so instead of printing a number that would be
 * wrong.
 */
object AudioProbeMath {

    /** Frames written but never played. Never negative: a track cannot play more than it was given. */
    @JvmStatic
    fun missing(written: Long, played: Long): Long = if (written <= played) 0L else written - played

    /** How long a number of frames lasts at a sample rate. */
    @JvmStatic
    fun seconds(frames: Long, rateHz: Int): Double =
        if (rateHz <= 0 || frames <= 0) 0.0 else frames.toDouble() / rateHz.toDouble()

    /** False when the track never reported a position, so the missing count cannot be trusted. */
    @JvmStatic
    fun reliable(played: Long): Boolean = played > 0L

    private fun sec(frames: Long, rateHz: Int): String =
        String.format(Locale.US, "%.2f", seconds(frames, rateHz))

    /** One Arabic line for the diagnostics panel, and the same line in the log. */
    @JvmStatic
    fun line(written: Long, played: Long, rateHz: Int): String {
        if (written <= 0L) return "الفحص مالوش صوت: مفيش فريمات اتكتبت أصلًا."
        if (!reliable(played)) {
            return "الجهاز مابيدي رقم تشغيل موثوق (قرا 0 فريم من $written)، فمش هطبع رقم مش مظبوط. طول الصوت المكتوب ${sec(written, rateHz)} ثانية."
        }
        val miss = missing(written, played)
        val head = "اتكتب $written فريم، اتسمع $played، الناقص $miss، الزمن ${sec(written, rateHz)} ثانية"
        return if (miss == 0L) head else "$head (الناقص ${sec(miss, rateHz)} ثانية من غير ما تتسمع)"
    }

    /** The same result as JSON, for the page and the log. */
    @JvmStatic
    fun json(written: Long, played: Long, rateHz: Int): String {
        val miss = missing(written, played)
        val ok = written > 0L && reliable(played) && miss == 0L
        return "{\"ok\":" + ok +
            ",\"written\":" + written +
            ",\"played\":" + played +
            ",\"missing\":" + miss +
            ",\"missingSeconds\":" + String.format(Locale.US, "%.3f", seconds(miss, rateHz)) +
            ",\"seconds\":" + String.format(Locale.US, "%.3f", seconds(written, rateHz)) +
            ",\"rate\":" + rateHz +
            ",\"reliable\":" + reliable(played) +
            ",\"line\":\"" + line(written, played, rateHz).replace("\\", "").replace("\"", "") + "\"}"
    }
}
