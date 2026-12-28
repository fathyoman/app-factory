package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The reply's cost has to reach the screen unchanged. The engine reports five ints
 * (evaluated, kept, trimmed, inContext, nCtx); this holds the path from that array to the fields
 * statusJson publishes, with numbers a reader can check by hand.
 */
class BrainStatsTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun metrics(genMs: Long, raw: IntArray?) = ReplyMetrics(
        firstChunkMs = 120, totalMs = 2400, chunks = 9, chars = 640, memory = null,
        genMs = genMs, tokens = TokenCounts.of(raw), loadMs = 1500
    )

    @Test
    fun the_five_counters_keep_their_names_and_the_rate_is_evaluated_over_gen_ms() {
        /* 800 tokens evaluated in 2000 ms is 400 tokens a second. */
        val m = metrics(2000, intArrayOf(800, 3000, 120, 3800, 4096))
        assertEquals(800, m.tokens!!.evaluated)
        assertEquals(3000, m.tokens!!.kept)
        assertEquals(120, m.tokens!!.trimmed)
        assertEquals(3800, m.tokens!!.inContext)
        assertEquals(4096, m.tokens!!.nCtx)
        assertEquals(400.0, m.tokensPerSec!!, 0.0001)

        val f = BrainStatsFields.of(m)
        assertEquals(400.0, f["tokensPerSec"] as Double, 0.0001)
        assertEquals(800, f["tokensEvaluated"])
        assertEquals(3000, f["tokensKept"])
        assertEquals(120, f["tokensTrimmed"])
        assertEquals(3800, f["tokensInContext"])
        assertEquals(4096, f["nCtxReal"])
        assertEquals(2000L, f["genMs"])
        assertEquals(1500L, f["loadMs"])
        assertEquals(1620L, f["firstResponseMs"])
        assertEquals(true, f["trimmed"])
    }

    @Test
    fun a_trim_under_one_tenth_of_a_token_per_second_is_still_reported_as_a_trim() {
        /* The flag is the count, not the rate: a slow reply that trimmed must still say so. */
        /* 6 tokens over 60 s is 0.1 tokens a second: slow, and the trim still shows. */
        val f = BrainStatsFields.of(metrics(60_000, intArrayOf(6, 0, 900, 6, 512)))
        assertEquals(true, f["trimmed"])
        assertEquals(900, f["tokensTrimmed"])
        assertEquals(0.1, f["tokensPerSec"] as Double, 0.0001)
    }

    @Test
    fun a_short_or_missing_array_is_not_a_reading() {
        assertNull(TokenCounts.of(null))
        assertNull(TokenCounts.of(intArrayOf(1, 2, 3, 4)))
        assertNull(TokenCounts.of(IntArray(6)))
        assertNull(TokenCounts.of(IntArray(0)))
    }

    @Test
    fun with_no_counters_the_rate_is_zero_and_never_a_guess() {
        val m = metrics(2000, null)
        assertNull(m.tokensPerSec)
        val f = BrainStatsFields.of(m)
        assertEquals(0.0, f["tokensPerSec"] as Double, 0.0)
        assertEquals(0, f["tokensEvaluated"])
        assertEquals(0, f["tokensTrimmed"])
        assertEquals(false, f["trimmed"])
        /* The call was still timed when the engine counted nothing, so the window stays: only the
           token fields are zero, because a rate needs tokens and none were reported. */
        assertEquals(2000L, f["genMs"])
        assertEquals(0, BrainStatsFields.of(null)["tokensInContext"])
        assertEquals(0L, BrainStatsFields.of(null)["genMs"])
    }

    @Test
    fun the_manager_carries_what_the_engine_counted_and_times_the_call_itself() {
        val e = FakeEngine(stats = intArrayOf(200, 1200, 64, 1700, 2048))
        var now = 0L
        val m = LocalBrainManager(
            engineFactory = { e },
            modelFile = { TestModel.valid(tmp.root) },
            cacheDir = { tmp.root },
            freeSpaceBytes = { 5_000_000_000L },
            slot = HeavyModelSlot(),
            /* A clock that moves 250 ms per read: the generation window is a known number of ticks. */
            clock = { now += 250; now }
        )
        val r = m.generate(null, "hi")
        assertTrue(r is GenResult.Ok)
        val mt = (r as GenResult.Ok).metrics
        assertEquals(200, mt.tokens!!.evaluated)
        assertEquals(1200, mt.tokens!!.kept)
        assertEquals(64, mt.tokens!!.trimmed)
        assertEquals(1700, mt.tokens!!.inContext)
        assertEquals(2048, mt.tokens!!.nCtx)
        assertTrue("genMs must be measured, was " + mt.genMs, mt.genMs > 0)
        assertTrue("the first request must carry its model load time", mt.loadMs > 0)
        assertEquals(mt.loadMs + mt.firstChunkMs, BrainStatsFields.of(mt)["firstResponseMs"])
        assertEquals(200 * 1000.0 / mt.genMs, mt.tokensPerSec!!, 1e-9)
        assertTrue("the rate must be in the published fields",
            (BrainStatsFields.of(mt)["tokensPerSec"] as Double) > 0.0)
        val lines = m.log.all()
        assertTrue("the log must carry the rate: " + lines, lines.any { it.contains("tokPerSec=") && !it.contains("tokPerSec=-1.0") })
        assertTrue("a trim must be a line of its own: " + lines, lines.any { it.contains("context trimmed: 64 tokens") })
    }

    @Test
    fun an_engine_with_no_counters_reports_no_rate_and_no_trim_line() {
        val e = FakeEngine()
        var now = 0L
        val m = LocalBrainManager(
            engineFactory = { e },
            modelFile = { TestModel.valid(tmp.root) },
            cacheDir = { tmp.root },
            freeSpaceBytes = { 5_000_000_000L },
            slot = HeavyModelSlot(),
            clock = { now += 250; now }
        )
        val mt = (m.generate(null, "hi") as GenResult.Ok).metrics
        assertTrue("first request must measure load", mt.loadMs > 0)
        assertNull(mt.tokens)
        assertNull(mt.tokensPerSec)
        assertEquals(0.0, BrainStatsFields.of(mt)["tokensPerSec"] as Double, 0.0)
        assertTrue(m.log.all().none { it.contains("context trimmed") })
    }


    @Test
    fun a_free_storage_probe_failure_is_reported_instead_of_ignored() {
        val m = LocalBrainManager(
            engineFactory = { FakeEngine() },
            modelFile = { TestModel.valid(tmp.root) },
            cacheDir = { tmp.root },
            freeSpaceBytes = { throw IllegalStateException("StatFs denied") },
            slot = HeavyModelSlot()
        )
        val result = m.load()
        assertTrue(result is LoadResult.Failed)
        val reason = (result as LoadResult.Failed).reason
        assertTrue(reason.contains("المساحة الفاضية"))
        assertTrue(reason.contains("StatFs denied"))
        assertEquals(BrainState.ERROR, m.state)
    }

    @Test
    fun a_failed_generation_says_which_manager_answered_and_how_long_the_prompt_was() {
        /* The phone showed "llama generation failed" with no length and no budget, so a refused
           prompt and a broken engine looked the same. The message must carry both numbers. */
        val e = FakeEngine(failGenerate = IllegalStateException("llama generation failed"))
        val m = LocalBrainManager(
            engineFactory = { e },
            modelFile = { TestModel.valid(tmp.root) },
            cacheDir = { tmp.root },
            freeSpaceBytes = { 5_000_000_000L },
            slot = HeavyModelSlot()
        )
        val prompt = "س".repeat(4321)
        val r = m.generate(null, prompt)
        assertTrue(r is GenResult.Failed)
        val msg = (r as GenResult.Failed).reason
        assertTrue("the message must name the manager: " + msg, msg.contains("manager#" + m.id))
        assertTrue("the message must carry the prompt length: " + msg, msg.contains("promptChars=4321"))
        assertTrue("the message must carry the budget: " + msg, msg.contains("maxTokens="))
        assertTrue("the message must carry the state: " + msg, msg.contains("state="))
        assertTrue("two managers must not share an id", m.id != LocalBrainManager(
            engineFactory = { FakeEngine() },
            modelFile = { TestModel.valid(tmp.root, "second.litertlm") },
            cacheDir = { tmp.root },
            freeSpaceBytes = { 5_000_000_000L },
            slot = HeavyModelSlot()
        ).id)
    }
}
