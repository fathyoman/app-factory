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
 */
object Settle {

    /** How often the screen is read again while waiting. */
    const val INTERVAL_MS = 150L

    /** The ceiling. Past this the caller is told the screen did not settle. */
    const val DEFAULT_TIMEOUT_MS = 700L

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
}
