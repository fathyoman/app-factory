package com.builder.htmlapp.localbrain

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalBrainManagerTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun mgr(
        engine: () -> LlmEngine,
        free: Long = 5_000_000_000L,
        /* -1 = مش معروف، فبوابة الرام بتتخطى (زي ما الجهاز بيعمل لو القياس فشل). */
        ram: Long = -1L,
        model: java.io.File? = null,
        count: IntArray? = null,
        /* A slot per manager by default: the process-wide one would let one test's loaded model
           refuse the next test's. */
        slot: HeavyModelSlot = HeavyModelSlot()
    ) =
        LocalBrainManager(
            engineFactory = { count?.set(0, count[0] + 1); engine() },
            modelFile = { model ?: TestModel.valid(tmp.root) },
            cacheDir = { tmp.root },
            freeSpaceBytes = { free },
            freeRamBytes = { ram },
            slot = slot
        )

    /* ٢٩ ديسمبر (فتحي): «لو الرام مش كفية لازم يرفض، مش يحمّل وبعدين التليفون يهنّج».
       الموديل هنا ٦٠ ميجا على القرص، والرام المتاحة ١ بايت: الرفض قبل أي محاولة تحميل،
       والرسالة فيها الرقمين عشان تتصرّف. */
    @Test fun refusesToLoadWhenRamIsBelowWhatTheFileNeeds() {
        val made = IntArray(1)
        val m = mgr({ FakeEngine() }, ram = 1L, count = made)
        val r = m.load()
        assertTrue(r is LoadResult.Failed)
        assertEquals(FailureKind.OUT_OF_MEMORY, (r as LoadResult.Failed).kind)
        assertTrue("الرسالة لازم تقول الرام", r.reason.contains("not enough ram"))
        assertEquals("مفيش محاولة تحميل", 0, made[0])
        assertEquals(BrainState.ERROR, m.state)
    }

    /* نفس الملف لما الرام تكفي: بيحمّل عادي — البوابة مش بتمنع الشغل. */
    @Test fun pinnedMmapWorkingSetCanLoadWhenMappedFileIsLargerThanFreeRam() {
        val model = TestModel.valid(tmp.root)
        val manager = LocalBrainManager(
            engineFactory = { FakeEngine() },
            modelFile = { model },
            cacheDir = { tmp.root },
            freeSpaceBytes = { 5_000_000_000L },
            freeRamBytes = { 2_000_000_000L },
            check = { ModelFileCheck.Result(true, "test pinned GGUF") },
            mmapWeights = true,
            mmapNeedBytes = { 1L shl 30 },
            slot = HeavyModelSlot()
        )
        val result = manager.load()
        assertTrue("ملف الأوزان ممكن يكون أكبر من الرام الفاضية مع mmap: $result", result is LoadResult.Ok)
        assertEquals(BrainState.READY, manager.state)
    }

    @Test fun loadsWhenRamCoversTheFile() {
        val made = IntArray(1)
        val m = mgr({ FakeEngine() }, ram = 4_000_000_000L, count = made)
        val r = m.load()
        assertTrue(r is LoadResult.Ok)
        assertEquals(1, made[0])
    }

    @Test fun constructingDoesNotLoadTheModel() {
        val made = IntArray(1)
        val m = mgr({ FakeEngine() }, count = made)
        assertEquals(BrainState.NOT_LOADED, m.state)
        assertEquals(0, made[0])
    }

    @Test fun loadsOnDemandOnFirstMessageAndNotAgain() {
        val made = IntArray(1)
        val e = FakeEngine()
        val m = mgr({ e }, count = made)
        val r1 = m.generate(null, "hi")
        assertTrue(r1 is GenResult.Ok)
        assertEquals("hello from fake gemma", (r1 as GenResult.Ok).text)
        m.generate(null, "again")
        assertEquals(1, made[0])
        assertEquals(1, e.loads)
        assertEquals(2, e.generates)
        assertEquals(BrainState.READY, m.state)
        assertTrue(r1.metrics.chunks > 1)
    }

    @Test fun closeAndReload() {
        val engines = ArrayList<FakeEngine>()
        val m = mgr({ FakeEngine().also { engines.add(it) } })
        m.generate(null, "one")
        m.unload()
        assertEquals(BrainState.NOT_LOADED, m.state)
        assertEquals(1, engines[0].closes)
        assertTrue(m.generate(null, "two") is GenResult.Ok)
        assertEquals(2, engines.size)
        assertEquals(BrainState.READY, m.state)
    }

    @Test fun loadFailureSetsErrorAndClosesEngine() {
        val e = FakeEngine(failLoad = RuntimeException("boom"))
        val m = mgr({ e })
        val r = m.load()
        assertTrue(r is LoadResult.Failed)
        assertEquals(FailureKind.ENGINE, (r as LoadResult.Failed).kind)
        assertEquals(BrainState.ERROR, m.state)
        assertEquals(1, e.closes)
        assertEquals(1, m.failureCount)
    }

    @Test fun outOfMemoryDuringLoadIsHandled() {
        val m = mgr({ FakeEngine(failLoad = OutOfMemoryError("x")) })
        val r = m.load() as LoadResult.Failed
        assertEquals(FailureKind.OUT_OF_MEMORY, r.kind)
        assertEquals(BrainState.ERROR, m.state)
    }

    @Test fun insufficientStorageBlocksLoadBeforeEngineStarts() {
        val made = IntArray(1)
        val m = mgr({ FakeEngine() }, free = 10L * 1024 * 1024, count = made)
        val r = m.load() as LoadResult.Failed
        assertEquals(FailureKind.STORAGE, r.kind)
        assertEquals(0, made[0])
    }

    @Test fun missingOrBadModelFileIsRejected() {
        val missing = java.io.File(tmp.root, "nope.litertlm")
        assertEquals(FailureKind.MODEL_FILE, (mgr({ FakeEngine() }, model = missing).load() as LoadResult.Failed).kind)
        val bad = tmp.newFile("bad.litertlm"); bad.writeBytes(ByteArray(100))
        assertFalse(ModelFileCheck.check(bad).ok)
        val garbage = java.io.File(tmp.root, "garbage.litertlm")
        java.io.RandomAccessFile(garbage, "rw").use { it.setLength(60L * 1024 * 1024) }
        assertEquals("not a LiteRT-LM file (bad header)", ModelFileCheck.check(garbage).reason)
        assertTrue(ModelFileCheck.check(TestModel.valid(tmp.root, "ok.litertlm")).ok)
    }

    @Test fun generationErrorDoesNotCrashAndKeepsEngine() {
        val m = mgr({ FakeEngine(failGenerate = IllegalStateException("bad")) })
        assertTrue(m.generate(null, "x") is GenResult.Failed)
        assertEquals(BrainState.READY, m.state)
        assertNotNull(m.lastError)
    }

    /* ---- موديل تقيل واحد بس في نفس الوقت (بند الأمان 8) ---- */

    @Test fun aSecondHeavyModelIsRefusedWhileTheFirstIsLoaded() {
        /* The second load is the one that runs the phone out of memory, so it is refused with a
           sentence instead of being attempted. */
        val shared = HeavyModelSlot()
        val first = mgr({ FakeEngine() }, slot = shared)
        assertTrue(first.generate(null, "hi") is GenResult.Ok)
        val second = LocalBrainManager(
            engineFactory = { FakeEngine() },
            modelFile = { TestModel.valid(tmp.root, "second.litertlm") },
            cacheDir = { tmp.root },
            freeSpaceBytes = { 5_000_000_000L },
            slot = shared,
            slotName = "موديل الأوامر المحلي"
        )
        val r = second.load() as LoadResult.Failed
        assertEquals(FailureKind.BUSY, r.kind)
        assertTrue("the reason must name what is loaded: " + r.reason, r.reason.contains("دماغ نوفا"))
        assertTrue("the reason must say the second model was not started: " + r.reason,
            r.reason.contains("موديل تقيل شغال"))
        /* الرفض ده فشل بسبب، مش «ما بدأش»: الحالة بتتسجّل ERROR ورسالتها هي السبب، عشان الشاشة
           تقول السبب بدل ما تفضل تقرا NOT_LOADED وتقول «المحرك ما بدأش» للأبد. */
        assertEquals(BrainState.ERROR, second.state)
        assertEquals(0, second.failureCount)
        /* Once the first model is unloaded the slot is free again. */
        first.unload()
        assertTrue(second.load() is LoadResult.Ok)
    }

    @Test fun aFailedLoadDoesNotKeepTheSlot() {
        /* One bad file must not refuse every heavy model for the rest of the session. */
        val shared = HeavyModelSlot()
        val bad = mgr({ FakeEngine(failLoad = RuntimeException("boom")) }, slot = shared)
        assertTrue(bad.load() is LoadResult.Failed)
        assertFalse("a failed load holds no model", shared.isHeld())
    }

    @Test fun theSameManagerCanLoadAgainAfterUnload() {
        val shared = HeavyModelSlot()
        val m = mgr({ FakeEngine() }, slot = shared)
        assertTrue(m.generate(null, "one") is GenResult.Ok)
        m.unload()
        assertFalse(shared.isHeld())
        assertTrue(m.generate(null, "two") is GenResult.Ok)
        assertTrue(shared.isHeld())
    }

    @Test fun aRefusedLoadIsAFailureNotAnEngineThatNeverStarted() {
        /* الرفض من موديل تاني كان بيسيب الحالة NOT_LOADED: الشاشة تقراها وتقول «المحرك ما بدأش»،
           والحقيقة إنه اترفض بسبب. الحالتين مختلفتين ولازم يبانوا مختلفين. */
        val slot = HeavyModelSlot()
        val other = mgr({ FakeEngine() }, slot = slot)
        assertTrue(other.generate(null, "hi") is GenResult.Ok)   // بياخد السلوت
        val second = mgr({ FakeEngine() }, slot = slot)
        val r = second.generate(null, "hi")
        assertTrue(r is GenResult.Failed)
        assertEquals(FailureKind.BUSY, (r as GenResult.Failed).kind)
        assertEquals(BrainState.ERROR, second.state)
        assertNotNull(second.lastError)
    }

    @Test fun unsupportedChatTemplateMovesManagerToError() {
        val m = mgr({ FakeEngine(failGenerate = IllegalStateException("قالب محادثة الموديل ده مش مدعوم في نسخة llama.cpp الحالية")) })
        assertTrue(m.generate(null, "hello") is GenResult.Failed)
        assertEquals(BrainState.ERROR, m.state)
        assertTrue(m.lastError.orEmpty().contains("قالب محادثة الموديل ده مش مدعوم"))
    }

    @Test fun unloadDuringGenerationIsDeferredUntilTheEngineReturns() {
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val closes = java.util.concurrent.atomic.AtomicInteger(0)
        val engine = object : LlmEngine {
            override fun load(modelPath: String, cacheDir: String?, maxTokens: Int?) {}
            override fun generate(system: String?, prompt: String, timeoutMs: Long, onChunk: (String) -> Unit): String {
                entered.countDown()
                release.await()
                return "done"
            }
            override fun close() { closes.incrementAndGet() }
            override fun lastStats(): IntArray? = null
        }
        val m = mgr({ engine })
        val thread = Thread { m.generate(null, "wait") }
        thread.start()
        assertTrue("التوليد ما بدأش", entered.await(3, java.util.concurrent.TimeUnit.SECONDS))
        m.unload()
        assertEquals("المحرك اتقفل أثناء التوليد", 0, closes.get())
        release.countDown()
        thread.join(3000)
        assertTrue("خيط التوليد لسه شغال", !thread.isAlive)
        assertEquals(1, closes.get())
        assertEquals(BrainState.NOT_LOADED, m.state)
    }

}
