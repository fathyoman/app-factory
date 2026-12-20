package com.builder.htmlapp.engine.wake

import com.builder.htmlapp.engine.asr.NovaAsr

/**
 * The wake word's recogniser, and the one rule that keeps it cheap: the model only runs on audio the
 * segmenter already called speech.
 *
 * The ears are energy (WakeVad); this is the part that costs time and battery, and it is called once
 * per utterance, never on a stream. The recogniser itself is the app's existing on-device Arabic
 * model (Nawah-ASR-60M, pinned in AsrFiles) -- not a second model shipped for the wake word.
 *
 * [toShorts] lives here so the 16-bit conversion is stated once and tested: a byte-order mistake
 * would feed the model noise and sound like "it does not understand me".
 */
object WakeTranscriber {

    /** 16-bit little-endian PCM, the recorder's output, as the samples the model takes. */
    fun toShorts(pcm: ByteArray): ShortArray {
        val n = pcm.size / 2
        val out = ShortArray(n)
        for (i in 0 until n) {
            val lo = pcm[i * 2].toInt() and 0xFF
            val hi = pcm[i * 2 + 1].toInt()
            out[i] = ((hi shl 8) or lo).toShort()
        }
        return out
    }

    /**
     * One utterance to text, or "" when the model is not ready or heard nothing.
     *
     * Never throws: a failed transcription is a failed cycle, and the wake loop keeps listening.
     */
    fun transcribe(pcm: ByteArray, sampleRate: Int = WakeVad.SPEECH_RATE): String {
        if (pcm.isEmpty()) { return "" }
        if (!NovaAsr.ready()) { return "" }
        return try {
            val t = NovaAsr.transcribe(toShorts(pcm), sampleRate)
            t?.text?.trim() ?: ""
        } catch (e: Throwable) {
            ""
        }
    }
}
