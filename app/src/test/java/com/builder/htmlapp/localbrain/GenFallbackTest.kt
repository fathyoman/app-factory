package com.builder.htmlapp.localbrain

import com.builder.htmlapp.engine.LlamaEngine
import com.builder.htmlapp.engine.TrimReporting
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Three attempts, in order, least loss first: the whole question as it is, then a bigger context so
 * nothing has to be cut, then, only as a last resort, the oldest lines dropped with the exact count
 * said out loud. These tests check what reached the engine, not just that generation started, and
 * they treat two answers as not being answers: one where the native side dropped part of the
 * question, and an empty reply.
 */
class GenFallbackTest {

    @Rule @JvmField val tmp = TemporaryFolder()

    /** Fails [failures] times, then answers. Keeps every prompt and budget it was handed. */
    private class Fake(
        var failures: Int = 0,
        private val available: Boolean = true,
        var trims: Int = 0,
        private val reply: String = "جواب"
    ) : LlamaEngine, TrimReporting {
        val prompts = ArrayList<String>()
        val budgets = ArrayList<Int>()
        var closed = false
        override fun isAvailable() = available
        override fun close() { closed = true }
        override fun lastTrimmedTokens() = trims
        override fun generate(prompt: String, maxTokens: Int): String {
            prompts.add(prompt)
            budgets.add(maxTokens)
            if (failures > 0) { failures--; throw IllegalStateException("llama generation failed") }
            return reply
        }
    }

    private class Rig(val engine: GgufEngine, val opened: MutableList<Int>, val fakes: MutableList<Fake>) {
        val first: Fake get() = fakes.first()
    }

    /**
     * Each engine this rig opens comes from [factories], in order; the last one repeats. That is how a
     * reopen that fails and the retry at the old context are told apart.
     */
    /* A phone with room unless the test says otherwise: the default has to allow the growth these
       tests are about, and the unreadable reading is exercised where it is the subject. */
    private fun rig(vararg factories: () -> Fake, wanted: () -> Boolean = { true },
                    freeRam: Long = 4L * 1024 * 1024 * 1024): Rig {
        val opened = ArrayList<Int>()
        val fakes = ArrayList<Fake>()
        val e = GgufEngine(
            pin = BrainPins.SMALL,
            create = { _: File, ctx: Int, _: Int, _: (File) -> Boolean ->
                val f = factories[minOf(fakes.size, factories.size - 1)]()
                fakes.add(f)
                opened.add(ctx)
                f
            },
            log = { },
            stillWanted = wanted,
            freeRamBytes = { freeRam }
        )
        return Rig(e, opened, fakes)
    }

    private fun load(r: Rig) {
        val f = File(tmp.root, "model.gguf").apply { writeText("x") }
        r.engine.load(f.absolutePath, tmp.root.absolutePath, 512)
    }

    /** A question long enough that it cannot fit the 2048 context with a reply budget beside it. */
    private fun longQuestion(lines: Int = 200): String =
        (1..lines).joinToString("\n") { "سطر رقم $it: " + "نص ".repeat(10).trimEnd() }

    @Test
    fun a_plain_reply_keeps_the_whole_question_and_cuts_nothing() {
        val r = rig({ Fake() })
        load(r)
        val question = longQuestion(3)
        assertEquals("جواب", r.engine.generate(null, question, 1000) {})
        assertEquals(GgufEngine.GenStep.AS_IS, r.engine.lastStep)
        assertEquals("one call only", 1, r.first.prompts.size)
        for (line in question.lines()) {
            assertTrue("every line of the question reached the engine: " + line, r.first.prompts[0].contains(line))
        }
        assertEquals("nothing was cut", 0, r.engine.lastTrimmedChars)
        assertTrue("nothing is recorded as failed: " + r.engine.lastAttemptLog, r.engine.lastAttemptLog.isEmpty())
    }

    @Test
    fun the_second_attempt_grows_the_context_and_still_keeps_the_whole_question() {
        val r = rig({ Fake(failures = 1) }, { Fake() })
        load(r)
        val question = longQuestion()
        assertEquals("جواب", r.engine.generate(null, question, 1000) {})
        assertEquals(GgufEngine.GenStep.BIGGER_CONTEXT, r.engine.lastStep)
        val full = r.first.prompts[0]
        val need = r.engine.needCtxFor(full, 512)
        assertTrue("the context must grow past 2048 for this question: " + need, need > 2048)
        assertEquals("opened once to load at the light context, once at the ceiling the question needs",
            listOf(GgufEngine.LIGHT_CTX, GgufEngine.MAX_CTX), r.opened)
        assertEquals("the whole question again, nothing dropped", full, r.fakes[1].prompts[0])
        assertEquals("nothing was cut", 0, r.engine.lastTrimmedChars)
        assertEquals("only the first attempt is on the record", 1, r.engine.lastAttemptLog.size)
        assertTrue("the engine that was replaced is freed, not left in memory", r.first.closed)
    }

    @Test
    fun only_the_last_attempt_cuts_and_it_says_exactly_what_it_cut() {
        /* The bigger context cannot be opened, so the engine is opened again at the old size and the
           trimmed question runs there. */
        val r = rig({ Fake(failures = 1) }, { Fake(available = false) }, { Fake() })
        load(r)
        val question = longQuestion()
        assertEquals("جواب", r.engine.generate(null, question, 1000) {})
        assertEquals(GgufEngine.GenStep.TRIMMED_PROMPT, r.engine.lastStep)
        val kept = r.fakes.last().prompts.last()
        assertTrue("the system turn is kept", kept.startsWith("<|im_start|>system"))
        assertTrue("the newest line is kept whole", kept.contains("سطر رقم 200"))
        assertFalse("the oldest line is gone", kept.contains("سطر رقم 1:"))
        assertTrue("what was cut is a measured number, not a claim", r.engine.lastTrimmedChars > 0)
        val line = r.engine.lastAttemptLog.first { it.contains("trimmed-prompt") }
        assertTrue("the line names the characters it dropped: " + line, line.contains("dropped " + r.engine.lastTrimmedChars + " chars"))
        assertTrue("and the lines: " + line, line.contains(" lines, kept "))
    }

    @Test
    fun a_reply_that_dropped_part_of_the_question_is_not_a_success() {
        /* The native side trimmed the prompt to make room, so this reply answers a shorter question.
           It must not be taken as the answer: the bigger context has to run. */
        val r = rig({ Fake(trims = 700) }, { Fake() })
        load(r)
        assertEquals("جواب", r.engine.generate(null, longQuestion(), 1000) {})
        assertEquals(GgufEngine.GenStep.BIGGER_CONTEXT, r.engine.lastStep)
        assertTrue(
            "the trim is on the record as a failure: " + r.engine.lastAttemptLog,
            r.engine.lastAttemptLog[0].contains("dropped 700 prompt tokens")
        )
        assertEquals("and nothing was cut by this side", 0, r.engine.lastTrimmedChars)
    }

    @Test
    fun an_empty_reply_is_not_a_success() {
        val r = rig({ Fake(reply = "") }, { Fake() })
        load(r)
        assertEquals("جواب", r.engine.generate(null, longQuestion(), 1000) {})
        assertEquals("an empty answer must not be returned as one", GgufEngine.GenStep.BIGGER_CONTEXT, r.engine.lastStep)
        assertTrue(r.engine.lastAttemptLog[0].contains("empty reply"))

        val all = rig({ Fake(reply = "") }, { Fake(reply = "") }, { Fake(reply = "") })
        load(all)
        var thrown: Throwable? = null
        try { all.engine.generate(null, longQuestion(), 1000) {} } catch (t: Throwable) { thrown = t }
        assertTrue("three empty replies are three failures: " + thrown, thrown is IllegalStateException)
        assertTrue("and the failure says every attempt came back empty: " + thrown!!.message,
            thrown.message!!.contains("no answer on any of three attempts"))
    }

    @Test
    fun a_reply_that_is_only_thinking_is_not_an_answer() {
        /* A thinking model that wrote only its thinking and stopped: the text is there, the answer is not. */
        val thinkingOnly = " thinking\nlet me think about this\n</think>"
        assertEquals("nothing is left once the thinking is removed", "", Qwen3Prompt.clean(thinkingOnly))
        val r = rig({ Fake(reply = thinkingOnly) }, { Fake() })
        load(r)
        assertEquals("جواب", r.engine.generate(null, longQuestion(), 1000) {})
        assertEquals("thinking alone is not an answer", GgufEngine.GenStep.BIGGER_CONTEXT, r.engine.lastStep)

        val all = rig({ Fake(reply = thinkingOnly) }, { Fake(reply = thinkingOnly) }, { Fake(reply = thinkingOnly) })
        load(all)
        var thrown: Throwable? = null
        try { all.engine.generate(null, longQuestion(), 1000) {} } catch (t: Throwable) { thrown = t }
        assertTrue("three thinking-only replies fail visibly: " + thrown, thrown is IllegalStateException)
        assertTrue("and the failure says that is what happened: " + thrown!!.message,
            thrown.message!!.contains("every reply was empty after its thinking was removed"))
        assertEquals("all three attempts were made", 3, all.fakes.sumOf { it.prompts.size })
    }

    @Test
    fun closing_the_engine_frees_the_native_engine() {
        val r = rig({ Fake() })
        load(r)
        r.engine.generate(null, longQuestion(3), 1000) {}
        assertFalse("still open while in use", r.first.closed)
        r.engine.close()
        assertTrue("closing the engine frees what it holds", r.first.closed)
    }

    @Test
    fun a_tier_change_or_a_cancel_stops_the_chain_before_the_model_is_opened_again() {
        var wanted = true
        val r = rig({ Fake(failures = 99) }, wanted = { wanted })
        load(r)
        wanted = false
        var thrown: Throwable? = null
        try { r.engine.generate(null, longQuestion(3), 1000) {} } catch (t: Throwable) { thrown = t }
        assertTrue("the stop must reach the caller: " + thrown, thrown is GgufEngine.Cancelled)
        assertTrue("and say why: " + thrown!!.message, thrown.message!!.contains("tier changed or the job ended"))
        assertEquals("the model is not opened a second time for a wish that was withdrawn", 1, r.opened.size)
        assertEquals("and nothing was cut", 0, r.engine.lastTrimmedChars)
    }

    @Test
    fun a_cancel_that_arrives_during_the_load_keeps_no_model() {
        var wanted = true
        var openedOnce = false
        val r = rig({ Fake(failures = 99) }, { wanted = false; Fake() }, wanted = { wanted })
        load(r)
        var thrown: Throwable? = null
        try { r.engine.generate(null, longQuestion(), 1000) {} } catch (t: Throwable) { thrown = t }
        assertTrue("the stop reaches the caller: " + thrown, thrown is GgufEngine.Cancelled)
        assertTrue("and says the load was where it stopped: " + thrown!!.message, thrown.message!!.contains("being loaded"))
        assertFalse("the old model is not put back after he rejected it", r.first.closed.not())
        var after: Throwable? = null
        try { r.engine.generate(null, longQuestion(), 1000) {} } catch (t: Throwable) { after = t }
        assertTrue("nothing is left loaded: " + after, after is IllegalStateException && after.message == "engine not loaded")
    }

    @Test
    fun the_context_ceiling_comes_from_the_memory_the_phone_reports() {
        /* Nothing here is a constant: the same engine, two different phones. */
        val tight = rig({ Fake(failures = 1) }, { Fake() }, freeRam = 400L * 1024 * 1024)
        load(tight)
        assertEquals("a phone with 400 MB available allows 2048 and no more", 2048, tight.engine.ceiling())

        val roomy = rig({ Fake(failures = 1) }, { Fake() }, freeRam = 4L * 1024 * 1024 * 1024)
        load(roomy)
        assertTrue("a phone with 4 GB available allows more than the minimum: " + roomy.engine.ceiling(), roomy.engine.ceiling() > 2048)
        assertEquals("and never more than the hard limit", GgufEngine.MAX_CTX, roomy.engine.ceiling())
    }

    @Test
    fun when_the_memory_does_not_allow_the_growth_it_fails_fast_instead_of_opening() {
        /* 300 MB available cannot hold a bigger context, so the second answer must not open an engine:
           on a phone that is how the process gets killed. */
        val r = rig(
            { Fake(failures = 1) }, { Fake() },
            freeRam = 300L * 1024 * 1024
        )
        load(r)
        assertEquals("the ceiling is the minimum context", 2048, r.engine.ceiling())
        assertEquals("جواب", r.engine.generate(null, longQuestion(), 1000) {})
        assertEquals("the answer that ran is the last one", GgufEngine.GenStep.TRIMMED_PROMPT, r.engine.lastStep)
        assertEquals("no engine was opened for a context the phone cannot hold", 1, r.opened.size)
        val reason = r.engine.lastAttemptLog.first { it.contains("bigger-context") }
        assertTrue("and it says what the phone has: " + reason, reason.contains("this phone allows 2048"))
        assertTrue("with the available memory in words: " + reason, reason.contains("MB available to the app"))
    }

    @Test
    fun a_phone_that_already_holds_the_model_can_still_grow_the_context() {
        /* The reading is the system's available memory, which already counts the loaded model as used.
           Charging the model's bytes a second time held the ceiling at 2048 on a phone with room, and
           the longer prompt then failed on the very growth this was meant to allow. */
        val available = 1_500L * 1024 * 1024
        /* Taking the 1.1 GB model off these 1.5 GB again would leave 400 MB, and 400 MB is 2048: the
           old arithmetic answered the minimum on a phone that had room. */
        assertTrue("1.5 GB available allows more than the minimum: " + ContextBudget.ceiling(available),
            ContextBudget.ceiling(available) > 2048)
        val r = rig({ Fake(failures = 1) }, { Fake() }, freeRam = available)
        load(r)
        assertEquals("the engine uses the same ceiling", ContextBudget.ceiling(available), r.engine.ceiling())
        assertEquals("جواب", r.engine.generate(null, longQuestion(), 1000) {})
        assertEquals("the longer question grew the context instead of failing", GgufEngine.GenStep.BIGGER_CONTEXT, r.engine.lastStep)
        assertEquals("one load, one reopen at the bigger context", 2, r.opened.size)
        assertTrue("and the reopen is bigger than the load", r.opened[1] > r.opened[0])
    }

    @Test
    fun when_the_memory_cannot_be_read_the_ceiling_is_the_smallest_one() {
        /* An unmeasured ceiling is not a licence to open the biggest one. */
        assertEquals("the smallest context", ContextBudget.MIN_CTX, ContextBudget.ceiling(-1L))
        assertEquals("and never the hard limit", ContextBudget.MIN_CTX, ContextBudget.ceiling(0L))
        assertTrue("a working reading is not labelled", ContextBudget.diagNote(1_500L * 1024 * 1024).isEmpty())
        assertTrue("a failed reading says so: " + ContextBudget.diagNote(-1L), ContextBudget.diagNote(-1L).contains("unread"))
        assertTrue("and the failure line says it too: " + ContextBudget.label(-1L), ContextBudget.label(-1L).contains("could not be read"))

        val r = rig({ Fake(failures = 1) }, { Fake() }, freeRam = -1L)
        load(r)
        assertEquals("the engine uses the conservative ceiling", ContextBudget.MIN_CTX, r.engine.ceiling())
    }

    @Test
    fun the_diagnostic_line_carries_the_computed_ceiling() {
        val src = File(System.getProperty("user.dir")).walk().firstOrNull { it.name == "NovaBrain.kt" && it.path.contains("localbrain") }
        assertTrue("NovaBrain.kt not found", src != null)
        val text = src!!.readText()
        val facts = text.substringAfter("fun facts()").substringBefore("private fun isUnsure")
        assertTrue("the diagnostic line must show the ceiling: " + facts.take(200), facts.contains("ctxCeil="))
        assertTrue("and it must be the computed one", facts.contains("ContextBudget.ceiling("))
        assertTrue("and it must say when the memory could not be read", facts.contains("ContextBudget.diagNote("))
    }

    @Test
    fun when_all_three_fail_it_names_every_attempt() {
        val r = rig({ Fake(failures = 99) }, { Fake(available = false) }, { Fake(available = false) })
        load(r)
        var thrown: Throwable? = null
        try { r.engine.generate(null, longQuestion(), 1000) {} } catch (t: Throwable) { thrown = t }
        assertTrue("the failure reaches the caller, not swallowed", thrown != null && thrown !is GgufEngine.Cancelled)
        val msg = thrown!!.message.orEmpty()
        assertTrue(msg, msg.contains("as-is") && msg.contains("bigger-context") && msg.contains("trimmed-prompt"))
        assertEquals("one load, one reopen that failed, one reopen at the old size that also failed", 3, r.opened.size)
    }
}
