package com.fathyoman.appfactory

import com.builder.htmlapp.engine.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ToolLoopTest {
    private class Script(vararg val replies: String) : ModelClient {
        var i = 0
        val seen = ArrayList<String>()
        val sysSeen = ArrayList<String>()
        override fun decide(system: String, user: String): String {
            seen.add(user); sysSeen.add(system); return replies[minOf(i++, replies.size - 1)]
        }
    }
    private class Gated(val risk: Risk) : ToolSkill {
        override val id = "act"; override val description = "x"; var ran = 0
        override fun risk(args: Map<String, String>) = risk
        override fun execute(args: Map<String, String>): Pair<Boolean, String> { ran++; return true to "done" }
    }

    @Test fun safeToolRunsThenFinal() {
        val log = ActionLog(null)
        val m = Script("""{"tool":"time","args":{}}""", """{"final":"الساعة كذا"}""")
        val r = ToolLoop(m, listOf(ClockTool { "12:00" }), { false }, log).run("الوقت كام")
        assertEquals("الساعة كذا", r)
        assertEquals(ActionLog.Outcome.OK, log.last(1)[0].outcome)
        assertTrue(m.seen[1].contains("12:00"))
    }

    @Test fun deniedSendDoesNotRun() {
        val g = Gated(Risk.SEND); val log = ActionLog(null)
        val m = Script("""{"tool":"act","args":{"to":"x"}}""", """{"final":"تمام"}""")
        ToolLoop(m, listOf(g), { false }, log).run("اعمل حاجة")
        assertEquals(0, g.ran)
        assertEquals(ActionLog.Outcome.DENIED, log.last(1)[0].outcome)
    }

    @Test fun approvedSendRuns() {
        val g = Gated(Risk.SEND); val log = ActionLog(null)
        val m = Script("""{"tool":"act","args":{}}""", """{"final":"ok"}""")
        ToolLoop(m, listOf(g), { true }, log).run("اعمل حاجة")
        assertEquals(1, g.ran)
    }

    @Test fun moneyIsRefusedEvenIfApproverSaysYes() {
        val g = Gated(Risk.MONEY); val log = ActionLog(null)
        val m = Script("""{"tool":"act","args":{}}""")
        val r = ToolLoop(m, listOf(g), { true }, log).run("اعمل حاجة")
        assertEquals(RiskGate.MONEY_REFUSAL, r); assertEquals(0, g.ran)
        assertEquals(ActionLog.Outcome.REFUSED, log.last(1)[0].outcome)
    }

    @Test fun moneyWordsInModelArgsAreRefused() {
        val g = Gated(Risk.SAFE); val log = ActionLog(null)
        val m = Script("""{"tool":"act","args":{"q":"checkout now"}}""")
        assertEquals(RiskGate.MONEY_REFUSAL, ToolLoop(m, listOf(g), { true }, log).run("افتح حاجة"))
        assertEquals(0, g.ran)
    }

    @Test fun moneyTaskRefusedBeforeModelCall() {
        val m = Script("""{"final":"x"}""")
        assertEquals(RiskGate.MONEY_REFUSAL, ToolLoop(m, emptyList(), { true }, ActionLog(null)).run("حول فلوس"))
        assertEquals(0, m.i)
    }

    @Test fun stepLimitStopsAValidToolLoop() {
        val log = ActionLog(null)
        val m = Script("""{"tool":"time","args":{}}""")
        val r = ToolLoop(m, listOf(ClockTool { "12:00" }), { true }, log, 3).run("حاجة")
        assertTrue(r.contains("3"))
        assertEquals(3, log.size()); assertEquals(ActionLog.Outcome.OK, log.last(1)[0].outcome)
    }

    @Test fun unknownToolAloneIsNeverRun() {
        val log = ActionLog(null)
        val m = Script("""{"tool":"nope","args":{}}""")
        val r = ToolLoop(m, emptyList(), { true }, log, 3).run("حاجة")
        assertEquals(ActionLog.Outcome.UNKNOWN_TOOL, log.last(1)[0].outcome)
        assertTrue(r.contains("مش هنفذ"))
    }

    @Test fun garbageModelReplyStops() {
        assertTrue(ToolLoop(Script("مش json"), emptyList(), { true }, ActionLog(null)).run("حاجة").contains("مش مفهوم"))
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

    /** أداة بتفشل دايمًا. */
    private class Broken : ToolSkill {
        override val id = "bad"; override val description = "أداة بتفشل"
        override fun execute(args: Map<String, String>) = false to "فشلت"
    }

    @Test fun discoveryFindsTheToolInArabic() {
        val clock = ClockTool { "12:00" }
        val page = WebFetchTool { "page" }
        val m = Script("""{"tool":"find_tools","args":{"query":"الوقت كام دلوقتي"}}""", """{"final":"تمام"}""")
        val r = ToolLoop(m, listOf(clock, page), { true }, ActionLog(null), 8, discovery = true).run("الوقت كام")
        assertEquals("تمام", r)
        assertTrue("find_tools returned the clock: " + m.seen[1], m.seen[1].contains("time"))
        assertFalse("and not the page reader: " + m.seen[1], m.seen[1].contains("web_fetch"))
    }

    @Test fun discoveryPromptCarriesTwoToolsNotTheCatalog() {
        val m = Script("""{"final":"x"}""")
        ToolLoop(m, listOf(ClockTool { "1" }, WebFetchTool { "p" }), { true }, ActionLog(null), 8, discovery = true).run("حاجة")
        val sys = m.sysSeen[0]
        assertTrue(sys.contains("find_tools") && sys.contains("call_tool"))
        assertFalse("the catalog is not in the prompt: " + sys, sys.contains("- web_fetch"))
    }

    @Test fun callToolIsUnwrappedBeforeTheGate() {
        val g = Gated(Risk.SEND); val log = ActionLog(null)
        var asked = 0
        val m = Script("""{"tool":"call_tool","args":{"tool":"act","args":{"to":"x"}}}""", """{"final":"x"}""")
        ToolLoop(m, listOf(g), { asked++; false }, log, 8, discovery = true).run("اعمل حاجة")
        assertEquals("the real tool was asked about", 1, asked)
        assertEquals("and did not run", 0, g.ran)
        assertEquals(ActionLog.Outcome.DENIED, log.last(1)[0].outcome)
    }

    @Test fun callToolWithJsonStringArgsRuns() {
        val g = Gated(Risk.SAFE)
        val reply = "{\"tool\":\"call_tool\",\"args\":{\"tool\":\"act\",\"args\":\"{\\\"to\\\":\\\"y\\\"}\"}}"
        val m = Script(reply, """{"final":"تم"}""")
        val r = ToolLoop(m, listOf(g), { true }, ActionLog(null), 8, discovery = true).run("حاجة")
        assertEquals("تم", r); assertEquals(1, g.ran)
    }

    @Test fun sixCallsAreRefused() {
        val g = Gated(Risk.SAFE); val log = ActionLog(null)
        val m = Script(*Array(8) { """{"tool":"act","args":{}}""" })
        val r = ToolLoop(m, listOf(g), { true }, log, 8).run("حاجة")
        assertEquals("five calls ran", 5, g.ran)
        assertTrue("the sixth was refused: " + r, r.contains("5"))
        assertEquals(ActionLog.Outcome.REFUSED, log.last(1)[0].outcome)
    }

    @Test fun twoFailuresTurnToolsOffForTheNextGeneration() {
        val m = Script("""{"tool":"bad","args":{}}""", """{"tool":"bad","args":{}}""", """{"final":"رد بالكلام"}""")
        val r = ToolLoop(m, listOf(Broken()), { true }, ActionLog(null)).run("حاجة")
        assertEquals("رد بالكلام", r)
        assertFalse("the third prompt has no tools: " + m.sysSeen[2], m.sysSeen[2].contains("- bad"))
        assertTrue(m.sysSeen[2].contains("مقفولة"))
        assertTrue("the first prompt does have them", m.sysSeen[0].contains("- bad"))
    }

    @Test fun aLongResultIsClippedTo512Tokens() {
        val big = object : ToolSkill {
            override val id = "big"; override val description = "بترجع نص طويل"
            override fun execute(args: Map<String, String>) = true to "x".repeat(5000)
        }
        val m = Script("""{"tool":"big","args":{}}""", """{"final":"تم"}""")
        ToolLoop(m, listOf(big), { true }, ActionLog(null)).run("حاجة")
        assertTrue("the next prompt carries at most 2048 chars of it: " + m.seen[1].length,
            m.seen[1].length < 2300)
    }

    @Test fun aSlowToolTimesOutInsteadOfHanging() {
        val slow = object : ToolSkill {
            override val id = "slow"; override val description = "بتبطأ"
            override fun execute(args: Map<String, String>): Pair<Boolean, String> {
                Thread.sleep(400); return true to "late"
            }
        }
        val log = ActionLog(null)
        val m = Script("""{"tool":"slow","args":{}}""", """{"final":"تم"}""")
        val t0 = System.currentTimeMillis()
        ToolLoop(m, listOf(slow), { true }, log, 8, toolTimeoutMs = 60).run("حاجة")
        val dt = System.currentTimeMillis() - t0
        assertEquals(ActionLog.Outcome.FAILED, log.last(1)[0].outcome)
        assertTrue("it says why: " + log.last(1)[0].detail, log.last(1)[0].detail.contains("اتأخرت"))
        assertTrue("it did not wait the whole 400ms: " + dt, dt < 380)
    }

    @Test fun anInventedNameGetsOneRetryWithTheRealList() {
        val m = Script("""{"tool":"clock","args":{}}""", """{"tool":"time","args":{}}""", """{"final":"الساعة ١٢"}""")
        val r = ToolLoop(m, listOf(ClockTool { "12:00" }), { true }, ActionLog(null)).run("الوقت كام")
        assertEquals("الساعة ١٢", r)
        assertTrue("the retry names the real tools: " + m.seen[1], m.seen[1].contains("مش موجودة") && m.seen[1].contains("time"))
        assertTrue("the second attempt ran: " + m.seen[2], m.seen[2].contains("12:00"))
    }

    @Test fun aSecondInventedNameStopsWithoutRunningAnything() {
        val log = ActionLog(null)
        val m = Script("""{"tool":"calculate","args":{}}""", """{"tool":"weld_log","args":{}}""")
        val r = ToolLoop(m, listOf(ClockTool { "12:00" }), { true }, log).run("احسب حاجة")
        assertTrue("it says it will not run an invented name: " + r, r.contains("مش هنفذ"))
        assertEquals(2, log.size())
        assertEquals(ActionLog.Outcome.UNKNOWN_TOOL, log.last(1)[0].outcome)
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
        ToolLoop(m, listOf(f), { asked++; true }, log).run("افتح https://example.com وشوف")
        assertEquals("the person named that host, so no question", 0, asked)
        assertEquals(1, f.ran)
    }

    @Test fun a_link_that_came_from_nowhere_is_asked_about_and_refused() {
        val f = Fetcher(); val log = ActionLog(null)
        var question = ""
        val m = Script("""{"tool":"web_fetch","args":{"url":"https://evil.example/x"}}""", """{"final":"تمام"}""")
        ToolLoop(m, listOf(f), { question = it; false }, log).run("ابحث عن سعر الذهب")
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
        ToolLoop(m, listOf(f), { asked++; true }, log).run("ابحث عن سعر الذهب")
        assertEquals("asked once, then it went", 1, asked)
        assertEquals(1, f.ran)
    }
}
