package com.builder.htmlapp.localbrain

import java.io.File

enum class BrainState { NOT_LOADED, LOADING, READY, ERROR }

sealed class LoadResult {
    data class Ok(val metrics: LoadMetrics?) : LoadResult()
    data class AlreadyLoaded(val dummy: Boolean = true) : LoadResult()
    data class Failed(val reason: String, val kind: FailureKind) : LoadResult()
}

enum class FailureKind { MODEL_FILE, STORAGE, OUT_OF_MEMORY, ENGINE, BUSY }

sealed class GenResult {
    data class Ok(val text: String, val metrics: ReplyMetrics) : GenResult()
    data class Failed(val reason: String, val kind: FailureKind) : GenResult()
}

/**
 * Owns one on-device Gemma engine. Nothing loads at construction. [load] is called on demand,
 * on a background thread, and does nothing if the engine is already ready (no reload per message).
 * Errors never escape: they set state ERROR and come back as results.
 */
class LocalBrainManager(
    private val engineFactory: () -> LlmEngine,
    private val modelFile: () -> File,
    private val cacheDir: () -> File?,
    private val freeSpaceBytes: () -> Long,
    /**
     * الرام المتاحة على الجهاز دلوقت. -1 = مش معروف، والبوابة بتتخطى بدل ما تخترع رقم.
     * (٢٩ ديسمبر، فتحي: «لو الرام مش كفية لازم يرفض، مش يحمّل وبعدين التليفون يهنّج».)
     */
    private val freeRamBytes: () -> Long = { -1L },
    private val memoryProbe: MemoryProbe? = null,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    val log: BrainLog = BrainLog(),
    private val minFreeBytes: Long = DEFAULT_MIN_FREE_BYTES,
    private val maxTokens: Int? = DEFAULT_MAX_TOKENS,
    private val generateTimeoutMs: Long = 120_000L,
    /** Which file format this manager accepts. Default is the LiteRT-LM header; the GGUF brain passes [GgufCheck]. */
    private val check: (File) -> ModelFileCheck.Result = { ModelFileCheck.check(it) },
    /**
     * The one-heavy-model-at-a-time slot this manager reserves from. Default is the process-wide
     * one: a second heavy model on the same phone is an out-of-memory crash, not a slow answer.
     * Tests pass their own so one test's loaded model cannot refuse the next test's.
     */
    private val slot: HeavyModelSlot = HeavyModelSlot.process,
    /** What this manager is called in the refusal message. */
    private val slotName: String = "دماغ نوفا",
    /** True only when the engine memory-maps GGUF weights; LiteRT-LM remains resident-gated. */
    private val mmapWeights: Boolean = false,
    private val mmapContextTokens: Int = GgufRam.RUN_CONTEXT,
    /** Model-specific mapped working-set estimate; used only for a pinned, known architecture. */
    private val mmapNeedBytes: ((File) -> Long?)? = null
) {
    companion object {
        private val ids = java.util.concurrent.atomic.AtomicInteger(0)
        private fun nextId(): Int = ids.incrementAndGet()

        /** Room for the engine's cache files on top of the model itself. */
        const val DEFAULT_MIN_FREE_BYTES = 300L * 1024 * 1024

        /**
         * رام زيادة فوق حساب الموديل: محمّل المكتبة وجداوله وبفر الإدخال.
         * الحساب اللي جوه [GgufRam.estimate] بيغطي الأوزان + KV + بفر الحساب؛ ده اللي فوقهم.
         */
        const val RAM_HEADROOM_BYTES = 128L * 1024 * 1024
        const val DEFAULT_MAX_TOKENS = 1280
    }

    /**
     * Which manager this is. Two managers can exist in one session (a tier change builds a new one),
     * and a failure logged without this number could not be tied to the engine that produced it.
     */
    val id: Int = nextId()

    /** This manager's own claim on [slot]: the same manager may re-reserve, a different one may not. */
    private val slotKey: String = slotName + "#" + id

    private val lock = Any()
    @Volatile private var engine: LlmEngine? = null
    @Volatile var state: BrainState = BrainState.NOT_LOADED
        private set
    @Volatile var lastError: String? = null
    /** نوع آخر فشل تحميل — GgufBrain بيستخدمه عشان مدير فشل بالذاكرة مايتفضلش موجود. */
    @Volatile var lastFailureKind: FailureKind? = null
        private set
    @Volatile var lastLoadMetrics: LoadMetrics? = null
        private set
    @Volatile var lastReplyMetrics: ReplyMetrics? = null
        private set
    @Volatile var failureCount: Int = 0
        private set
    @Volatile private var generating = false
    @Volatile private var unloadPending = false
    /** When the running generation started, in [clock]'s units. 0 = nothing running. */
    @Volatile private var genStartedAt = 0L

    val isReady: Boolean get() = state == BrainState.READY

    /** A native generation is running now: its call has not returned. */
    val isGenerating: Boolean get() = generating

    /** A generation that outlived its budget + grace: the native call never came back. */
    fun isStalled(now: Long = clock()): Boolean =
        generating && StalledEngine.stalled(genStartedAt, now, generateTimeoutMs)

    /** The sentence to show for a hung worker; null when none is hung. */
    fun stalledMessage(now: Long = clock()): String? =
        if (isStalled(now)) StalledEngine.message(now - genStartedAt) else null

    /** When the running generation started, in [clock]'s units; 0 when nothing runs. */
    fun generationStartedAt(): Long = genStartedAt

    /**
     * الـbackend اللي المحرك شغّال عليه فعلًا. "none" لما مفيش محرك محمّل — ودي حالة مختلفة عن
     * "CPU"، والشاشة لازم تفرّق بينهم بدل ما تفترض إن الكارت شغّال.
     */
    /**
     * الرام اللي الموديل ده محتاجها. GGUF: من رأس الملف نفسه (طبقات/رؤوس/سياق) مش من الجدول.
     * غيره (أو رأس مش مقروء): حجم الملف على القرص + ١٠٪. الاتنين عليهم هامش المحمّل.
     */
    private fun ramNeedBytes(file: File): Long {
        if (mmapWeights) {
            val pinnedEstimate = try { mmapNeedBytes?.invoke(file) } catch (_: Throwable) { null }
            if (pinnedEstimate != null && pinnedEstimate > 0L) return pinnedEstimate
        }
        val meta = try { GgufMeta.read(file) } catch (t: Throwable) { null }
        if (meta != null) {
            val est = try { GgufRam.estimate(meta) } catch (t: Throwable) { null }
            if (est != null) {
                if (mmapWeights) {
                    return GgufRam.mmapRequirement(meta, mmapContextTokens) ?: (est.totalBytes + RAM_HEADROOM_BYTES)
                }
                return est.totalBytes + RAM_HEADROOM_BYTES
            }
        }
        val onDisk = try { file.length() } catch (t: Throwable) { 0L }
        if (onDisk <= 0L) return 0L
        return (onDisk * 11L / 10L) + RAM_HEADROOM_BYTES
    }

    /**
     * «وقف» وصل قبل ما فيه محرك يوصله.
     *
     * التحميل البارد على الجهاز بياخد ثواني، والزرار بيبان في الوقت ده بالظبط، و`engine` مش
     * بيتحط غير بعد ما التحميل يخلص. العلم ده في المدير عشان الإلغاء مايضيعش في النافذة دي.
     */
    @Volatile private var cancelRequested: Boolean = false

    /**
     * «وقف»: بيقطع التوليد الجاري في المحرك الشغال.
     *
     * كان بيوقف انتظار الصفحة بس، والتوليد على الجهاز بيكمّل — ومع محرك LiteRT-LM مفيش حتى
     * تذكرة، فزرار «وقف» ماكانش بيلغي حاجة خالص (٣١ ديسمبر).
     */
    fun cancel() {
        /* العلم في الحالتين: المحرك موجود (بيقطع الديكود) أو لسه بيحمّل (بيتفحص بعد التحميل). */
        cancelRequested = true
        try { engine?.requestCancel() } catch (_: Throwable) { }
    }

    fun backendInUse(): String = when (val e = engine) {
        is LiteRtLmEngine -> e.backendInUse
        is GgufEngine -> e.backendInUse
        else -> "none"
    }

    fun load(): LoadResult {
        synchronized(lock) {
            if (state == BrainState.READY && engine != null) return LoadResult.AlreadyLoaded()
            if (state == BrainState.ERROR && lastError.orEmpty().contains("قالب محادثة الموديل ده مش مدعوم")) {
                return LoadResult.Failed(lastError.orEmpty(), FailureKind.ENGINE)
            }
            if (generating) {
                /* العامل لسه شغال: «مشغول» أو «علّق». التفرقة مقاسة بالميزانية والسماحية، مش
                   بالانطباع — والرسالة بتظهر والحجز لسه محجوز (بيان، ٣١ ديسمبر). */
                val now = clock()
                if (StalledEngine.stalled(genStartedAt, now, generateTimeoutMs)) {
                    val msg = StalledEngine.message(now - genStartedAt)
                    lastError = msg
                    log.add(msg)
                    return LoadResult.Failed(msg, FailureKind.ENGINE)
                }
                return LoadResult.Failed("busy with another reply", FailureKind.BUSY)
            }
            /* Before anything expensive: the second heavy model is what turns a slow phone into an
               OOM. The state stays NOT_LOADED (this manager never started), and the reason is a
               sentence the screen can show. */
            if (!slot.tryReserve(slotKey, slotName)) {
                val msg = HeavyModelSlot.busyMessage(slot.holderLabel() ?: "موديل تاني")
                /* الحالة كانت بتفضل NOT_LOADED على الرفض ده: الشاشة تقرا NOT_LOADED وتقول «المحرك
                   ما بدأش» وهي الحقيقة إنه اترفض. الرفض فشل، ولازم يتسجّل فشل بسبب. */
                lastError = msg
                state = BrainState.ERROR
                log.add("REFUSED [BUSY] $msg")
                return LoadResult.Failed(msg, FailureKind.BUSY)
            }
            state = BrainState.LOADING
            lastError = null
            val file = try { modelFile() } catch (t: Throwable) {
                return fail("مش قادر أحدد مكان ملف الموديل: ${t.javaClass.simpleName}: ${t.message.orEmpty().take(160)}", FailureKind.MODEL_FILE)
            }
            val verdict = try { check(file) } catch (t: Throwable) {
                return fail("فشل التحقق من ملف الموديل: ${t.javaClass.simpleName}: ${t.message.orEmpty().take(160)}", FailureKind.MODEL_FILE)
            }
            if (!verdict.ok) return fail("model file: ${verdict.reason}", FailureKind.MODEL_FILE)
            val free = try { freeSpaceBytes() } catch (t: Throwable) {
                return fail("مش قادر أقيس المساحة الفاضية قبل تحميل الموديل: ${t.javaClass.simpleName}: ${t.message.orEmpty().take(160)}", FailureKind.STORAGE)
            }
            if (free < 0L) return fail("مش قادر أحدد المساحة الفاضية قبل تحميل الموديل", FailureKind.STORAGE)
            if (free < minFreeBytes) {
                return fail("not enough free storage: $free bytes free, $minFreeBytes needed", FailureKind.STORAGE)
            }
            /* الرام قبل التحميل، مش بعده: تحميل موديل مش داخل رام التليفون بيخلص بـOOM أو بهنجة،
               والاتنين أسوأ من «مش هينفع، اختار موديل أصغر» قبل ما نبدأ. الرقم من رأس الملف
               اللي اتنزّل فعلًا ([GgufMeta] + [GgufRam])، ومش من تقديرات الجدول. */
            val freeRam = try { freeRamBytes() } catch (t: Throwable) { -1L }
            if (freeRam > 0L) {
                val needRam = try { ramNeedBytes(file) } catch (t: Throwable) { 0L }
                if (needRam > 0L && needRam > freeRam) {
                    return fail(
                        "not enough ram: needs $needRam bytes, $freeRam free " +
                            "(need ${needRam / (1024 * 1024)}MB, free ${freeRam / (1024 * 1024)}MB)",
                        FailureKind.OUT_OF_MEMORY
                    )
                }
            }
            var e: LlmEngine? = null
            try {
                val before = safeMemory()
                val t0 = clock()
                e = engineFactory()
                /* The engine that reserves the heavy-model slot itself must reserve it as THIS
                   manager: the manager already holds the slot for this model, and an engine that
                   reserved under a name of its own would be refused by its own manager (23 December:
                   «فيه موديل تقيل شغال (دماغ نوفا)» على أول سؤال في الوضع بدون نت). */
                (e as? SlotBound)?.bindSlot(slotKey)
                e.load(file.absolutePath, cacheDir()?.absolutePath, maxTokens)
                val ms = clock() - t0
                engine = e
                val m = LoadMetrics(ms, before, safeMemory())
                lastLoadMetrics = m
                state = BrainState.READY
                log.add("manager#$id load ok in $ms ms; pss=${m.after?.pssKb}kB heap=${m.after?.javaHeapUsedKb}kB")
                return LoadResult.Ok(m)
            } catch (c: EngineCancelled) {
                /* «وقف» أثناء التحميل فعل صاحبه، مش عطل: مفيش عدّاد أعطال، ومفيش رسالة إنجليزية،
                   والحالة ترجع NOT_LOADED مش ERROR — عشان التحميل الجاي مايتقفلش في وشه.
                   الحجز بيتفك زي أي فشل تحميل: مفيش موديل اتحمّل، فمفيش حاجة تتحجز. */
                closeQuietly(e)
                slot.release(slotKey)
                engine = null
                state = BrainState.NOT_LOADED
                log.add("load cancelled by the owner")
                return LoadResult.Failed("اتوقف.", FailureKind.ENGINE)
            } catch (t: OutOfMemoryError) {
                closeQuietly(e)
                val m = safeMemory()
                /* الأرقام جنب الرسالة: من غيرها «مش كفاية رام» مش قابلة للتصرف ولا للتصديق. */
                val why = "out of memory while loading" +
                    (if (m != null) " (pss=${m.pssKb}kB heap=${m.javaHeapUsedKb}kB freeSpaceReported=${free}B)" else "")
                return fail(why, FailureKind.OUT_OF_MEMORY)
            } catch (t: Throwable) {
                closeQuietly(e)
                return fail("engine load failed: ${t.javaClass.simpleName}: ${t.message.orEmpty().take(200)}", FailureKind.ENGINE)
            }
        }
    }

    /** Loads if needed, then generates. [onChunk] receives streamed pieces when the runtime streams. */
    /**
     * Loads if needed, then generates. [raw] sends [prompt] as the model's own text, with no chat
     * template applied (the Qwen tool loop builds the whole conversation itself).
     */
    fun generate(system: String?, prompt: String, onChunk: (String) -> Unit = {}, raw: Boolean = false): GenResult {
        /* حدود الطلب: التصفير قبل التحميل، عشان إلغاء جاي أثناء التحميل مايتلغيش.
           وبشرط إن مفيش توليد شغال: طلب تاني بيبدأ والتوليد الأول لسه شغال كان بيصفّر العلمين
           قبل ما `load()` ترد عليه BUSY، فالتوليد الأول لو اتقطع يقرا false ويرجّع نص مقطوع
           كأنه رد كامل (٣١ ديسمبر). */
        if (!isGenerating) {
            cancelRequested = false
            try { engine?.beginRequest() } catch (_: Throwable) { }
        }
        val loaded = load()
        if (loaded is LoadResult.Failed) return GenResult.Failed(loaded.reason, loaded.kind)
        /* إلغاء جه أثناء التحميل (المحرك ماكانش موجود عشان توصله): بيتقال هنا قبل أي توليد. */
        if (cancelRequested) {
            log.add("generation cancelled by the owner during load")
            return GenResult.Failed("اتوقف.", FailureKind.ENGINE)
        }
        /* The first-token clock below starts after load(). Keep the model-open time separately so
           firstResponseMs can include it on the first local answer instead of hiding that delay. */
        val loadMs = (loaded as? LoadResult.Ok)?.metrics?.loadMs ?: 0L
        val e: LlmEngine
        synchronized(lock) {
            e = engine ?: return GenResult.Failed("engine not available", FailureKind.ENGINE)
            if (generating) {
                /* مهلة المحرك بتنهي **الانتظار**، مش النداء الأصلي. لو عدّت الميزانية + سماحية،
                   العامل علّق: بنقولها للمستخدم فورًا، من غير تحرير للحجز ومن غير نداء native تاني
                   (بيان، ٣١ ديسمبر). «فيه موديل تاني شغال» حالة مختلفة ورسالتها مختلفة. */
                val now = clock()
                if (StalledEngine.stalled(genStartedAt, now, generateTimeoutMs)) {
                    val msg = StalledEngine.message(now - genStartedAt)
                    lastError = msg
                    log.add(msg)
                    return GenResult.Failed(msg, FailureKind.ENGINE)
                }
                return GenResult.Failed("busy with another reply", FailureKind.BUSY)
            }
            generating = true
            genStartedAt = clock()
        }
        try {
            val t0 = clock()
            var first = -1L
            var chunks = 0
            /* A clock around the generation call itself: the token rate is what the model did, not
               what loading or the memory probe did. */
            val g0 = clock()
            val sink: (String) -> Unit = { piece ->
                if (first < 0) first = clock() - t0
                chunks++
                onChunk(piece)
            }
            val text = if (raw) {
                e.generateRaw(prompt, generateTimeoutMs, sink)
                    ?: throw IllegalStateException("this engine has no ready-prompt path")
            } else e.generate(system, prompt, generateTimeoutMs, sink)
            val genMs = clock() - g0
            val total = clock() - t0
            val m = ReplyMetrics(if (first < 0) total else first, total, chunks, text.length, safeMemory(),
                genMs, TokenCounts.of(e.lastStats()), loadMs)
            lastReplyMetrics = m
            val rate = m.tokensPerSec?.let { Math.round(it * 10.0) / 10.0 } ?: -1.0
            log.add("reply ok: first=${m.firstChunkMs}ms total=${m.totalMs}ms gen=${genMs}ms chars=${m.chars} chunks=${m.chunks}" +
                " tok=${m.tokens?.evaluated ?: -1} tokPerSec=$rate kept=${m.tokens?.kept ?: -1} trimmed=${m.tokens?.trimmed ?: -1}" +
                " inCtx=${m.tokens?.inContext ?: -1}/${m.tokens?.nCtx ?: -1} pss=${m.memory?.pssKb}kB")
            if ((m.tokens?.trimmed ?: 0) > 0) {
                log.add("context trimmed: ${m.tokens?.trimmed} tokens dropped, ${m.tokens?.inContext} of ${m.tokens?.nCtx} in use")
            }
            return GenResult.Ok(text, m)
        } catch (t: OutOfMemoryError) {
            synchronized(lock) { closeQuietly(engine); engine = null; fail("out of memory while generating", FailureKind.OUT_OF_MEMORY) }
            return GenResult.Failed("out of memory while generating", FailureKind.OUT_OF_MEMORY)
        } catch (c: EngineCancelled) {
            /* «وقف» فعل صاحبه، مش عطل: من غير عدّاد أعطال، ومن غير أرقام داخلية في وشه. */
            log.add("generation cancelled by the owner")
            return GenResult.Failed("اتوقف.", FailureKind.ENGINE)
        } catch (t: Throwable) {
            /* The numbers a failure has to carry: how long the prompt was, the budget the engine
               was given, and which manager and state answered. Without them the only record of a
               refused prompt was the exception's name. */
            val templateUnsupported = t is IllegalStateException &&
                t.message.orEmpty().contains("قالب محادثة الموديل ده مش مدعوم")
            val msg = if (templateUnsupported) {
                t.message.orEmpty().take(240)
            } else {
                "generation failed: ${t.javaClass.simpleName}: ${t.message.orEmpty().take(200)}" +
                    " [manager#$id state=$state promptChars=${prompt.length} maxTokens=$maxTokens]"
            }
            synchronized(lock) {
                failureCount++
                lastError = msg
                log.add(msg)
                if (templateUnsupported) {
                    closeQuietly(engine)
                    engine = null
                    state = BrainState.ERROR
                    slot.release(slotKey)
                }
            }
            return GenResult.Failed(msg, FailureKind.ENGINE)
        } finally {
            synchronized(lock) {
                generating = false
                genStartedAt = 0L
                if (unloadPending) {
                    unloadPending = false
                    closeQuietly(engine)
                    engine = null
                    state = BrainState.NOT_LOADED
                    slot.release(slotKey)
                    log.add("unloaded after generation finished")
                }
            }
        }
    }

    /** Releases the engine and its native memory. An active native generation owns it until it returns. */
    fun unload() {
        synchronized(lock) {
            if (generating) {
                unloadPending = true
                log.add("unload deferred: generation is active")
                return
            }
            closeQuietly(engine)
            engine = null
            state = BrainState.NOT_LOADED
            /* The model is out of memory, so the next heavy model may load. */
            slot.release(slotKey)
            log.add("unloaded")
        }
    }

    private fun fail(reason: String, kind: FailureKind): LoadResult.Failed {
        /* A failed load holds no model, so it must not keep the slot: otherwise one bad file would
           refuse every heavy model for the rest of the session. */
        slot.release(slotKey)
        failureCount++
        lastError = reason
        lastFailureKind = kind
        state = BrainState.ERROR
        engine = null
        log.add("FAILED [$kind] $reason")
        return LoadResult.Failed(reason, kind)
    }

    private fun closeQuietly(e: LlmEngine?) { try { e?.close() } catch (_: Throwable) {} }
    private fun safeMemory(): MemorySnapshot? = try { memoryProbe?.snapshot() } catch (_: Throwable) { null }
}
