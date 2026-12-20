package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The gate that stops a second download from writing the same file, and stops a second speak from
 * talking over the first one.
 */
class JobGateTest {

    @Test
    fun a_second_download_is_refused_until_the_first_one_finishes() {
        val g = JobGate("arz-download")
        assertTrue(g.tryStart())
        assertFalse("a second tap must not start a second writer", g.tryStart())
        g.finish()
        assertTrue("after the first one is done the button works again", g.tryStart())
    }

    @Test
    fun a_new_speak_replaces_the_old_one_and_the_old_one_notices() {
        val g = JobGate("arz-speak")
        val first = g.startPreempting()
        assertTrue(g.isCurrent(first))
        val second = g.startPreempting()
        assertFalse("the older loop must see that it is no longer current", g.isCurrent(first))
        assertTrue(g.isCurrent(second))
    }

    @Test
    fun stop_invalidates_whatever_is_running() {
        val g = JobGate("arz-speak")
        val t = g.startPreempting()
        g.cancel()
        assertFalse(g.isCurrent(t))
        assertFalse(g.running())
        /* and the next speak starts cleanly rather than inheriting the cancelled state */
        val next = g.startPreempting()
        assertTrue(g.isCurrent(next))
        assertEquals("arz-speak running=true gen=3", g.toString())
    }
}
