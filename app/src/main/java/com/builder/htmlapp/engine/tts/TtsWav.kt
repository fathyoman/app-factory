package com.builder.htmlapp.engine.tts

/**
 * The WAV a voice test is allowed to accept, and the checks that refuse everything else.
 *
 * "The files exist" is not evidence that a model speaks. The order of the day is one accepted proof:
 * a real WAV at the rate the model declares, with samples in it that are not silence. This writes
 * that WAV and checks one, so a new model cannot be added with a passing test that only looked at a
 * file name and a size.
 */
object TtsWav {

    /** A canonical 44-byte PCM WAV header over [samples] at [sampleRate]. Mono, 16-bit. */
    fun wav(samples: ShortArray, sampleRate: Int): ByteArray {
        val dataBytes = samples.size * 2
        val out = ByteArray(44 + dataBytes)
        putAscii(out, 0, "RIFF")
        putInt(out, 4, 36 + dataBytes)
        putAscii(out, 8, "WAVE")
        putAscii(out, 12, "fmt ")
        putInt(out, 16, 16)
        putShort(out, 20, 1)                       // PCM
        putShort(out, 22, 1)                       // mono
        putInt(out, 24, sampleRate)
        putInt(out, 28, sampleRate * 2)            // byte rate: rate * channels * bytes per sample
        putShort(out, 32, 2)                       // block align
        putShort(out, 34, 16)                      // bits per sample
        putAscii(out, 36, "data")
        putInt(out, 40, dataBytes)
        var p = 44
        for (s in samples) {
            out[p] = (s.toInt() and 0xFF).toByte()
            out[p + 1] = ((s.toInt() shr 8) and 0xFF).toByte()
            p += 2
        }
        return out
    }

    /**
     * Empty when [bytes] is a WAV this app would play at [expectedRate]; otherwise the reason, in one
     * line, so a failing test says what is wrong instead of "not equal".
     */
    fun check(bytes: ByteArray, expectedRate: Int): String {
        if (bytes.size < 44) { return "أقصر من هيدر WAV (" + bytes.size + " بايت)" }
        if (ascii(bytes, 0, 4) != "RIFF") { return "مش RIFF" }
        if (ascii(bytes, 8, 4) != "WAVE") { return "مش WAVE" }
        if (ascii(bytes, 12, 4) != "fmt ") { return "مفيش fmt" }
        if (ascii(bytes, 36, 4) != "data") { return "مفيش data" }
        if (getShort(bytes, 20).toInt() != 1) { return "مش PCM" }
        if (getShort(bytes, 22).toInt() != 1) { return "مش mono" }
        val rate = getInt(bytes, 24)
        if (rate != expectedRate) { return "معدل العينة " + rate + " مش " + expectedRate }
        if (getShort(bytes, 34).toInt() != 16) { return "مش 16 بت" }
        val dataBytes = getInt(bytes, 40)
        if (dataBytes != bytes.size - 44) {
            return "حجم البيانات " + dataBytes + " مش " + (bytes.size - 44)
        }
        if (dataBytes < 2) { return "مفيش عيّنات" }
        var peak = 0
        var p = 44
        while (p + 1 < bytes.size) {
            val v = (getShort(bytes, p)).toInt()
            val a = if (v < 0) -v else v
            if (a > peak) { peak = a }
            p += 2
        }
        if (peak == 0) { return "صمت: كل العيّنات صفر" }
        return ""
    }

    /** The peak sample value, for a test that wants to say how loud the result was. */
    fun peak(bytes: ByteArray): Int {
        var peak = 0
        var p = 44
        while (p + 1 < bytes.size) {
            val v = getShort(bytes, p).toInt()
            val a = if (v < 0) -v else v
            if (a > peak) { peak = a }
            p += 2
        }
        return peak
    }

    private fun putAscii(b: ByteArray, at: Int, s: String) {
        for (i in s.indices) { b[at + i] = s[i].code.toByte() }
    }

    private fun putInt(b: ByteArray, at: Int, v: Int) {
        b[at] = (v and 0xFF).toByte()
        b[at + 1] = ((v shr 8) and 0xFF).toByte()
        b[at + 2] = ((v shr 16) and 0xFF).toByte()
        b[at + 3] = ((v shr 24) and 0xFF).toByte()
    }

    private fun putShort(b: ByteArray, at: Int, v: Int) {
        b[at] = (v and 0xFF).toByte()
        b[at + 1] = ((v shr 8) and 0xFF).toByte()
    }

    private fun getInt(b: ByteArray, at: Int): Int =
        (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8) or
            ((b[at + 2].toInt() and 0xFF) shl 16) or ((b[at + 3].toInt() and 0xFF) shl 24)

    private fun getShort(b: ByteArray, at: Int): Short =
        (((b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8)) and 0xFFFF).toShort()

    private fun ascii(b: ByteArray, at: Int, n: Int): String {
        val sb = StringBuilder(n)
        for (i in 0 until n) { sb.append(b[at + i].toInt().toChar()) }
        return sb.toString()
    }
}
