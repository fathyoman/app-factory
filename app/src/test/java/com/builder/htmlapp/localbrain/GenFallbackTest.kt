package com.builder.htmlapp.localbrain

import com.builder.htmlapp.engine.LlamaEngine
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
 * said out loud. These tests check what reached the engine, not just that generation started.
 */
class GenFallbackTest {

    @Rule @JvmField val tmp = TemporaryFolder()

    /** Fails [failures] times, then answers. Keeps every prompt and budget it was handed. */
    private class Fake(var failures: Int, private val available: Boolean = true) : LlamaEngine {
        val prompts = ArrayList<String>()
        val budgets = ArrayList<Int>()
        override fun isAvailable() = available
        override fun generate(prompt: String, maxTokens: Int): String {
            prompts.add(prompt)
            budgets.add(maxTokens)
            if (failures > 0) { failures--; throw IllegalStateException("llama generation failed") }
            return "جواب"
        }
    }

    private class Rig(val engine: GgufEngine, val opened: MutableList<Int>, val fakes: MutableList<Fake>) {
        val first: Fake get() = fakes.first()
        val reopened: List<Fake> get() = fakes.drop(1)
    }

    private fun rig(failures: Int, reopenAvailable: Boolean = true, reopenFailures: Int = 0, wanted: () -> Boolean = { true }): Rig {
        val opened = ArrayList<Int>()
        val fakes = ArrayList<Fake>()
        val e = GgufEngine(
            pin = BrainPins.SMALL,
            create = { _: File, ctx: Int, _: Int, _: (File) -> Boolean ->
                val f = if (fakes.isEmpty()) Fake(failures) else Fake(reopenFailures, reopenAvailable)
                fakes.add(f)
                opened.add(ctx)
                f
            },
            log = { },
            stillWanted = wanted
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
        val r = rig(failures = 0)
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
        val r = rig(failures = 1)
        load(r)
        val question = longQuestion()
        assertEquals("جواب", r.engine.generate(null, question, 1000) {})
        assertEquals(GgufEngine.GenStep.BIGGER_CONTEXT, r.engine.lastStep)
        val full = r.first.prompts[0]
        val need = r.engine.needCtxFor(full, 512)
        assertTrue("the context must grow past 2048 for this question: " + need, need > 2048)
        assertEquals("opened once to load, once at the size the question needs", listOf(2048, need), r.opened)
        assertEquals("the whole question again, nothing dropped", full, r.reopened[0].prompts[0])
        assertEquals("nothing was cut", 0, r.engine.lastTrimmedChars)
        assertEquals("only the first attempt is on the record", 1, r.engine.lastAttemptLog.size)
    }

    @Test
    fun only_the_last_attempt_cuts_and_it_says_exactly_what_it_cut() {
        val r = rig(failures = 1, reopenAvailable = false)
        load(r)
        val question = longQuestion()
        assertEquals("جواب", r.engine.generate(null, question, 1000) {})
        assertEquals(GgufEngine.GenStep.TRIMMED_PROMPT, r.engine.lastStep)
        val kept = r.first.prompts.last()
        assertTrue("the system turn is kept", kept.startsWith("<|im_start|>system"))
        assertTrue("the newest line is kept whole", kept.contains("سطر رقم 200"))
        assertFalse("the oldest line is gone", kept.contains("سطر رقم 1:"))
        assertTrue("what was cut is a measured number, not a claim", r.engine.lastTrimmedChars > 0)
        val line = r.engine.lastAttemptLog.first { it.contains("trimmed-prompt") }
        assertTrue("the line names the characters it dropped: " + line, line.contains("dropped " + r.engine.lastTrimmedChars + " chars"))
        assertTrue("and the lines: " + line, line.contains(" lines, kept "))
    }

    @Test
    fun a_tier_change_or_a_cancel_stops_the_chain_before_the_model_is_opened_again() {
        var wanted = true
        val r = rig(failures = 99, wanted = { wanted })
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
    fun when_all_three_fail_it_names_every_attempt() {
        val r = rig(failures = 99, reopenAvailable = false)
        load(r)
        var thrown: Throwable? = null
        try { r.engine.generate(null, longQuestion(), 1000) {} } catch (t: Throwable) { thrown = t }
        assertTrue("the failure reaches the caller, not swallowed", thrown != null && thrown !is GgufEngine.Cancelled)
        val msg = thrown!!.message.orEmpty()
        assertTrue(msg, msg.contains("as-is") && msg.contains("bigger-context") && msg.contains("trimmed-prompt"))
        /* The reopen was tried once and came back unusable, so the trimmed attempt ran on the engine
           that was still open: two calls there, one reopen that never got to call. */
        assertEquals("two calls on the engine that was open", 2, r.first.prompts.size)
        assertEquals("one reopen was tried", 1, r.opened.size - 1)
    }
}
