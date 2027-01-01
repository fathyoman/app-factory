package com.builder.htmlapp.engine

import android.util.Log
import com.builder.htmlapp.localbrain.HeavyModelSlot
import com.builder.htmlapp.localbrain.SlotBound
import java.io.File

/** CPU-only llama.cpp (MIT) adapter. Verify model bytes before creating a native engine. */
/** Why the native library refused to load, in the linker's own words. Empty when it loaded. */
object NativeLoad {
    /* @JvmField so Java can read it as NativeLoad.lastError. A plain Kotlin object property is only
       reachable from Java as NativeLoad.INSTANCE.getLastError(), and MainActivity reads the field. */
    @JvmField @Volatile var lastError: String = ""
}

class JniLlamaEngine internal constructor(
    private val modelFile: File,
    private val nCtx: Int,
    /** The one-token decode count. */
    private val threads: Int,
    private val native: NativeBridge,
    private val verifyModel: (File) -> Boolean,
    /**
     * The prompt-pass count. Decoding a token is bound by memory bandwidth and loses to overhead
     * past a few threads, while a prompt pass still gains from more, so the two are not the same
     * number; the shim keeps them apart. Defaults to [threads] for a caller that has no opinion.
     */
    private val threadsBatch: Int = threads
) : SlotBound, LlamaEngine, TrimReporting, ChatTemplateFormatter {
    @JvmOverloads
    constructor(
        modelFile: File,
        nCtx: Int = 2048,
        threads: Int = 4,
        /** Which file this engine will accept. Default is the old pinned Qwen2.5; the GGUF brain passes [GgufCheck]. */
        verifyModel: (File) -> Boolean = { LlamaModel.verify(it) },
        threadsBatch: Int = threads
    ) : this(modelFile, nCtx, threads, RealNativeBridge, verifyModel, threadsBatch)

    companion object {
        /** This engine's claim on the heavy-model slot, and the name the refusal message uses. */
        private const val SLOT_OWNER = "llama-jni"
        private const val SLOT_LABEL = "موديل الأوامر المحلي"

        /**
         * One engine per model file for the whole process.
         *
         * The agent screen built a new engine for every run and never closed the old one, so a second
         * run loaded a second copy of the same 1.1 GB file. Now a run reuses the model that is already
         * in memory, which is also what makes the one-heavy-model rule livable: the common case does
         * not hit it at all. Calls are serialised by [generate]'s @Synchronized.
         */
        private val shared = java.util.concurrent.ConcurrentHashMap<String, JniLlamaEngine>()

        /** The process-wide engine for [modelFile]. @JvmStatic so the Java call sites can use it. */
        @JvmStatic
        fun forModel(modelFile: File, nCtx: Int = 2048, threads: Int = 4,
                     threadsBatch: Int = threads): JniLlamaEngine =
            shared.computeIfAbsent(modelFile.absolutePath + "|" + nCtx + "|" + threads + "|" + threadsBatch) {
                JniLlamaEngine(modelFile, nCtx, threads, threadsBatch = threadsBatch)
            }
    }

    internal interface NativeBridge {
        fun available(): Boolean
        fun init(path: String, nCtx: Int, threads: Int, threadsBatch: Int): Long
        /** The counts the engine itself reports, or null when this bridge has no native to ask. */
        fun threadReport(handle: Long): IntArray? = null
        fun generate(handle: Long, prompt: String, maxTokens: Int): ByteArray?
        /**
         * The same call with the sampling chain. A bridge that cannot pass it (a test fake) keeps the
         * greedy one, and the engine only takes this path when it said it honours sampling.
         */
        fun generate(handle: Long, prompt: String, maxTokens: Int, sampling: SamplingParams): ByteArray? =
            generate(handle, prompt, maxTokens)
        /** Null when this model has no supported native chat template. */
        fun applyChatTemplate(handle: Long, system: String, user: String): ByteArray? = null
        fun stats(handle: Long): IntArray?
        fun free(handle: Long)
    }

    private var handle = 0L

    /**
     * The owner this engine reserves the one-heavy-model slot under. A manager that already reserved
     * for the model it is loading binds its own owner here ([SlotBound]), so the engine and its
     * manager are one reservation instead of two that refuse each other. Standalone use (the command
     * router) keeps [SLOT_OWNER].
     */
    private var slotOwner: String = SLOT_OWNER

    override fun bindSlot(owner: String) {
        if (handle == 0L && owner.isNotBlank()) slotOwner = owner
    }
    override fun isAvailable(): Boolean = modelFile.isFile && native.available()

    /**
     * Opens the native model once, through the one-heavy-model-at-a-time slot. Two models at once do
     * not fit on a phone, so a refusal here is a sentence the router can act on (it falls back to
     * Ollama or Gemini) instead of an out-of-memory crash.
     */
    private fun openIfNeeded() {
        if (handle != 0L) return
        check(verifyModel(modelFile)) { "llama model verification failed" }
        check(HeavyModelSlot.process.tryReserve(slotOwner, SLOT_LABEL)) {
            HeavyModelSlot.busyMessage(HeavyModelSlot.process.holderLabel() ?: "موديل تاني")
        }
        handle = native.init(modelFile.absolutePath, nCtx, threads, threadsBatch)
        if (handle == 0L) {
            /* Nothing was loaded, so the slot goes back before the failure is reported. */
            HeavyModelSlot.process.release(slotOwner)
            error("llama model load failed")
        }
        /* What the engine says it kept, not what it was asked for. One log line is what turns "we
           pass four and six" into something a run on the phone can be checked against. */
        try {
            val report = native.threadReport(handle)
            if (report != null) {
                Log.i("NOVA_LLAMA", "engine threads decode=" + report[0] + " batch=" + report[1] +
                    " (asked " + threads + "/" + threadsBatch + ")")
                if (report[0] != threads || report[1] != threadsBatch) {
                    Log.i("NOVA_LLAMA", "ENGINE KEPT DIFFERENT THREAD COUNTS THAN IT WAS GIVEN")
                }
            }
        } catch (_: Throwable) {
            /* A build without the entry point is no reason to fail a load that worked. */
        }
    }

    /**
     * The counts the engine reports: [decode, batch, askedDecode, askedBatch, nCtx, nBatch], or null
     * before it is open. Read from llama.cpp's own context, so it answers what the engine took rather
     * than what it was handed.
     */
    @Synchronized
    fun threadReport(): IntArray? = if (handle != 0L) native.threadReport(handle) else null

    @Synchronized
    override fun generate(prompt: String, maxTokens: Int): String {
        check(isAvailable()) { "llama not available" }
        openIfNeeded()
        val bytes = native.generate(handle, prompt, maxTokens)
        check(bytes != null) { "llama generation failed" }
        return String(bytes, Charsets.UTF_8)
    }

    /** Apply the template embedded in this exact GGUF, rather than guessing from its filename. */
    @Synchronized
    override fun formatChat(system: String?, user: String): String? {
        check(isAvailable()) { "llama not available" }
        openIfNeeded()
        /* Older APKs may still carry a libnova_llama.so built before this JNI entry point existed.
           Treat that as "native template unavailable": Qwen3 has a safe known fallback; other families
           are refused by GgufEngine instead of crashing with UnsatisfiedLinkError. */
        val bytes = try {
            native.applyChatTemplate(handle, system.orEmpty(), user)
        } catch (_: UnsatisfiedLinkError) {
            null
        } ?: return null
        return String(bytes, Charsets.UTF_8)
    }

    /** True: this engine runs the native sampling chain. */
    override fun honoursSampling(): Boolean = true

    /**
     * Generates with the sampling chain the native loop builds: penalties, then top_k, then top_p,
     * then the temperature, then the draw. The stop sequences go with it, so the loop ends on the
     * turn's own end token instead of running on into a turn nobody asked for.
     */
    @Synchronized
    override fun generate(prompt: String, maxTokens: Int, sampling: SamplingParams): String {
        check(isAvailable()) { "llama not available" }
        openIfNeeded()
        val bytes = native.generate(handle, prompt, maxTokens, sampling)
        check(bytes != null) { "llama generation failed" }
        return String(bytes, Charsets.UTF_8)
    }

    /**
     * What the last reply cost: [evaluated, keptFromTheLastTurn, trimmed, inContext, nCtx].
     * Null when nothing has been generated yet. Measured in the native call, not estimated.
     */
    @Synchronized
    fun lastStats(): IntArray? = if (handle != 0L) native.stats(handle) else null

    /** Frees the native model and context. Without this, a reopen left the old model in memory. */
    @Synchronized
    override fun close() {
        if (handle != 0L) { native.free(handle); handle = 0L }
        HeavyModelSlot.process.release(slotOwner)
    }

    /** How many prompt tokens the native side dropped on the last call. Zero when it kept them all. */
    override fun lastTrimmedTokens(): Int = lastStats()?.getOrNull(2) ?: 0

    private object RealNativeBridge : NativeBridge {
        @Volatile private var loaded = false
        override fun available(): Boolean {
            if (loaded) return true
            loaded = try {
                System.loadLibrary("nova_llama")
                true
            } catch (t: Throwable) {
                /* Keep what the linker actually said. Swallowing it made a missing library and a
                   refused one look identical, and cost us days of guessing. */
                NativeLoad.lastError = t.toString()
                Log.i("NOVA_LLAMA", "native lib not loaded: " + NativeLoad.lastError)
                false
            }
            return loaded
        }
        override fun init(path: String, nCtx: Int, threads: Int, threadsBatch: Int) =
            LlamaNative.nativeInit(path, nCtx, threads, threadsBatch)
        override fun threadReport(handle: Long) = LlamaNative.nativeThreadReport(handle)
        override fun generate(handle: Long, prompt: String, maxTokens: Int) =
            LlamaNative.generate(handle, prompt, maxTokens, SamplingParams.GREEDY)
        override fun generate(handle: Long, prompt: String, maxTokens: Int, sampling: SamplingParams) =
            LlamaNative.generate(handle, prompt, maxTokens, sampling)
        override fun applyChatTemplate(handle: Long, system: String, user: String) =
            LlamaNative.nativeApplyChatTemplate(handle, system, user)
        override fun stats(handle: Long) = LlamaNative.nativeStats(handle)
        override fun free(handle: Long) = LlamaNative.nativeFree(handle)
    }
}

/** JNI entry points, implemented in app/src/main/cpp-llama/llama_jni.c. */
internal object LlamaNative {
    external fun nativeInit(modelPath: String, nCtx: Int, threads: Int, threadsBatch: Int): Long
    external fun nativeThreadReport(ptr: Long): IntArray?
    external fun nativeFree(ptr: Long)
    external fun nativeApplyChatTemplate(ptr: Long, system: String, user: String): ByteArray?
    external fun nativeGenerate(
        ptr: Long, prompt: String, maxTokens: Int,
        temperature: Float, topP: Float, topK: Int,
        repeatPenalty: Float, repeatLastN: Int, seed: Int, stop: Array<String>
    ): ByteArray?
    external fun nativeStats(ptr: Long): IntArray?

    /**
     * الـnative بينادي هنا كل شوية توكنز وهو بيولّد ([soFar] = النص اللي وصل، [tokens] = عدده).
     * الحالة بتتحط في LocalProgress، وNovaBrain.jobPoll بيرجّعها للشات، فالعدّاد وأول توكن
     * بيبقوا من قياس مش من تخمين. مفيش محتوى هنا بيروح للوج.
     */
    /**
     * إلغاء حقيقي للـnative: الحلقة في llama_jni.c بتفحص العلم ده كل أربع توكنز وترجع.
     * قبل كده المهلة كانت على الكوتلن بس، والنداء المتزامن لـJNI مابيتقطعش — فالشاشة تفضل
     * معلّقة لحد ما الـnative يخلص أو يوصل السقف.
     */
    @Volatile
    private var cancelFlag = false

    @JvmStatic
    fun cancelRequested(): Boolean = cancelFlag

    fun requestCancel() { cancelFlag = true }

    fun clearCancel() { cancelFlag = false }

    @JvmStatic
    fun onToken(soFar: ByteArray?, tokens: Int) {
        com.builder.htmlapp.localbrain.LocalProgress.onToken(soFar, tokens, System.currentTimeMillis())
    }

    /**
     * The one place the native argument order lives, so the callers cannot drift from the C shim.
     * The debug harness calls this too.
     */
    fun generate(handle: Long, prompt: String, maxTokens: Int, s: SamplingParams): ByteArray? =
        nativeGenerate(handle, prompt, maxTokens, s.temperature, s.topP, s.topK,
            s.repeatPenalty, s.repeatLastN, s.seed, s.stop.toTypedArray())
}
