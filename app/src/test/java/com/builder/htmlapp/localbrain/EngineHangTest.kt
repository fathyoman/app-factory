package com.builder.htmlapp.localbrain

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * ٣١ ديسمبر (بيان): مهلة المحرك بتكشف العطل بس — مابتحررش حجز native ومابتسمحش بنداء تاني.
 * الرسالة لازم تظهر **قبل** تحرير الحجز، والحالة تتفرّق بين «علّق» و«مشغول».
 */
class EngineHangTest {
    @get:Rule val tmp = TemporaryFolder()

    /** محرك نداؤه ما بيرجعش غير لما التست يسمح. */
    private class HangingEngine : LlmEngine {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        @Volatile var generates = 0
        @Volatile var closes = 0
        override fun load(modelPath: String, cacheDir: String?, maxTokens: Int?) {}
        override fun generate(system: String?, prompt: String, timeoutMs: Long, onChunk: (String) -> Unit): String {
            generates++
            started.countDown()
            release.await(30, TimeUnit.SECONDS)
            return "late reply"
        }
        override fun close() { closes++ }
    }

    private val model by lazy { TestModel.valid(tmp.root) }

    private fun manager(engine: LlmEngine, clock: () -> Long, slot: HeavyModelSlot) =
        LocalBrainManager(
            engineFactory = { engine },
            modelFile = { model },
            cacheDir = { tmp.root },
            freeSpaceBytes = { 5_000_000_000L },
            freeRamBytes = { -1L },
            clock = clock,
            generateTimeoutMs = 1_000L,
            slot = slot
        )

    private fun start(engine: HangingEngine, m: LocalBrainManager): Thread {
        val t = Thread { m.generate(null, "السلام") }
        t.isDaemon = true
        t.start()
        assertTrue("التوليد بدأ", engine.started.await(5, TimeUnit.SECONDS))
        return t
    }

    @Test fun hungWorkerIsReportedWhileTheSlotIsStillHeld() {
        val engine = HangingEngine()
        val slot = HeavyModelSlot()
        /* الساعة بتبدأ من ١٠٠٠ مش من صفر: صفر معناها «مفيش توليد شغال» في المدير. */
        var now = 1_000L
        val m = manager(engine, { now }, slot)
        val t = start(engine, m)
        assertTrue("الحجز محجوز والعامل شغال", slot.isHeld())

        /* جوه الميزانية: «مشغول» مش «علّق». */
        now = 1_500L
        val early = m.generate(null, "تاني")
        assertTrue(early is GenResult.Failed)
        assertEquals(FailureKind.BUSY, (early as GenResult.Failed).kind)

        /* عدّت الميزانية + السماحية والعامل ما رجعش: الرسالة فورًا، والحجز لسه محجوز. */
        now = 1_000L + 1_000L + StalledEngine.GRACE_MS + 1
        val late = m.generate(null, "تالت")
        assertTrue(late is GenResult.Failed)
        val failed = late as GenResult.Failed
        assertEquals(FailureKind.ENGINE, failed.kind)
        assertTrue("الرسالة لازم تقول إن المحرك علّق: ${failed.reason}", failed.reason.contains("علّق"))
        assertTrue("الحجز لازم يفضل محجوز", slot.isHeld())
        assertEquals("مفيش نداء native تاني", 1, engine.generates)
        assertTrue("الحالة بتقول علّق", m.isStalled(now))

        engine.release.countDown()
        t.join(5000)
    }

    @Test fun deferredUnloadIsCleanedUpInTheFinally() {
        val engine = HangingEngine()
        val slot = HeavyModelSlot()
        val m = manager(engine, { 1_000L }, slot)
        val t = start(engine, m)
        m.unload()
        assertTrue(
            "التفريغ بيتأجل مش بيتنفذ: " + m.log.all(),
            m.log.all().any { it.contains("unload deferred") }
        )
        assertEquals("المحرك مفتوح لسه للعامل", 0, engine.closes)
        assertTrue("الحجز لسه محجوز", slot.isHeld())

        engine.release.countDown()
        t.join(5000)
        assertEquals("المحرك اتقفل في finally", 1, engine.closes)
        assertEquals(BrainState.NOT_LOADED, m.state)
        assertFalse("الحجز اتحرر بعد ما العامل خلص", slot.isHeld())
        assertTrue(m.log.all().any { it.contains("unloaded after generation finished") })
    }

    @Test fun retiringManagerKeepsTheReferenceAndRetriesCleanup() {
        val engine = HangingEngine()
        val slot = HeavyModelSlot()
        var now = 1_000L
        val m = manager(engine, { now }, slot)
        val t = start(engine, m)
        m.unload()

        val retiring = RetiringManager()
        retiring.hold(m)
        assertSame("المرجع محفوظ", m, retiring.held())
        assertEquals("مشغول مش علّق", FailureKind.BUSY, retiring.refusal(now)?.kind)
        assertNull("مفيش تنظيف قبل ما العامل يخلص", retiring.cleanupFinished())

        now = 1_000L + 1_000L + StalledEngine.GRACE_MS + 1
        assertTrue(retiring.hung(now))
        val r = retiring.refusal(now)
        assertTrue("الرفض بيقول علّق: ${r?.reason}", r != null && r.reason.contains("علّق"))
        assertTrue("الحجز لسه محجوز وقت الرسالة", slot.isHeld())

        engine.release.countDown()
        t.join(5000)
        assertSame("أول تحميل جديد بيعيد المحاولة", m, retiring.cleanupFinished())
        assertNull(retiring.held())
        assertNull("مفيش إعادة تانية", retiring.cleanupFinished())
        assertFalse(slot.isHeld())
    }
}
