package com.builder.htmlapp.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The gain stage in front of the recogniser. A quiet sentence is the one that comes back as half a
 * word, so what matters is that it gets lifted, that a loud one is left alone, and that room tone is
 * not lifted into a sentence of its own.
 */
class VoiceAgcTest {

    private fun tone(peak: Short, n: Int = 16000, dc: Int = 0): ShortArray =
        ShortArray(n) { i -> (peak * sin(2 * PI * 220.0 * i / 16000.0) + dc).toInt().toShort() }

    private fun rms(s: ShortArray): Double {
        var acc = 0.0
        for (v in s) acc += v.toDouble() * v
        return sqrt(acc / s.size)
    }

    @Test
    fun aQuietSentenceIsLifted() {
        val quiet = tone(300)
        val out = VoiceAgc.normalize(quiet)
        assertTrue("a quiet utterance has to come up", rms(out) > rms(quiet) * 2)
        assertTrue("and stop at the target, not overshoot it", rms(out) <= VoiceAgc.TARGET_RMS * 1.2)
    }

    @Test
    fun aLoudSentenceIsLeftAlone() {
        val loud = tone(12000)
        val out = VoiceAgc.normalize(loud)
        assertEquals(rms(loud), rms(out), 1.0)
    }

    @Test
    fun roomToneIsNotInventedIntoSpeech() {
        val silence = tone(10)
        val out = VoiceAgc.normalize(silence)
        assertEquals("room tone must not be amplified into a sentence", rms(silence), rms(out), 0.001)
    }

    @Test
    fun theGainNeverClips() {
        val quietButSpiky = ShortArray(8000) { i -> if (i % 400 == 0) 20000 else 200 }
        val out = VoiceAgc.normalize(quietButSpiky)
        var peak = 0
        for (v in out) if (Math.abs(v.toInt()) > peak) peak = Math.abs(v.toInt())
        assertTrue("clipping would distort the very word we are trying to hear", peak <= 30000)
    }

    @Test
    fun aDcOffsetIsRemoved() {
        val withOffset = tone(2000, dc = 8000)
        val out = VoiceAgc.normalize(withOffset)
        var sum = 0.0
        for (v in out) sum += v
        assertTrue("a DC offset eats headroom and biases the features", Math.abs(sum / out.size) < 50)
    }
}
