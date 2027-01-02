package com.builder.htmlapp.engine.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** الحالة بتتقال للموديل، عشان مايقولش «وصّلني بالبوت» وهو متصل. */
class BotStatusTest {

    @Test
    fun aPairedPhoneIsDescribedAsPaired() {
        val l = BotStatus.line(paired = true)
        assertTrue(l.contains("متصل ببوت تليجرام بالفعل"))
        assertTrue(l.contains("متقولش"))
    }

    @Test
    fun anUnpairedPhoneGetsTheWayToPair() {
        val l = BotStatus.line(paired = false)
        assertTrue(l.contains("مش مقرون"))
        assertTrue(l.contains("الإعدادات"))
    }

    @Test
    fun theStatusIsAppendedOnceToThePersona() {
        val once = BotStatus.withStatus("إنت نوفا.", paired = true)
        assertTrue(once.startsWith("إنت نوفا."))
        assertTrue(once.contains(BotStatus.line(true)))
        assertEquals(once, BotStatus.withStatus(once, paired = true))
    }

    @Test
    fun anEmptyPersonaIsJustTheStatus() {
        assertEquals(BotStatus.line(false), BotStatus.withStatus("  ", paired = false))
    }
}
