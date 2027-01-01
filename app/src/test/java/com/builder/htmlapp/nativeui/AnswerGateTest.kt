package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** جواب واحد بس للشاشة، حتى لو المحرك والمهلة ردّوا في نفس اللحظة. */
class AnswerGateTest {

    @Test
    fun theFirstAnswerWins() {
        val gate = AnswerGate()
        var n = 0
        assertTrue(gate.deliver { n++ })
        assertFalse(gate.deliver { n++ })
        assertEquals(1, n)
        assertTrue(gate.isSpent())
    }

    @Test
    fun aFreshGateIsOpen() {
        assertFalse(AnswerGate().isSpent())
    }
}
