package com.builder.htmlapp.localbrain

import com.builder.htmlapp.engine.Action
import com.builder.htmlapp.engine.ActionGate
import com.builder.htmlapp.engine.GateVerdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The reply side: what the model asked for, and the case that must never look like a tool call. */
class QwenToolCallParserTest {

    private val xmlReply =
        "<tool_call>\n<function=open_app>\n<parameter=arg>\ncalculator\n</parameter>\n" +
            "</function>\n</tool_call>"

    @Test
    fun readsTheQwen35XmlShape() {
        val r = QwenToolCallParser.parse(xmlReply)
        assertTrue(r is QwenReply.Calls)
        val c = (r as QwenReply.Calls).calls.single()
        assertEquals("open_app", c.name)
        assertEquals("calculator", c.arg("arg"))
        assertEquals("", r.textBefore)
    }

    @Test
    fun toleratesWhitespaceInsideTheOpeningTag() {
        val r = QwenToolCallParser.parse("<tool_call >\n<function=home>\n</function>\n</tool_call>")
        assertEquals("home", (r as QwenReply.Calls).calls.single().name)
    }

    @Test
    fun keepsTheReasoningTheModelWroteBeforeTheCall() {
        val r = QwenToolCallParser.parse("المستخدم عايز يفتح تطبيق.\n\n$xmlReply")
        assertEquals("المستخدم عايز يفتح تطبيق.", (r as QwenReply.Calls).textBefore)
    }

    @Test
    fun readsMultiLineParameterValues() {
        val reply = "<tool_call>\n<function=open_app>\n<parameter=arg>\nfirst line\nsecond line\n" +
            "</parameter>\n</function>\n</tool_call>"
        assertEquals(
            "first line\nsecond line",
            (QwenToolCallParser.parse(reply) as QwenReply.Calls).calls.single().arg("arg")
        )
    }

    @Test
    fun readsTwoCallsInOneReply() {
        val two = xmlReply + "\n" + "<tool_call>\n<function=home>\n</function>\n</tool_call>"
        val r = QwenToolCallParser.parse(two) as QwenReply.Calls
        assertEquals(listOf("open_app", "home"), r.calls.map { it.name })
    }

    @Test
    fun readsTheOlderHermesJsonBody() {
        val reply = "<tool_call>\n{\"name\": \"open_app\", \"arguments\": {\"arg\": \"calculator\"}}\n</tool_call>"
        val c = (QwenToolCallParser.parse(reply) as QwenReply.Calls).calls.single()
        assertEquals("open_app", c.name)
        assertEquals("calculator", c.arg("arg"))
    }

    @Test
    fun readsHermesArgumentsGivenAsAString() {
        val reply = "<tool_call>{\"name\":\"open_app\",\"arguments\":\"{\\\"arg\\\":\\\"calculator\\\"}\"}</tool_call>"
        assertEquals(
            "calculator",
            (QwenToolCallParser.parse(reply) as QwenReply.Calls).calls.single().arg("arg")
        )
    }

    @Test
    fun readsThisAppsOwnToolJson() {
        val reply = "<tool_call>{\"tool\":\"open_app\",\"arg\":\"calculator\"}</tool_call>"
        assertEquals("calculator", (QwenToolCallParser.parse(reply) as QwenReply.Calls).calls.single().arg("arg"))
    }

    @Test
    fun aPlainAnswerComesBackUntouched() {
        val plain = "الجو النهاردة حلو في طنطا، والرطوبة عالية بعد الضهر."
        assertEquals(QwenReply.Text(plain), QwenToolCallParser.parse(plain))
    }

    @Test
    fun proseThatOnlyMentionsTheWordsIsNotACall() {
        val plain = "الرد العادي مالوش tool_call ولا JSON، وده كلام عادي."
        assertEquals(QwenReply.Text(plain), QwenToolCallParser.parse(plain))
    }

    @Test
    fun anUnclosedBlockIsMalformedNotASilentAnswer() {
        val r = QwenToolCallParser.parse("<tool_call>\n<function=open_app>\n<parameter=arg>\ncalc")
        assertTrue(r is QwenReply.Malformed)
    }

    @Test
    fun aBlockWithNoFunctionNameIsMalformed() {
        assertTrue(QwenToolCallParser.parse("<tool_call>garbage</tool_call>") is QwenReply.Malformed)
    }

    @Test
    fun chatHandsToolCallsBackAndKeepsTheTurnInHistory() {
        val replies = ArrayDeque(listOf(xmlReply, "تم، فتحت الحاسبة."))
        val chat = QwenToolChat(
            generate = { replies.removeFirst() },
            system = "نوفا",
            tools = listOf(QwenTool("open_app", "افتح تطبيق", listOf(QwenToolParam("arg", "string", "اسم التطبيق"))))
        )
        val first = chat.ask("افتح الحاسبة")
        assertTrue(first is QwenStep.ToolCalls)
        assertEquals("open_app", (first as QwenStep.ToolCalls).calls.single().name)

        chat.toolResult("open_app", "opened")
        val second = chat.ask("شكرًا")
        assertEquals(QwenStep.Answer("تم، فتحت الحاسبة."), second)
        assertTrue(chat.promptFor("كمان").contains("<|im_start|>user\n<tool_response>\nopened\n</tool_response><|im_end|>"))
    }

    @Test
    fun bridgeRunsTheParsedCallThroughTheSameGateAndExecutor() {
        var ran: Action? = null
        val open = object : ActionGate {
            override fun check(description: String): GateVerdict = GateVerdict.ALLOW
        }
        val bridge = ToolBridge(execute = { a -> ran = a; true }, gate = open)
        val out = bridge.runQwen(xmlReply)
        assertTrue(out is ToolOutcome.Executed)
        assertEquals("open_app", ran?.type)
        val executed = out as ToolOutcome.Executed
        assertEquals("calculator", executed.request.arg)
    }

    @Test
    fun bridgeRefusesAToolOutsideTheAllowList() {
        val bridge = ToolBridge(execute = { true })
        val out = bridge.runQwen("<tool_call>\n<function=delete_everything>\n</function>\n</tool_call>")
        assertTrue(out is ToolOutcome.Refused)
    }

    @Test
    fun bridgeRefusesAPlainAnswerInsteadOfRunningSomething() {
        val bridge = ToolBridge(execute = { true })
        assertTrue(bridge.runQwen("إزيك يا فتحي") is ToolOutcome.Refused)
    }
}
