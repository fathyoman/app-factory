package com.builder.htmlapp.share.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A spoken question has to end by itself: after 1.2 s of quiet, or at 20 s whatever happens. A
 * cough must not count as a question, and a noisy room must not keep the mic open.
 */
class EndPointerTest {

    private val block = 50L

    /** Feeds [ms] of blocks at a steady loudness, ending at [from]. Stops on an end decision. */
    private fun EndPointer.feed(from: Long, ms: Long, rms: Int): Pair<Long, EndPointer.Decision> {
        var t = from
        var d: EndPointer.Decision = EndPointer.Decision.Listening
        var left = ms
        while (left > 0) {
            t += block
            d = onBlock(t, rms, block)
            left -= block
            if (d is EndPointer.Decision.Ended) break
        }
        return t to d
    }

    @Test
    fun silence_alone_never_ends_the_question() {
        val p = EndPointer().apply { reset(0) }
        val (_, d) = p.feed(0, 5_000, rms = 30)
        assertTrue(d is EndPointer.Decision.Listening)
        assertEquals(0L, p.speechMs)
    }

    @Test
    fun a_question_ends_one_and_a_bit_seconds_after_the_last_word() {
        val p = EndPointer().apply { reset(0) }
        p.feed(0, 400, rms = 30) // the room is measured first
        val (t1, d1) = p.feed(400, 600, rms = 4_000)
        assertTrue("still talking", d1 is EndPointer.Decision.Listening)
        val (t2, d2) = p.feed(t1, 1_000, rms = 40)
        assertTrue("not quiet long enough yet", d2 is EndPointer.Decision.Listening)
        val (t3, d3) = p.feed(t2, 400, rms = 40)
        assertTrue(d3 is EndPointer.Decision.Ended)
        val e = d3 as EndPointer.Decision.Ended
        assertEquals(EndPointer.Reason.SILENCE, e.reason)
        assertTrue(e.speech)
        assertTrue("ended around 1.2 s of quiet, was ${t3 - t1}", t3 - t1 in 1_150L..1_400L)
    }

    @Test
    fun a_cough_is_not_a_question() {
        val p = EndPointer().apply { reset(0) }
        p.feed(0, 400, rms = 30)
        val (t1, _) = p.feed(400, 100, rms = 4_000)
        val (_, d) = p.feed(t1, 3_000, rms = 40)
        assertTrue("a 100 ms blip opened a recording", d is EndPointer.Decision.Listening)
    }

    @Test
    fun twenty_seconds_is_the_hard_stop_even_while_talking() {
        val p = EndPointer().apply { reset(0) }
        val (t, d) = p.feed(0, 20_500, rms = 5_000)
        assertTrue(d is EndPointer.Decision.Ended)
        val e = d as EndPointer.Decision.Ended
        assertEquals(EndPointer.Reason.CAP, e.reason)
        assertTrue(e.speech)
        assertTrue("cut at ${t}ms", t in 20_000L..20_250L)
    }

    @Test
    fun a_noisy_room_raises_the_threshold_so_the_noise_is_not_a_question() {
        val p = EndPointer().apply { reset(0) }
        // A room humming at 400: the floor follows it, so the hum is not a question.
        p.feed(0, 4_000, rms = 400)
        assertTrue("threshold stuck at ${p.threshold}", p.threshold > 400)
        assertEquals(0L, p.speechMs)
        // Then a real voice well above the floor still counts, and ends on quiet.
        val (t, _) = p.feed(4_000, 500, rms = 3_000)
        assertTrue(p.speechMs >= 200L)
        val (_, d) = p.feed(t, 1_400, rms = 400)
        assertTrue(d is EndPointer.Decision.Ended)
    }

    @Test
    fun the_threshold_stays_between_its_two_bounds() {
        val quiet = EndPointer().apply { reset(0) }
        quiet.feed(0, 1_000, rms = 30)
        assertEquals(220, quiet.threshold)
        val loud = EndPointer().apply { reset(0) }
        loud.feed(0, 1_000, rms = 20_000)
        assertEquals(700, loud.threshold)
    }

    @Test
    fun an_ended_pointer_stays_ended_with_the_reason_it_ended_for() {
        val p = EndPointer().apply { reset(0) }
        p.feed(0, 400, rms = 30)
        p.feed(400, 600, rms = 4_000)
        val (t, d1) = p.feed(1_000, 1_500, rms = 40)
        assertTrue(d1 is EndPointer.Decision.Ended)
        val d2 = p.onBlock(t + 100, 4_000, block)
        assertTrue(d2 is EndPointer.Decision.Ended)
        assertEquals(EndPointer.Reason.SILENCE, (d2 as EndPointer.Decision.Ended).reason)
    }
}
