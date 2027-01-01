package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** منطق الشات الأصلي: من غير أندرويد، فاللي بيتكسر بيتقاس هنا مش على الموبايل. */
class NativeChatSessionTest {

    private fun session(maxTurns: Int = 4, maxChars: Int = 20) =
        NativeChatSession("نظام", maxTurns = maxTurns, maxChars = maxChars) { 7L }

    @Test
    fun emptyInputIsRefused() {
        val s = session()
        assertNull(s.addUser("   "))
        assertTrue(s.lines().isEmpty())
    }

    @Test
    fun tooLongInputIsRefused() {
        val s = session()
        assertNull(s.addUser("ا".repeat(NativeChatSession.MAX_INPUT + 1)))
        assertTrue(s.lines().isEmpty())
    }

    @Test
    fun userTextIsTrimmed() {
        val s = session()
        val line = s.addUser("  صباح الخير  ")
        assertNotNull(line)
        assertEquals("صباح الخير", line!!.text)
    }

    @Test
    fun aSecondTurnWaitsForTheFirst() {
        val s = session()
        assertTrue(s.beginTurn())
        assertTrue(s.busy)
        assertFalse(s.beginTurn())
        s.endTurn()
        assertFalse(s.busy)
        assertTrue(s.beginTurn())
    }

    @Test
    fun aNewChatWaitsForTheTurnToFinish() {
        val s = session()
        assertTrue(s.canReset())
        s.beginTurn()
        assertFalse("مسح المحادثة وسط رد ممنوع", s.canReset())
        s.endTurn()
        assertTrue(s.canReset())
    }

    @Test
    fun promptKeepsOnlyTheLastTurns() {
        val s = session(maxTurns = 2, maxChars = 50)
        s.addUser("واحد")
        s.addNova("رد واحد")
        s.addUser("اتنين")
        s.addNova("رد اتنين")
        val p = s.prompt()
        assertFalse(p.contains("واحد"))
        assertTrue(p.contains("اتنين"))
        assertTrue(p.endsWith("نوفا:"))
    }

    @Test
    fun failedLinesStayOnScreenAndOutOfThePrompt() {
        val s = session()
        s.addUser("سؤال")
        s.addNova("مش قادر أرد", failed = true)
        assertFalse(s.prompt().contains("مش قادر أرد"))
        assertEquals(2, s.lines().size)
    }

    @Test
    fun longTextIsCapped() {
        val s = session(maxChars = 5)
        s.addUser("طويل جدا جدا")
        val p = s.prompt()
        assertTrue(p.contains("فتحي: طويل "))
        assertFalse(p.contains("طويل جدا جدا"))
    }

    @Test
    fun seedingReplacesWhatWasThere() {
        val s = session()
        s.addUser("قديم")
        s.seed(listOf(ChatLine(NativeChatSession.USER, "محفوظ", 1L)))
        val p = s.prompt()
        assertTrue(p.contains("محفوظ"))
        assertFalse(p.contains("قديم"))
    }
}
