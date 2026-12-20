package com.builder.htmlapp.engine.wake

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The gate in front of the recogniser: silence is not an utterance, speech followed by quiet is one,
 * and a noise that never stops is cut at the cap instead of holding the microphone.
 *
 * The frames are built here from a level, so the test says what it means: 2000 is speech, 100 is a
 * quiet room.
 */
class WakeVadTest {

    private val rate = 16000

    /** One frame at the given level, 16-bit little-endian. */
    private fun frame(level: Int, ms: Int = 40): ByteArray {
        val samples = rate * ms / 1000
        val b = ByteArray(samples * 2)
        for (i in 0 until samples) {
            val v = if (i % 2 == 0) level else -level
            b[i * 2] = (v and 0xFF).toByte()
            b[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        return b
    }

    @Test
    fun rms_reads_the_level_of_the_samples() {
        val f = frame(2000)
        val l = WakeVad.rms(f, 0, f.size)
        assertTrue("a square wave at 2000 has rms 2000, got $l", l in 1900..2100)
        assertEquals(0, WakeVad.rms(ByteArray(0), 0, 0))
    }

    @Test
    fun a_quiet_room_never_produces_an_utterance() {
        val s = WakeVad.Segmenter(rate)
        var step: WakeVad.Step = WakeVad.Step.Wait
        /* 4.8 s of quiet: past the 4 s wait for speech to start. */
        repeat(120) { step = s.feed(frame(100)) }
        assertTrue(step is WakeVad.Step.Wait)
        assertFalse("nothing was said, so nothing was heard", s.heardSpeech())
        assertTrue("and the wait for speech ran out", s.timedOut())
    }

    @Test
    fun speech_then_a_second_of_quiet_is_one_utterance() {
        val s = WakeVad.Segmenter(rate)
        s.feed(frame(2000, 200))
        var done: WakeVad.Step.Done? = null
        for (i in 0 until 30) {
            val step = s.feed(frame(100))
            if (step is WakeVad.Step.Done) { done = step; break }
        }
        assertTrue("900 ms of quiet must end the utterance", done != null)
        assertTrue("and it must carry the speech that was heard", done!!.pcm.size >= rate * 200 / 1000 * 2)
    }

    @Test
    fun a_noise_that_never_stops_is_cut_at_the_cap() {
        val s = WakeVad.Segmenter(rate, maxMs = 1000)
        var done: WakeVad.Step.Done? = null
        for (i in 0 until 40) {
            val step = s.feed(frame(3000))
            if (step is WakeVad.Step.Done) { done = step; break }
        }
        assertTrue("the cap must end it, or the microphone is held forever", done != null)
        val ms = done!!.pcm.size / 2 * 1000 / rate
        assertTrue("cut near the cap, not after 40 frames: $ms ms", ms in 900..1100)
    }

    @Test
    fun an_empty_chunk_is_ignored() {
        val s = WakeVad.Segmenter(rate)
        assertTrue(s.feed(ByteArray(0)) is WakeVad.Step.Wait)
        assertFalse(s.heardSpeech())
    }
}
