package com.builder.htmlapp.engine.wake

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The wake word's lifetime: the app owns it, not the bridge.
 *
 * Before this, the only thing that stopped the listening loop was the page. Closing the app left a
 * thread opening the microphone every 200 ms with a dead Activity behind it.
 */
class WakeHostTest {

    private class Fake(val name: String, private val boom: Boolean = false) : WakeHost.Listener {
        var stops = 0
        override fun stopFromHost(reason: String) {
            stops++
            if (boom) throw IllegalStateException("listener $name failed to stop")
        }
    }

    @Test
    fun going_to_the_background_stops_every_bridge() {
        WakeHost.reset()
        val a = Fake("a"); val b = Fake("b")
        WakeHost.register(a); WakeHost.register(b)
        assertEquals(2, WakeHost.size())
        WakeHost.onBackground("pause")
        assertEquals(1, a.stops)
        assertEquals(1, b.stops)
        assertEquals(0, WakeHost.size())
        assertFalse(WakeHost.inFront())
    }

    @Test
    fun one_listener_that_throws_does_not_keep_the_others_listening() {
        WakeHost.reset()
        val bad = Fake("bad", boom = true); val good = Fake("good")
        WakeHost.register(bad); WakeHost.register(good)
        WakeHost.stopAll("destroy")
        assertEquals(1, bad.stops)
        assertEquals(1, good.stops)
        assertEquals(0, WakeHost.size())
    }

    @Test
    fun a_wake_is_not_delivered_to_an_activity_that_cannot_take_it() {
        WakeHost.reset()
        assertTrue(WakeHost.mayDeliver(activityAlive = true))
        assertFalse(WakeHost.mayDeliver(activityAlive = false))
        WakeHost.onBackground("pause")
        assertFalse(WakeHost.mayDeliver(activityAlive = true))
        WakeHost.onForeground()
        assertTrue(WakeHost.mayDeliver(activityAlive = true))
    }
}
