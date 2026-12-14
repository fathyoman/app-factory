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
    private val memoryProbe: MemoryProbe? = null,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    val log: BrainLog = BrainLog(),
    private val minFreeBytes: Long = DEFAULT_MIN_FREE_BYTES,
    private val maxTokens: Int? = DEFAULT_MAX_TOKENS,
    private val generateTimeoutMs: Long = 120_000L,
    /** Which file format this manager accepts. Default is the LiteRT-LM header; the GGUF brain passes [GgufCheck]. */
    private val check: (File) -> ModelFileCheck.Result = { ModelFileCheck.check(it) }
) {
    companion object {
        private val ids = java.util.concurrent.atomic.AtomicInteger(0)
        private fun nextId(): Int = ids.incrementAndGet()

        /** Room for the engine's cache files on top of the model itself. */
        const val DEFAULT_MIN_FREE_BYTES = 300L * 1024 * 1024
        /**
         * The most the local brain may write in one reply. It was 1280, which on a phone that decodes
         * at 4.2 tokens a second is five minutes of generation for an answer nobody waits for. 256 is
         * about a minute, and a long answer is asked for in a second turn instead of stalling the first.
         */
        const val DEFAULT_MAX_TOKENS = 256
    }

    /**
     * Which manager this is. Two managers can exist in one session (a tier change builds a new one),
     * and a failure logged without this number could not be tied to the engine that produced it.
     */
    val id: Int = nextId()

    private val lock = Any()
    @Volatile private var engine: LlmEngine? = null
    @Volatile var state: BrainState = BrainState.NOT_LOADED
        private set
    @Volatile var lastError: String? = null
        private set
    @Volatile var lastLoadMetrics: LoadMetrics? = null
        private set
    @Volatile var lastReplyMetrics: ReplyMetrics? = null
        private set
    @Volatile var failureCount: Int = 0
        private set
    @Volatile private var generating = false

    val isReady: Boolean get() = state == BrainState.READY

    /** True while a reply is being produced. Read by the memory-pressure path before it lets go. */
    val busy: Boolean get() = generating

    fun load(): LoadResult {
        synchronized(lock) {
            if (state == BrainState.READY && engine != null) return LoadResult.AlreadyLoaded()
            if (generating) return LoadResult.Failed("busy", FailureKind.BUSY)
            state = BrainState.LOADING
            lastError = null
            val file = modelFile()
            val verdict = check(file)
            if (!verdict.ok) return fail("model file: ${verdict.reason}", FailureKind.MODEL_FILE)
            val free = try { freeSpaceBytes() } catch (e: Throwable) { -1L }
            if (free in 0 until minFreeBytes) {
                return fail("not enough free storage: $free bytes free, $minFreeBytes needed", FailureKind.STORAGE)
            }
            var e: LlmEngine? = null
            try {
                val before = safeMemory()
                val t0 = clock()
                e = engineFactory()
                e.load(file.absolutePath, cacheDir()?.absolutePath, maxTokens)
                val ms = clock() - t0
                engine = e
                val m = LoadMetrics(ms, before, safeMemory())
                lastLoadMetrics = m
                state = BrainState.READY
                log.add("manager#$id load ok in $ms ms; pss=${m.after?.pssKb}kB heap=${m.after?.javaHeapUsedKb}kB")
                return LoadResult.Ok(m)
            } catch (t: OutOfMemoryError) {
                closeQuietly(e)
                return fail("out of memory while loading", FailureKind.OUT_OF_MEMORY)
            } catch (t: Throwable) {
                closeQuietly(e)
                return fail("engine load failed: ${t.javaClass.simpleName}: ${t.message.orEmpty().take(200)}", FailureKind.ENGINE)
            }
        }
    }

    /** Loads if needed, then generates. [onChunk] receives streamed pieces when the runtime streams. */
    fun generate(system: String?, prompt: String, onChunk: (String) -> Unit = {}): GenResult {
        val loaded = load()
        if (loaded is LoadResult.Failed) return GenResult.Failed(loaded.reason, loaded.kind)
        val e: LlmEngine
        synchronized(lock) {
            e = engine ?: return GenResult.Failed("engine not available", FailureKind.ENGINE)
            if (generating) return GenResult.Failed("busy with another reply", FailureKind.BUSY)
            generating = true
        }
        try {
            val t0 = clock()
            var first = -1L
            var chunks = 0
            /* A clock around the generation call itself: the token rate is what the model did, not
               what loading or the memory probe did. */
            val g0 = clock()
            val text = e.generate(system, prompt, generateTimeoutMs) { piece ->
                if (first < 0) first = clock() - t0
                chunks++
                onChunk(piece)
            }
            val genMs = clock() - g0
            val total = clock() - t0
            val m = ReplyMetrics(if (first < 0) total else first, total, chunks, text.length, safeMemory(),
                genMs, TokenCounts.of(e.lastStats()))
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
        } catch (t: Throwable) {
            /* The numbers a failure has to carry: how long the prompt was, the budget the engine
               was given, and which manager and state answered. Without them the only record of a
               refused prompt was the exception's name. */
            val msg = "generation failed: ${t.javaClass.simpleName}: ${t.message.orEmpty().take(200)}" +
                " [manager#$id state=$state promptChars=${prompt.length} maxTokens=$maxTokens]"
            synchronized(lock) {
                failureCount++; lastError = msg; log.add(msg)
                /* A reopen that failed leaves the native model closed while this manager still holds
                   the object. Reset it here, or every later reply fails on an engine with no model
                   behind it and the only cure is closing the app. */
                val e2 = engine
                if (e2 is GgufEngine && !e2.isOpen) {
                    closeQuietly(engine)
                    engine = null
                    state = BrainState.NOT_LOADED
                }
            }
            return GenResult.Failed(msg, FailureKind.ENGINE)
        } finally {
            generating = false
        }
    }

    /** Releases the engine and its native memory. Safe to call any time; a later load() starts fresh. */
    fun unload() {
        synchronized(lock) {
            closeQuietly(engine)
            engine = null
            state = BrainState.NOT_LOADED
            log.add("unloaded")
        }
    }

    private fun fail(reason: String, kind: FailureKind): LoadResult.Failed {
        failureCount++
        lastError = reason
        state = BrainState.ERROR
        engine = null
        log.add("FAILED [$kind] $reason")
        return LoadResult.Failed(reason, kind)
    }

    private fun closeQuietly(e: LlmEngine?) { try { e?.close() } catch (_: Throwable) {} }
    private fun safeMemory(): MemorySnapshot? = try { memoryProbe?.snapshot() } catch (_: Throwable) { null }
}
