package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * How long a press waits, measured on a bench clock instead of a phone: the wait ends at the first
 * pair of matching reads, and the timeout is only the ceiling.
 */
class SettleTest {

    private class Bench(private val screens: List<String>) {
        var t = 0L
        var reads = 0
        fun sample(): String {
            val s = screens[if (reads < screens.size) reads else screens.size - 1]
            reads++
            return s
        }
        fun sleep(ms: Long) { t += ms }
        fun now(): Long = t
    }

    @Test
    fun a_screen_that_is_already_still_costs_one_interval_not_the_whole_timeout() {
        val b = Bench(listOf("A", "A"))
        val ok = Settle.await({ b.sample() }, { b.now() }, { b.sleep(it) })
        assertTrue(ok)
        assertEquals("waited the timeout instead of the interval", Settle.INTERVAL_MS, b.t)
        assertTrue("should have stopped at two reads, made ${b.reads}", b.reads == 2)
    }

    @Test
    fun a_screen_that_moves_once_is_waited_out() {
        val b = Bench(listOf("A", "B", "B"))
        assertTrue(Settle.await({ b.sample() }, { b.now() }, { b.sleep(it) }))
        assertEquals(Settle.INTERVAL_MS * 2, b.t)
    }

    @Test
    fun a_screen_that_never_stops_returns_at_the_ceiling() {
        val moving = (0 until 100).map { it.toString() }
        val b = Bench(moving)
        assertFalse(Settle.await({ b.sample() }, { b.now() }, { b.sleep(it) }))
        assertTrue("waited ${b.t}ms, past the ceiling", b.t <= Settle.DEFAULT_TIMEOUT_MS + Settle.INTERVAL_MS)
    }

    @Test
    fun the_guard_decision_over_a_big_screen_is_measured_not_assumed() {
        /* 200 nodes, the control near the end: what the lookup costs on a busy screen. */
        val screen = ArrayList<TapCand>(200)
        for (i in 0 until 200) {
            screen.add(
                TapCand("com.shop", "com.shop:id/row" + i, "صف " + i, "android.widget.TextView",
                    i % 90, (i / 10) % 80, (i % 90) + 8, ((i / 10) % 80) + 5, true, true)
            )
        }
        val target = TapIdentity("com.shop", "com.shop:id/pay", "ادفع", "android.widget.Button",
            40, 70, 60, 76)
        screen.add(TapCand("com.shop", "com.shop:id/pay", "ادفع", "android.widget.Button",
            40, 70, 60, 76, true, true))
        val warm = TapGuard.choose(target, screen)
        assertEquals(TapChoice.Hit(200), warm)
        val runs = 200
        val t0 = System.nanoTime()
        repeat(runs) { TapGuard.choose(target, screen) }
        val ms = (System.nanoTime() - t0) / 1_000_000.0
        println("TapGuard over 201 nodes: " + String.format("%.3f", ms / runs) + " ms per decision (" +
            runs + " runs)")
        assertTrue("a decision over 201 nodes should be well under a millisecond, was " + ms / runs,
            ms / runs < 2.0)
    }
}
