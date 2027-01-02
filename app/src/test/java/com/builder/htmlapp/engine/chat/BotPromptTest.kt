package com.builder.htmlapp.engine.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * البلوك اللي بيروح للبوت: بيتبعت بس لما فيه مهارة، و`prompt_source` بيتقري ويتقال معناه.
 *
 * العيب اللي بيمنعه: مفتاح المهارات شغال على الموديل اللي على الموبايل وبس، والبوت — وهو اللي
 * بيرد في العادي — بيختار مهارته بنفسه ومش شايف اختيار فا.
 */
class BotPromptTest {

    @Test
    fun noSkillMeansNoFieldAtAll() {
        assertNull(BotPrompt.payload(""))
        assertNull(BotPrompt.payload("   \n  "))
    }

    @Test
    fun aSkillBlockIsSentTrimmed() {
        assertEquals("المهارة: لخّص في ٣ نقط.", BotPrompt.payload("  المهارة: لخّص في ٣ نقط. \n"))
    }

    @Test
    fun theBlockIsCappedAtTheBotsCeiling() {
        val long = "ا".repeat(BotPrompt.MAX_BLOCK + 500)
        val sent = BotPrompt.payload(long)!!
        assertEquals(BotPrompt.MAX_BLOCK, sent.length)
    }

    @Test
    fun aBlockAtTheCeilingIsNotTouched() {
        val exact = "ا".repeat(BotPrompt.MAX_BLOCK)
        assertEquals(exact, BotPrompt.payload(exact))
    }

    @Test
    fun theCapNeverSplitsASurrogatePair() {
        val head = "ا".repeat(BotPrompt.MAX_BLOCK - 1)
        val sent = BotPrompt.payload(head + "😀")!!
        assertTrue("مفيش نصف حرف في الآخر", !Character.isHighSurrogate(sent[sent.length - 1]))
    }

    @Test
    fun theLogSaysWhatTheBotDidWithTheBlock() {
        assertTrue(
            BotPrompt.logLine(BotPrompt.CLIENT_BLOCK, sent = true).contains("استخدم بلوك المهارة")
        )
        assertTrue(
            BotPrompt.logLine(BotPrompt.SERVER_PROMPT, sent = true).contains("البلوك ماوصلش")
        )
        assertTrue(
            BotPrompt.logLine("", sent = true).contains("مارجّعش الحقل")
        )
        assertTrue(
            BotPrompt.logLine(BotPrompt.SERVER_PROMPT, sent = false).contains("مفيش بلوك اتبعت")
        )
    }

    @Test
    fun anUnknownPromptSourceIsPassedThroughNotGuessed() {
        val line = BotPrompt.logLine("something_new", sent = true)
        assertTrue(line.contains("something_new"))
    }
}
