package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.chat.BotPrompt
import com.builder.htmlapp.engine.chat.ChatTurn
import com.builder.htmlapp.engine.chat.ReplyPlan
import com.builder.htmlapp.engine.skills.SkillCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * دور البوت من ناحية التطبيق: البلوك بيتبعت مع المهارة بس، وسطر اللوج بيقول إيه اللي حصل،
 * والرد الفاضي بيتقال بجملة صادقة بدل فقاعة فاضية.
 */
class BotTurnTest {

    private val one = SkillCatalog.Pick.One("n_sum", "تلخيص", "بلوك المهارة")

    @Test
    fun aChosenSkillTravelsToTheBot() {
        assertEquals("بلوك المهارة", BotTurn.block(one))
    }

    @Test
    fun noSkillAndAnAmbiguousOneSendNothing() {
        assertNull("مفيش مهارة = مفيش حقل", BotTurn.block(SkillCatalog.Pick.None))
        assertNull("الغامض مابيتبعتش", BotTurn.block(SkillCatalog.Pick.Shortlist(listOf("a", "b"))))
    }

    @Test
    fun theLocalPromptStillGetsTheBasePlusTheSkill() {
        assertEquals("انت نوفا.", BotTurn.localPrompt("انت نوفا.", SkillCatalog.Pick.None))
        assertEquals("انت نوفا.\n\nبلوك المهارة", BotTurn.localPrompt("انت نوفا.", one))
    }

    @Test
    fun theLogOnlySpeaksWhenTheBotAnswered() {
        val ok = ChatTurn.Result.Remote("أهلا", "m1", BotPrompt.CLIENT_BLOCK)
        assertTrue(BotTurn.log(ok, sent = true)!!.contains("استخدم بلوك المهارة"))
        assertNull("مفيش رد بوت = مفيش سطر", BotTurn.log(ChatTurn.Result.Empty("فاضي"), sent = true))
        assertNull(BotTurn.log(ChatTurn.Result.Failed("وقع"), sent = true))
    }

    @Test
    fun anEmptyReplyIsRecognisedAsEmptyNotAsAFailure() {
        assertTrue(BotTurn.empty(ChatTurn.Result.Empty("فاضي")))
        assertTrue(!BotTurn.empty(ChatTurn.Result.Remote("أهلا", "m1")))
        assertTrue(!BotTurn.empty(ChatTurn.Result.Failed("وقع")))
    }

    @Test
    fun theNoteSaysTheBotRepliedEmptyInsteadOfClaimingItDidNotAnswer() {
        val note = BotTurn.note(listOf(ReplyPlan.Brain.BOT), ReplyPlan.Brain.CLOUD, botEmpty = true)
        assertTrue(note.contains("البوت رجّع رد فاضي"))
        assertTrue(!note.contains("ماردّاش"))
        val plain = BotTurn.note(listOf(ReplyPlan.Brain.BOT), ReplyPlan.Brain.CLOUD, botEmpty = false)
        assertTrue(plain.contains("ماردّاش"))
    }

    @Test
    fun theLastLineIsTheTrueOneWhenNothingElseAnswered() {
        assertEquals(ReplyPlan.EMPTY_TURN_LINE, BotTurn.lastLine(botEmpty = true, otherwise = "مفيش موديل منزّل."))
        assertEquals("مفيش موديل منزّل.", BotTurn.lastLine(botEmpty = false, otherwise = "مفيش موديل منزّل."))
    }

    @Test
    fun theEmptyLineSaysWhatHappenedAndWhatToDo() {
        assertTrue(ReplyPlan.EMPTY_TURN_LINE.contains("رد فاضي"))
        assertTrue(ReplyPlan.EMPTY_TURN_LINE.contains("جرّب"))
    }
}
