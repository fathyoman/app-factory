package com.builder.htmlapp.engine.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** الترتيب: المختار الأول، والتاني بديل، والموديل اللي على الموبايل آخر واحد — والتبديل بيتقال. */
class ReplyRouteTest {

    private class Calls {
        var bot = 0
        var cloud = 0
        fun route(botText: String?, cloudText: String?) = ReplyRoute(
            { bot++; botText },
            { cloud++; cloudText }
        )
    }

    @Test
    fun theChosenSourceAnswersFirst() {
        val c = Calls()
        val a = c.route("من البوت", "من المزوّد").network("إزيك", AnswerSource.BOT)!!
        assertEquals(ReplyPlan.Brain.BOT, a.answered)
        assertEquals("من البوت", a.text)
        assertTrue("مفيش تبديل", a.failed.isEmpty())
        assertEquals("المزوّد ماتناداش", 0, c.cloud)
    }

    @Test
    fun whenTheBotFailsTheAppsOwnModelAnswersAndSaysSo() {
        val c = Calls()
        val a = c.route(null, "من المزوّد").network("إزيك", AnswerSource.BOT)!!
        assertEquals(ReplyPlan.Brain.CLOUD, a.answered)
        assertEquals(listOf(ReplyPlan.Brain.BOT), a.failed)
        assertTrue(ReplyPlan.switchNote(a.failed, a.answered).contains("البوت ماردّاش"))
        assertTrue(ReplyPlan.switchNote(a.failed, a.answered).contains("موديل التطبيق"))
    }

    @Test
    fun anEmptyBotReplyIsSaidAsEmptyNotAsNoAnswer() {
        val c = Calls()
        val a = c.route("", "من المزوّد").network("إزيك", AnswerSource.BOT)!!
        assertEquals(ReplyPlan.Brain.CLOUD, a.answered)
        val note = ReplyPlan.switchNote(a.failed, a.answered, setOf(ReplyPlan.Brain.BOT))
        assertTrue("الرد الفاضي بيتقال", note.contains("البوت رجّع رد فاضي"))
        assertTrue("ومش «ماردّاش»", !note.contains("ماردّاش"))
        assertTrue(note.contains("موديل التطبيق"))
    }

    @Test
    fun theSameNoteKeepsItsOldWordingWhenNothingWasEmpty() {
        val note = ReplyPlan.switchNote(listOf(ReplyPlan.Brain.BOT), ReplyPlan.Brain.CLOUD)
        assertEquals("(البوت ماردّاش، والرد ده من موديل التطبيق)", note)
    }

    @Test
    fun inModelModeTheProviderIsFirstAndTheBotIsTheFallback() {
        val c = Calls()
        val a = c.route("من البوت", null).network("إزيك", AnswerSource.MODEL)!!
        assertEquals(ReplyPlan.Brain.BOT, a.answered)
        assertEquals(listOf(ReplyPlan.Brain.CLOUD), a.failed)
        assertEquals("البوت ماتناداش الأول", 1, c.bot)
    }

    @Test
    fun bothDownMeansThePhoneModelIsNext() {
        val c = Calls()
        assertNull(c.route(null, null).network("إزيك", AnswerSource.BOT))
        assertEquals(1, c.bot)
        assertEquals(1, c.cloud)
        assertEquals(ReplyPlan.Brain.DEVICE, ReplyPlan.order(AnswerSource.BOT).last())
    }

    @Test
    fun aProviderFailureTextIsAFailureNotAnAnswer() {
        val c = Calls()
        val a = c.route(null, ReplyPlan.CLOUD_FAILED + "كوتا خلصت").network("إزيك", AnswerSource.MODEL)
        assertNull(a)
        assertEquals(1, c.bot)
    }

    @Test
    fun aSourceThatThrowsIsJustDown() {
        val route = ReplyRoute({ throw IllegalStateException("boom") }, { "من المزوّد" })
        val a = route.network("إزيك", AnswerSource.BOT)!!
        assertEquals(ReplyPlan.Brain.CLOUD, a.answered)
    }

    @Test
    fun theTechnicalPrefixIsNotShownToHim() {
        assertEquals("كوتا خلصت", ReplyPlan.cloudWhy(ReplyPlan.CLOUD_FAILED + "كوتا خلصت"))
        assertEquals("مفيش رد من المزوّد", ReplyPlan.cloudWhy(""))
    }

    @Test
    fun theOrderFollowsTheChosenButton() {
        assertEquals(
            listOf(ReplyPlan.Brain.BOT, ReplyPlan.Brain.CLOUD, ReplyPlan.Brain.DEVICE),
            ReplyPlan.order(AnswerSource.BOT)
        )
        assertEquals(
            listOf(ReplyPlan.Brain.CLOUD, ReplyPlan.Brain.BOT, ReplyPlan.Brain.DEVICE),
            ReplyPlan.order(AnswerSource.MODEL)
        )
    }
}
