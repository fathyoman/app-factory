package com.builder.htmlapp.share.core

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * The diagnostics report, as text, with no Android types in it so it can be unit tested off the
 * phone. The first phone test will fail in a way a screenshot can settle and a conversation
 * cannot, so every number here is one a human can read at a glance.
 */
data class ModelFileDiag(val name: String, val expectedBytes: Long, val foundBytes: Long) {
    val present: Boolean get() = foundBytes > 0L
    val complete: Boolean get() = expectedBytes > 0L && foundBytes == expectedBytes
    val mark: String get() = when {
        complete -> "✓"
        present -> "ناقص"
        else -> "مش موجود"
    }
}

/** Peak is max |sample| divided by 32767, so 1.0 means the samples are already at full scale. */
data class AudioDiag(val sampleRate: Int, val channels: Int, val samples: Int, val peak: Double) {
    val seconds: Double
        get() = if (sampleRate > 0 && channels > 0) samples.toDouble() / sampleRate / channels else 0.0

    val verdict: String
        get() = when {
            sampleRate <= 0 -> "مفيش صوت اتسجل"
            samples <= 0 -> "مفيش صوت اتسجل"
            peak < 0.001 -> "الصوت صفر تقريبًا: مسار الميكروفون ميت أو الصامت شغال"
            peak >= 0.999 -> "الذروة ١.٠: العينات متطبعة على أقصى حد، الموديل هيسمع ضوضاء مش كلام"
            peak < 0.02 -> "الصوت واطي جدًا: قرّب من الميك أو ارفع الصوت"
            else -> "طبيعي"
        }

    companion object {
        fun of(samples: ShortArray, sampleRate: Int, channels: Int): AudioDiag {
            var peak = 0
            for (s in samples) {
                val v = abs(s.toInt())
                if (v > peak) peak = v
            }
            return AudioDiag(sampleRate, channels, samples.size, peak / 32767.0)
        }
    }
}

object DiagReport {

    /** "4 من 5" style count, so a missing file shows as a number and not as silence. */
    fun presentCount(files: List<ModelFileDiag>): Int = files.count { it.complete }

    fun render(
        versionCode: Int,
        pathLabel: String,
        dir: String,
        files: List<ModelFileDiag>,
        audio: AudioDiag?,
        tokens: List<String>,
        rawText: String,
        note: String = ""
    ): String {
        val sb = StringBuilder()
        sb.appendLine("نوفا — تشخيص الصوت")
        sb.appendLine("versionCode: $versionCode")
        sb.appendLine("المسار: $pathLabel")
        sb.appendLine()
        sb.appendLine("— الموديل —")
        sb.appendLine("المجلد: $dir")
        sb.appendLine("الملفات: ${presentCount(files)} من ${files.size}")
        for (f in files) {
            sb.appendLine("  ${f.name}  ${f.foundBytes} / ${f.expectedBytes}  ${f.mark}")
        }
        sb.appendLine()
        sb.appendLine("— الصوت اللي وصل للمحرك —")
        if (audio == null) {
            sb.appendLine("لسه ماتسجلش صوت. دوس \"سجّل واختبر\".")
        } else {
            sb.appendLine("sample rate: ${audio.sampleRate}")
            sb.appendLine("channels: ${audio.channels}")
            sb.appendLine("samples: ${audio.samples}")
            sb.appendLine("duration: ${round2(audio.seconds)} ثانية")
            sb.appendLine("peak: ${round2(audio.peak)}")
            sb.appendLine("الحكم: ${audio.verdict}")
        }
        sb.appendLine()
        sb.appendLine("— النتيجة —")
        sb.appendLine("tokens: ${tokens.size}")
        sb.appendLine("raw: ${if (rawText.isBlank()) "(فاضي)" else rawText}")
        if (note.isNotBlank()) {
            sb.appendLine()
            sb.appendLine(note)
        }
        return sb.toString()
    }

    private fun round2(v: Double): String = ((v * 100).roundToLong() / 100.0).toString()
}
