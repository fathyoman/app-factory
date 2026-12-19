package com.builder.htmlapp.engine

import java.util.function.LongConsumer
import java.util.function.LongSupplier
import java.util.function.Supplier

/**
 * Waiting for the screen to stop moving, without a fixed delay.
 *
 * A press waited a flat timeout whether the screen had settled or not, which is a long time for an
 * agent that presses ten or twenty times in one task. The screen is settled as soon as two reads in
 * a row are the same; the timeout is only the ceiling for a screen that never stops moving.
 *
 * The reads, the clock and the sleep are passed in - and typed as Java interfaces, so the Java
 * service can call this without wrapping anything - which is also what lets the waiting be timed on
 * a bench instead of guessed at.
 *
 * [awaitAfterEvents] is the same wait, but it asks the system when the screen last changed instead of
 * re-reading the tree every interval: the idea and the numbers come from MuseDive's Settle.kt
 * (Apache-2.0). A screen that is still loading is quiet for no time at all, so the wait covers the
 * whole load instead of pressing into the middle of it.
 */
object Settle {

    /** How often the screen is read again while waiting. */
    const val INTERVAL_MS = 150L

    /** The ceiling. Past this the caller is told the screen did not settle. */
    const val DEFAULT_TIMEOUT_MS = 700L

    /** The screen gets this long to show its first change before it is called still. */
    const val FIRST_MS = 600L

    /** Then this much quiet after the last system event. */
    const val QUIET_MS = 250L

    /** The ceiling for the event-driven wait: a screen that never stops is given up on here. */
    const val MAX_WAIT_MS = 2_500L

    /** How often the event clock is looked at. Cheap: no tree is read until the screen is quiet. */
    const val POLL_MS = 50L

    /**
     * True when two consecutive reads matched. [sample] must return the same string for an unchanged
     * screen; [sleep] takes milliseconds; [now] is a monotonic clock.
     */
    @JvmStatic
    @JvmOverloads
    fun await(
        sample: Supplier<String>,
        now: LongSupplier,
        sleep: LongConsumer,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        intervalMs: Long = INTERVAL_MS
    ): Boolean {
        val deadline = now.asLong + timeoutMs
        var last: String? = null
        while (true) {
            val s = sample.get()
            if (s == last) return true
            last = s
            if (now.asLong >= deadline) return false
            sleep.accept(intervalMs)
        }
    }

    /**
     * Waits until the system says the screen has stopped changing, and two reads in a row agree.
     *
     * [lastEvent] is the clock reading of the last accessibility event (0 when there was none). The
     * wait ends when the screen has had [firstMs] to start moving, has then been quiet for [quietMs],
     * and two reads match. [timeoutMs] is the ceiling for a screen that never goes quiet.
     *
     * A screen whose last event is already older than [quietMs] when the wait starts is still: it has
     * had its time to start moving, so the first matching pair ends the wait instead of every press
     * paying the first window.
     */
    @JvmStatic
    @JvmOverloads
    fun awaitAfterEvents(
        sample: Supplier<String>,
        now: LongSupplier,
        sleep: LongConsumer,
        lastEvent: LongSupplier,
        timeoutMs: Long = MAX_WAIT_MS,
        firstMs: Long = FIRST_MS,
        quietMs: Long = QUIET_MS,
        pollMs: Long = POLL_MS
    ): Boolean {
        val start = now.asLong
        val deadline = start + timeoutMs
        val alreadyStill = start - lastEvent.asLong >= quietMs
        var last: String? = null
        while (true) {
            val t = now.asLong
            val quiet = t - lastEvent.asLong
            if ((alreadyStill || t - start >= firstMs) && quiet >= quietMs) {
                val s = sample.get()
                if (s == last) return true
                last = s
            }
            if (t >= deadline) return false
            sleep.accept(pollMs)
        }
    }
}
