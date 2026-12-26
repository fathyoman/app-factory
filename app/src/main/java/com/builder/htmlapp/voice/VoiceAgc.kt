package com.builder.htmlapp.voice

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Levelling the utterance before the recogniser sees it.
 *
 * A phone held at arm's length, or lying on a table, gives the mic a quiet recording: the same
 * sentence that transcribes cleanly at 20 cm comes back as half a word from a metre away. The
 * recogniser is fed 16-bit samples and has no gain stage of its own, so the fix belongs here:
 * remove the DC offset some mics carry, and lift a quiet utterance toward [TARGET_RMS] without
 * ever clipping it.
 *
 * Pure Kotlin and no Android, so the numbers are tested on the JVM ([VoiceAgcTest]).
 */
object VoiceAgc {

    /** Roughly a tenth of full scale: loud enough to read, with room for the peaks of a shout. */
    const val TARGET_RMS = 3000.0

    /** At most about 18 dB. Beyond that the noise comes up with the voice and the read gets worse. */
    const val MAX_GAIN = 8.0

    /** Below this the utterance is room tone, not speech: boosting it only invents a sentence. */
    const val SILENCE_RMS = 60.0

    private const val PEAK_CEILING = 30000.0

    fun normalize(samples: ShortArray): ShortArray {
        if (samples.size < 2) return samples
        var sum = 0.0
        for (s in samples) sum += s
        val dc = sum / samples.size
        var acc = 0.0
        var peak = 0.0
        for (s in samples) {
            val v = s - dc
            acc += v * v
            if (abs(v) > peak) peak = abs(v)
        }
        val rms = sqrt(acc / samples.size)
        if (rms < SILENCE_RMS) return samples
        var gain = TARGET_RMS / rms
        if (gain > MAX_GAIN) gain = MAX_GAIN
        if (peak > 0) {
            val cap = PEAK_CEILING / peak
            if (gain > cap) gain = cap
        }
        if (gain <= 1.02 && abs(dc) < 1.0) return samples
        val out = ShortArray(samples.size)
        for (i in samples.indices) {
            val v = (samples[i] - dc) * gain
            out[i] = when {
                v > 32767.0 -> 32767
                v < -32768.0 -> -32768
                else -> v.toInt().toShort()
            }
        }
        return out
    }
}
