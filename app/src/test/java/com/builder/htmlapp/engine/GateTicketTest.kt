package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The ticket is what makes an answer mean "this question, in time". The hash has to be stable for the
 * same action and different for anything that changed; the clock decides when it stops being usable.
 */
class GateTicketTest {

    private val args = mapOf("path" to "/sdcard/x", "tool" to "delete")

    @Test
    fun theSameActionAndArgumentsGiveTheSameHash() {
        assertEquals(
            GateTicket.hash("delete_file", "/sdcard/x", args),
            GateTicket.hash("delete_file", "/sdcard/x", LinkedHashMap(args))
        )
    }

    @Test
    fun aDifferentArgumentIsADifferentQuestion() {
        val a = GateTicket.hash("delete_file", "/sdcard/x", args)
        val b = GateTicket.hash("delete_file", "/sdcard/y", args)
        val c = GateTicket.hash("delete_file", "/sdcard/x", mapOf("path" to "/sdcard/x", "tool" to "share"))
        val d = GateTicket.hash("send_sms", "/sdcard/x", args)
        assertNotEquals(a, b)
        assertNotEquals(a, c)
        assertNotEquals(a, d)
    }

    @Test
    fun theOrderOfTheArgumentsDoesNotChangeTheHash() {
        val one = linkedMapOf("a" to "1", "b" to "2")
        val two = linkedMapOf("b" to "2", "a" to "1")
        assertEquals(GateTicket.hash("x", "r", one), GateTicket.hash("x", "r", two))
    }

    @Test
    fun aTicketIsUsableUntilItExpires() {
        val t = GateTicket.Ticket("gate-1", "abc", 5_000L)
        assertTrue(GateTicket.fresh(t, 0L))
        assertTrue(GateTicket.fresh(t, 4_999L))
        assertFalse(GateTicket.fresh(t, 5_000L))
        assertFalse(GateTicket.fresh(null, 0L))
    }

    @Test
    fun onlyTheRightTokenInTimeIsAccepted() {
        val t = GateTicket.Ticket("gate-1", "abc", 5_000L)
        assertTrue(GateTicket.accepts(t, "abc", 1_000L))
        assertFalse("another action's token", GateTicket.accepts(t, "xyz", 1_000L))
        assertFalse("no token", GateTicket.accepts(t, "", 1_000L))
        assertFalse("too late", GateTicket.accepts(t, "abc", 5_000L))
        assertFalse("no ticket", GateTicket.accepts(null, "abc", 1_000L))
    }

    @Test
    fun theTokenIsShortEnoughToTravelThroughTheBridge() {
        val h = GateTicket.hash("delete_file", "/sdcard/x", args)
        assertEquals(32, h.length)
        assertTrue(h.all { it in "0123456789abcdef" })
    }
}
