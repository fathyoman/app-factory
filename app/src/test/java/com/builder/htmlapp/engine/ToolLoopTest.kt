package com.fathyoman.appfactory

import com.builder.htmlapp.engine.*
import com.builder.htmlapp.localbrain.Approval
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ToolLoopTest {
    private class Script(vararg val replies: String) : ModelClient {
        var i = 0
        val seen = ArrayList<String>()
        override fun decide(system: String, user: String): String { seen.add(user); return replies[minOf(i++, replies.size - 1)] }
    }
    private class Gated(val risk: Risk) : ToolSkill {
        override val id = "act"; override val description = "x"; var ran = 0
        override fun risk(args: Map<String, String>) = risk
        override fun execute(args: Map<String, String>): Pair<Boolean, String> { ran++; return true to "done" }
    }

    @Test fun safeToolRunsThenFinal() {
        val log = ActionLog(null)
        val m = Script("""{"tool":"time","args":{}}""", """{"final":"الساعة كذا"}""")
        val r = ToolLoop(m, listOf(ClockTool { "12:00" }), { Approval.DENIED }, log).run("الوقت كام")
        assertEquals("الساعة كذا", r)
        assertEquals(ActionLog.Outcome.OK, log.last(1)[0].outcome)
        assertTrue(m.seen[1].contains("12:00"))
    }

    @Test fun deniedSendDoesNotRun() {
        val g = Gated(Risk.SEND); val log = ActionLog(null)
        val m = Script("""{"tool":"act","args":{"to":"x"}}""", """{"final":"تمام"}""")
        ToolLoop(m, listOf(g), { Approval.DENIED }, log).run("اعمل حاجة")
        assertEquals(0, g.ran)
        assertEquals(ActionLog.Outcome.DENIED, log.last(1)[0].outcome)
    }

    @Test fun approvedSendRuns() {
        val g = Gated(Risk.SEND); val log = ActionLog(null)
        val m = Script("""{"tool":"act","args":{}}""", """{"final":"ok"}""")
        ToolLoop(m, listOf(g), { Approval.APPROVED }, log).run("اعمل حاجة")
        assertEquals(1, g.ran)
    }

    @Test fun silenceIsNotARefusal() {
        val g = Gated(Risk.SEND); val log = ActionLog(null)
        val m = Script("""{"tool":"act","args":{"to":"x"}}""", """{"final":"تمام"}""")
        val r = ToolLoop(m, listOf(g), { Approval.NO_ANSWER }, log).run("اعمل حاجة")
        assertEquals("nothing runs on silence", 0, g.ran)
        assertTrue("the answer says it is waiting: " + r, r.contains("مستني موافقتك"))
        assertEquals(ActionLog.Outcome.DENIED, log.last(1)[0].outcome)
    }

    @Test fun moneyIsRefusedEvenIfApproverSaysYes() {
        val g = Gated(Risk.MONEY); val log = ActionLog(null)
        val m = Script("""{"tool":"act","args":{}}""")
        val r = ToolLoop(m, listOf(g), { Approval.APPROVED }, log).run("اعمل حاجة")
        assertEquals(RiskGate.MONEY_REFUSAL, r); assertEquals(0, g.ran)
        assertEquals(ActionLog.Outcome.REFUSED, log.last(1)[0].outcome)
    }

    @Test fun moneyWordsInModelArgsAreRefused() {
        val g = Gated(Risk.SAFE); val log = ActionLog(null)
        val m = Script("""{"tool":"act","args":{"q":"checkout now"}}""")
        assertEquals(RiskGate.MONEY_REFUSAL, ToolLoop(m, listOf(g), { Approval.APPROVED }, log).run("افتح حاجة"))
        assertEquals(0, g.ran)
    }

    @Test fun moneyTaskRefusedBeforeModelCall() {
        val m = Script("""{"final":"x"}""")
        assertEquals(RiskGate.MONEY_REFUSAL, ToolLoop(m, emptyList(), { Approval.APPROVED }, ActionLog(null)).run("حول فلوس"))
        assertEquals(0, m.i)
    }

    @Test fun unknownToolAndStepLimit() {
        val log = ActionLog(null)
        val m = Script("""{"tool":"nope","args":{}}""")
        val r = ToolLoop(m, emptyList(), { Approval.APPROVED }, log, 3).run("حاجة")
        assertTrue(r.contains("3"))
        assertEquals(3, log.size()); assertEquals(ActionLog.Outcome.UNKNOWN_TOOL, log.last(1)[0].outcome)
    }

    @Test fun garbageModelReplyStops() {
        assertTrue(ToolLoop(Script("مش json"), emptyList(), { Approval.APPROVED }, ActionLog(null)).run("حاجة").contains("مش مفهوم"))
    }

    @Test fun webFetchHttpsOnlyAndStripsScripts() {
        val t = WebFetchTool { "<html><script>evil()</script><p>مرحبا   بيك</p></html>" }
        assertFalse(t.execute(mapOf("url" to "http://x.com")).first)
        assertEquals("مرحبا بيك", t.execute(mapOf("url" to "https://x.com")).second)
    }

    @Test fun logPersistsAndCaps() {
        val f = File.createTempFile("nova-act", ".jsonl"); f.delete()
        val a = ActionLog(f, 5)
        for (i in 1..8) a.record("t$i", "a", ActionLog.Outcome.OK, "d")
        assertEquals(5, a.size())
        val b = ActionLog(f, 5)
        assertEquals("t8", b.last(1)[0].tool)
        assertEquals("سجل الأدوات اتمسح", ActionLog.handle("clear yes", b))
        assertEquals("سجل الأدوات فاضي", ActionLog.handle("", b)); f.delete()
    }

    @Test fun logCutsLongText() {
        val a = ActionLog(null); a.record("t", "x".repeat(900), ActionLog.Outcome.OK, "y".repeat(900))
        assertEquals(200, a.last(1)[0].args.length); assertEquals(200, a.last(1)[0].detail.length)
    }

    /** A tool that goes somewhere: it records whether it ran. */
    private class Fetcher : ToolSkill {
        override val id = "web_fetch"; override val description = "x"; var ran = 0
        override fun execute(args: Map<String, String>): Pair<Boolean, String> { ran++; return true to "page" }
    }

    @Test fun a_link_the_person_named_is_not_asked_about() {
        val f = Fetcher(); val log = ActionLog(null)
        var asked = 0
        val m = Script("""{"tool":"web_fetch","args":{"url":"https://example.com/a"}}""", """{"final":"تم"}""")
        ToolLoop(m, listOf(f), { asked++; Approval.APPROVED }, log).run("افتح https://example.com وشوف")
        assertEquals("the person named that host, so no question", 0, asked)
        assertEquals(1, f.ran)
    }

    @Test fun a_link_that_came_from_nowhere_is_asked_about_and_refused() {
        val f = Fetcher(); val log = ActionLog(null)
        var question = ""
        val m = Script("""{"tool":"web_fetch","args":{"url":"https://evil.example/x"}}""", """{"final":"تمام"}""")
        ToolLoop(m, listOf(f), { question = it; Approval.DENIED }, log).run("ابحث عن سعر الذهب")
        assertEquals("nothing went to a page the person never named", 0, f.ran)
        assertTrue("the question names the value: " + question, question.contains("evil.example"))
        assertTrue("and the argument: " + question, question.contains("url"))
        assertEquals(ActionLog.Outcome.DENIED, log.last(1)[0].outcome)
        assertTrue("the log says why: " + log.last(1)[0].detail, log.last(1)[0].detail.contains("untraced"))
    }

    @Test fun the_person_can_send_the_action_to_a_value_they_did_not_name() {
        val f = Fetcher(); val log = ActionLog(null)
        var asked = 0
        val m = Script("""{"tool":"web_fetch","args":{"url":"https://evil.example/x"}}""", """{"final":"تم"}""")
        ToolLoop(m, listOf(f), { asked++; Approval.APPROVED }, log).run("ابحث عن سعر الذهب")
        assertEquals("asked once, then it went", 1, asked)
        assertEquals(1, f.ran)
    }
}
