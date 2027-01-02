package com.builder.htmlapp.engine.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * رد /chat في الطابور: الأمر اتحقق ولا لأ، والنص اللي بيتقال.
 *
 * العيب اللي بيمنعه: الرد الفاضي كان بيتسجّل «البوت ماردّش» — كلام غلط، لأن البوت رد والرد فاضي.
 */
class QueueReplyTest {

    @Test
    fun aRealReplyIsADeliveredCommand() {
        val a = QueueReply.of(ChatClient.Reply.Ok("أهلا", "m1"))
        assertTrue(a.ok)
        assertEquals("أهلا", a.text)
    }

    @Test
    fun anEmptyReplyIsNotReportedAsTheBotNotAnswering() {
        val a = QueueReply.of(ChatClient.Reply.Empty("البوت رجّع رد فاضي"))
        assertFalse("مفيش حاجة اتبعتت", a.ok)
        assertTrue(a.text.contains("رد فاضي"))
        assertFalse("مش «ماردّاش»", a.text.contains("ماردّش"))
    }

    @Test
    fun everyFailureKeepsItsOwnReason() {
        assertTrue(QueueReply.of(ChatClient.Reply.Unauthorized("x")).text.contains("التوكن"))
        assertTrue(QueueReply.of(ChatClient.Reply.NoProvider("no_provider")).text.contains("موديل"))
        val failed = QueueReply.of(ChatClient.Reply.Failed("مفيش اتصال"))
        assertFalse(failed.ok)
        assertTrue(failed.text.contains("مفيش اتصال"))
    }

    @Test
    fun theEmptyTextSaysNothingWasSent() {
        assertTrue(QueueReply.EMPTY.contains("مفيش حاجة أبعتها"))
    }
}
