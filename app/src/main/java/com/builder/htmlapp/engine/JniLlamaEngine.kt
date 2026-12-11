package com.builder.htmlapp.engine

import android.util.Log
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
    private val threads: Int,
    private val native: NativeBridge,
    private val verifyModel: (File) -> Boolean
) : LlamaEngine, TrimReporting {
    @JvmOverloads
    constructor(
        modelFile: File,
        nCtx: Int = 2048,
        threads: Int = 4,
        /** Which file this engine will accept. Default is the old pinned Qwen2.5; the GGUF brain passes [GgufCheck]. */
        verifyModel: (File) -> Boolean = { LlamaModel.verify(it) }
    ) : this(modelFile, nCtx, threads, RealNativeBridge, verifyModel)

    internal interface NativeBridge {
        fun available(): Boolean
        fun init(path: String, nCtx: Int, threads: Int): Long
        fun generate(handle: Long, prompt: String, maxTokens: Int): ByteArray?
        /**
         * The same call with the sampling chain. A bridge that cannot pass it (a test fake) keeps the
         * greedy one, and the engine only takes this path when it said it honours sampling.
         */
        fun generate(handle: Long, prompt: String, maxTokens: Int, sampling: SamplingParams): ByteArray? =
            generate(handle, prompt, maxTokens)
        fun stats(handle: Long): IntArray?
        fun free(handle: Long)
    }

    private var handle = 0L
    override fun isAvailable(): Boolean = modelFile.isFile && native.available()

    @Synchronized
    override fun generate(prompt: String, maxTokens: Int): String {
        check(isAvailable()) { "llama not available" }
        if (handle == 0L) {
            check(verifyModel(modelFile)) { "llama model verification failed" }
            handle = native.init(modelFile.absolutePath, nCtx, threads)
            check(handle != 0L) { "llama model load failed" }
        }
        val bytes = native.generate(handle, prompt, maxTokens)
        check(bytes != null) { "llama generation failed" }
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
        if (handle == 0L) {
            check(verifyModel(modelFile)) { "llama model verification failed" }
            handle = native.init(modelFile.absolutePath, nCtx, threads)
            check(handle != 0L) { "llama model load failed" }
        }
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
        override fun init(path: String, nCtx: Int, threads: Int) = LlamaNative.nativeInit(path, nCtx, threads)
        override fun generate(handle: Long, prompt: String, maxTokens: Int) =
            LlamaNative.generate(handle, prompt, maxTokens, SamplingParams.GREEDY)
        override fun generate(handle: Long, prompt: String, maxTokens: Int, sampling: SamplingParams) =
            LlamaNative.generate(handle, prompt, maxTokens, sampling)
        override fun stats(handle: Long) = LlamaNative.nativeStats(handle)
        override fun free(handle: Long) = LlamaNative.nativeFree(handle)
    }
}

/** JNI entry points, implemented in app/src/main/cpp-llama/llama_jni.c. */
internal object LlamaNative {
    external fun nativeInit(modelPath: String, nCtx: Int, threads: Int): Long
    external fun nativeFree(ptr: Long)
    external fun nativeGenerate(
        ptr: Long, prompt: String, maxTokens: Int,
        temperature: Float, topP: Float, topK: Int,
        repeatPenalty: Float, repeatLastN: Int, seed: Int, stop: Array<String>
    ): ByteArray?
    external fun nativeStats(ptr: Long): IntArray?

    /**
     * The one place the native argument order lives, so the callers cannot drift from the C shim.
     * The debug harness calls this too.
     */
    fun generate(handle: Long, prompt: String, maxTokens: Int, s: SamplingParams): ByteArray? =
        nativeGenerate(handle, prompt, maxTokens, s.temperature, s.topP, s.topK,
            s.repeatPenalty, s.repeatLastN, s.seed, s.stop.toTypedArray())
}
