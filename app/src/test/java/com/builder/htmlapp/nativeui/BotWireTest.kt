package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.chat.ChatClient
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * عقد الجسر بين الصفحة والبوت: اللي بيتقري من الطلب، واللي بيترد.
 *
 * العيب اللي بيمنعه: الصفحة كانت بترد من Gemini وهو مختار «الرد من البوت»، لأن الاختيار كان
 * في الشل بس. والرد الفاضي بيرجع `ok:false` بسببه — الصفحة بتكمّل على مزوّدها وبتقول الحقيقة.
 */
class BotWireTest {

    @Test
    fun aQuestionAndItsHistoryComeThrough() {
        val ask = BotWire.parse(
            """{"text":"إزيك","history":[{"role":"user","content":"قبل كده"},{"role":"assistant","content":"أهلا"}]}"""
        )!!
        assertEquals("إزيك", ask.text)
        assertEquals(2, ask.history.size)
        assertEquals("user", ask.history[0].role)
        assertEquals("assistant", ask.history[1].role)
    }

    @Test
    fun blankOrBrokenPayloadIsRefusedNotSent() {
        assertNull(BotWire.parse(""))
        assertNull(BotWire.parse("{}"))
        assertNull(BotWire.parse("""{"text":"   "}"""))
        assertNull(BotWire.parse("not json"))
    }

    @Test
    fun historyDropsRolesTheBotDoesNotTake() {
        val ask = BotWire.parse(
            """{"text":"س","history":[{"role":"system","content":"أنت نوفا"},{"role":"user","content":" "},{"role":"user","content":"إزيك"}]}"""
        )!!
        assertEquals(1, ask.history.size)
        assertEquals("إزيك", ask.history[0].content)
    }

    @Test
    fun aRealAnswerGoesBackWithItsModelAndPromptSource() {
        val out = JSONObject(BotWire.encode(ChatClient.Reply.Ok("أهلا", "m1", "client_system_block")))
        assertTrue(out.getBoolean("ok"))
        assertEquals("أهلا", out.getString("text"))
        assertEquals("m1", out.getString("model"))
        assertEquals("client_system_block", out.getString("prompt_source"))
    }

    @Test
    fun anEmptyReplyIsAFailureWithItsOwnNote() {
        val out = JSONObject(BotWire.encode(ChatClient.Reply.Empty("فاضي")))
        assertFalse(out.getBoolean("ok"))
        assertEquals("empty", out.getString("why"))
        assertEquals(BotWire.EMPTY_NOTE, out.getString("note"))
    }

    @Test
    fun everyOtherFailureKeepsItsReason() {
        assertEquals("unauthorized", JSONObject(BotWire.encode(ChatClient.Reply.Unauthorized("x"))).getString("why"))
        assertEquals("no_provider", JSONObject(BotWire.encode(ChatClient.Reply.NoProvider("x"))).getString("why"))
        assertEquals("مفيش اتصال", JSONObject(BotWire.encode(ChatClient.Reply.Failed("مفيش اتصال"))).getString("why"))
    }

    @Test
    fun aDeniedCallerGetsNoInformation() {
        val out = JSONObject(BotWire.failure("untrusted"))
        assertFalse(out.getBoolean("ok"))
        assertEquals("untrusted", out.getString("why"))
        assertFalse("مفيش نص رد", out.has("text"))
    }
}
