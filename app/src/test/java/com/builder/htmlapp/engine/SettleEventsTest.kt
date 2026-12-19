package com.builder.htmlapp.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A press waits for the screen to stop changing, and the system is the one that says when it did.
 * Timed on a bench clock: a still screen costs the first window, a loading screen costs the load,
 * and a screen that never stops is given up on at the ceiling.
 */
class SettleEventsTest {

    /** A bench with a scripted event timeline: an event at each of [events] ms. */
    private class Bench(
        private val events: List<Long>,
        private val screens: List<String>,
        startAt: Long = 0L
    ) {
        var t = startAt
        var reads = 0
        fun now(): Long = t
        fun sleep(ms: Long) { t += ms }
        fun lastEvent(): Long {
            var at = 0L
            for (e in events) if (e <= t) at = e
            return at
        }
        fun sample(): String {
            val s = screens[if (reads < screens.size) reads else screens.size - 1]
            reads++
            return s
        }
        fun await(): Boolean = Settle.awaitAfterEvents(
            { sample() }, { now() }, { sleep(it) }, { lastEvent() }
        )
    }

    @Test
    fun a_screen_that_is_still_costs_the_first_window_not_the_ceiling() {
        val b = Bench(events = emptyList(), screens = listOf("A", "A"))
        assertTrue(b.await())
        assertTrue("waited ${b.t}ms, should be about ${Settle.FIRST_MS}", b.t in Settle.FIRST_MS..(Settle.FIRST_MS + Settle.POLL_MS))
        assertTrue("read the tree ${b.reads} times while nothing moved", b.reads <= 2)
    }

    @Test
    fun a_screen_that_loads_for_a_second_is_waited_out() {
        // The load runs to 1000 ms, then the screen is still.
        val events = (0L..1_000L step 50L).toList()
        val b = Bench(events = events, screens = listOf("A", "B", "C", "C"))
        assertTrue(b.await())
        assertTrue("ended at ${b.t}ms, before the last event plus the quiet window", b.t >= 1_000L + Settle.QUIET_MS)
        assertTrue("ended at ${b.t}ms, far past the quiet window", b.t <= 1_000L + Settle.QUIET_MS + Settle.POLL_MS * 4)
    }

    @Test
    fun a_screen_that_was_already_still_before_the_press_does_not_pay_the_first_window() {
        // The last event was a second ago: the screen has had its time to start moving.
        val b = Bench(events = listOf(0L), screens = listOf("A", "A"), startAt = 1_000L)
        assertTrue(b.await())
        assertTrue("waited ${b.t - 1_000L}ms on a screen that was already still", b.t - 1_000L < Settle.FIRST_MS)
    }

    @Test
    fun a_screen_that_never_goes_quiet_is_given_up_on_at_the_ceiling() {
        val events = (0L..10_000L step 50L).toList()
        val b = Bench(events = events, screens = listOf("A", "B", "C"))
        assertFalse(b.await())
        assertTrue("gave up at ${b.t}ms", b.t in Settle.MAX_WAIT_MS..(Settle.MAX_WAIT_MS + Settle.POLL_MS))
    }

    @Test
    fun quiet_events_but_a_text_that_still_changes_needs_a_second_matching_read() {
        // One event at the start, then nothing: the wait is quiet, but the text keeps changing.
        val b = Bench(events = listOf(0L), screens = listOf("A", "B", "C", "D", "D"))
        assertTrue(b.await())
        assertTrue("read the tree only ${b.reads} times", b.reads >= 2)
    }
}
