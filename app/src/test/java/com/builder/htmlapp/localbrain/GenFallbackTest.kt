package com.builder.htmlapp.localbrain

import com.builder.htmlapp.engine.LlamaEngine
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * A generation that fails has three attempts, in order, one at a time: the plain call (the native
 * side trims the oldest prompt tokens), then fewer tokens, then a bigger context. Each one hands off
 * only when the engine says it failed, and the log says which one answered.
 */
class GenFallbackTest {

    @org.junit.Rule @JvmField val tmp = TemporaryFolder()

    /** Fails [failures] times, then answers. Records the token budget of every call. */
    private class Flaky(var failures: Int) : LlamaEngine {
        val budgets = ArrayList<Int>()
        var calls = 0
        override fun isAvailable() = true
        override fun generate(prompt: String, maxTokens: Int): String {
            calls++
            budgets.add(maxTokens)
            if (failures > 0) { failures--; throw IllegalStateException("llama generation failed") }
            return "جواب"
        }
    }

    /**
     * [reopenFails] decides what the engine does when attempt 3 opens it again: the case where the
     * bigger context is the fix, and the case where nothing works.
     */
    private fun engine(failures: Int, created: ArrayList<Int> = ArrayList(), reopenFails: Int = 0): Pair<GgufEngine, Flaky> {
        val flaky = Flaky(failures)
        val e = GgufEngine(
            pin = BrainPins.SMALL,
            create = { _: File, ctx: Int, _: Int, _: (File) -> Boolean ->
                created.add(ctx)
                if (created.size == 1) flaky else Flaky(reopenFails)
            },
            log = { }
        )
        return e to flaky
    }

    private fun loaded(e: GgufEngine) {
        val f = File(tmp.root, "model.gguf").apply { writeText("x") }
        e.load(f.absolutePath, tmp.root.absolutePath, 512)
    }

    @Test
    fun the_plain_call_answers_first_and_nothing_else_runs() {
        val (e, flaky) = engine(failures = 0)
        loaded(e)
        assertEquals("جواب", e.generate(null, "سؤال", 1000) {})
        assertEquals(GgufEngine.GenStep.TRIMMED_PROMPT, e.lastStep)
        assertEquals("one call only", 1, flaky.calls)
        assertTrue("no attempt may be recorded as failed: " + e.lastAttemptLog, e.lastAttemptLog.isEmpty())
    }

    @Test
    fun when_the_plain_call_fails_the_second_attempt_runs_with_fewer_tokens() {
        val (e, flaky) = engine(failures = 1)
        loaded(e)
        assertEquals("جواب", e.generate(null, "سؤال", 1000) {})
        assertEquals(GgufEngine.GenStep.FEWER_TOKENS, e.lastStep)
        assertEquals("two calls, one after the other", 2, flaky.calls)
        assertEquals("the second attempt asks for half the tokens", 256, flaky.budgets[1])
        assertEquals("the first failure is on the record", 1, e.lastAttemptLog.size)
        assertTrue(e.lastAttemptLog[0].contains("attempt 1 (trimmed-prompt) failed"))
    }

    @Test
    fun when_both_fail_the_third_attempt_reopens_with_a_bigger_context() {
        val created = ArrayList<Int>()
        val (e, _) = engine(failures = 2, created = created)
        loaded(e)
        assertEquals("جواب", e.generate(null, "سؤال", 1000) {})
        assertEquals(GgufEngine.GenStep.BIGGER_CONTEXT, e.lastStep)
        assertEquals("the engine is opened twice: once to load, once bigger", listOf(2048, 3072), created)
        assertEquals(3072, e.nCtxNow)
        assertEquals("both earlier attempts are on the record", 2, e.lastAttemptLog.size)
    }

    @Test
    fun when_all_three_fail_it_says_so_and_names_every_attempt() {
        val created = ArrayList<Int>()
        val (e, _) = engine(failures = 99, created = created, reopenFails = 99)
        loaded(e)
        var thrown: Throwable? = null
        try { e.generate(null, "سؤال", 1000) {} } catch (t: Throwable) { thrown = t }
        assertTrue("the failure must reach the caller, not be swallowed", thrown != null)
        assertTrue("it must name all three: " + thrown!!.message,
            thrown.message!!.contains("trimmed-prompt") && thrown.message!!.contains("fewer-tokens") &&
                thrown.message!!.contains("bigger-context"))
        /* Attempt 3 runs on the reopened engine, so the engine is opened exactly twice: once to load,
           once with the bigger context. */
        assertEquals("the context was raised once, not twice", listOf(2048, 3072), created)
        assertEquals(3, e.lastAttemptLog.size)
    }
}
