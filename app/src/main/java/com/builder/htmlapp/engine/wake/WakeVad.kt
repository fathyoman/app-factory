package com.builder.htmlapp.engine.wake

import java.io.ByteArrayOutputStream

/**
 * When a recording has speech in it, and when the utterance is over.
 *
 * The microphone half of the wake word is I/O and cannot be tested here; the decisions are not I/O
 * and are: is this frame speech, has speech started, has the silence lasted long enough to call the
 * utterance finished, and has it run past the cap. Those live in [Segmenter], which takes 16-bit
 * little-endian PCM a chunk at a time and answers [Step.Wait] or [Step.Done].
 *
 * The thresholds are energy, not a model: they are a gate in front of a recogniser, and they are
 * deliberately forgiving. A quiet room gives an rms well under [SILENCE]; speech a few inches from
 * the phone is over [SPEECH]. A room loud enough to pass both is a room where the recogniser would
 * have been given noise anyway.
 */
object WakeVad {

    /** The rate the recorder, the segmenter and the recogniser all use. */
    const val SPEECH_RATE = 16000

    /** rms above this is speech. */
    const val SPEECH = 900

    /** rms below this counts towards the end of the utterance. */
    const val SILENCE = 400

    /** How long the quiet has to last before the utterance is finished. */
    const val TAIL_MS = 900

    /** How long one utterance may run, so a fan or a TV cannot hold the microphone forever. */
    const val MAX_MS = 8000

    /** How long to wait for speech before giving the cycle back with nothing. */
    const val START_MS = 4000

    /** What one chunk did. */
    sealed class Step {
        object Wait : Step()
        class Done(val pcm: ByteArray) : Step()
    }

    /** Integer rms of a slice of 16-bit little-endian PCM. */
    fun rms(pcm: ByteArray, from: Int, to: Int): Int {
        var sum = 0.0
        var n = 0
        var i = from
        while (i + 1 < to) {
            val v = ((pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 0xFF)).toShort().toInt()
            sum += v.toDouble() * v.toDouble()
            n++
            i += 2
        }
        if (n == 0) return 0
        return Math.sqrt(sum / n).toInt()
    }

    /**
     * A segmenter at [sampleRate] with the defaults above, for the Java caller.
     *
     * Kotlin default arguments do not exist for Java, and the recorder that needs them is Java: this
     * is the one place the defaults are named, so a change here changes the phone too.
     */
    fun segmenter(sampleRate: Int): Segmenter = Segmenter(sampleRate)

    /**
     * One recording, fed chunk by chunk.
     *
     * @param sampleRate 16000 on the phone; a parameter so the tests can use small numbers.
     */
    class Segmenter(
        private val sampleRate: Int = 16000,
        private val speech: Int = SPEECH,
        private val silence: Int = SILENCE,
        private val tailMs: Int = TAIL_MS,
        private val maxMs: Int = MAX_MS,
        private val startMs: Int = START_MS
    ) {
        private val out = ByteArrayOutputStream()
        private var heard = false
        private var quietMs = 0
        private var totalMs = 0

        /** True once any chunk has been loud enough to be speech. */
        fun heardSpeech(): Boolean = heard

        /** True when the wait for speech ran out with nothing said. */
        fun timedOut(): Boolean = !heard && totalMs >= startMs

        fun feed(chunk: ByteArray): Step {
            if (chunk.isEmpty()) return Step.Wait
            val ms = (chunk.size / 2) * 1000 / sampleRate
            totalMs += ms
            val level = rms(chunk, 0, chunk.size)
            if (level >= speech) {
                heard = true
                quietMs = 0
                out.write(chunk)
            } else if (heard) {
                /* After speech the quiet is kept: a clipped final consonant sounds like another word. */
                out.write(chunk)
                if (level < silence) quietMs += ms else quietMs = 0
                if (quietMs >= tailMs) return Step.Done(out.toByteArray())
            }
            if (heard && totalMs >= maxMs) return Step.Done(out.toByteArray())
            return Step.Wait
        }

        /** What was recorded so far, for a caller that stops early. */
        fun recorded(): ByteArray = out.toByteArray()
    }
}
