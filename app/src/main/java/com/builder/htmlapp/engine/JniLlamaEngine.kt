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
    private val verifyModel: (File) -> Boolean,
    private val guard: GpuGuard? = null
) : LlamaEngine, TrimReporting {
    @JvmOverloads
    constructor(
        modelFile: File,
        nCtx: Int = 2048,
        threads: Int = 4,
        /** Which file this engine will accept. Default is the old pinned Qwen2.5; the GGUF brain passes [GgufCheck]. */
        verifyModel: (File) -> Boolean = { LlamaModel.verify(it) }
    ) : this(modelFile, nCtx, threads, RealNativeBridge, verifyModel, GpuGuard.forModel(modelFile))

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
        /** Told before every load; the native side decides the layer count from the device. */
        fun setGpuAllowed(allowed: Boolean) {}
        /** Layers the loaded model runs on. 0 means the CPU. */
        fun gpuLayers(handle: Long): Int = 0
    }

    private var handle = 0L
    private var firstGpuReplyDone = false

    /** Layers the loaded model runs on; 0 means the CPU. */
    @Volatile
    var gpuLayersUsed: Int = 0
        private set

    override fun isAvailable(): Boolean = try {
        modelFile.isFile && native.available()
    } catch (t: Throwable) {
        /* A device that cannot load the library, or a driver that dies on it, is just a device
           without a local model. Nothing above this may see an exception for that. */
        NativeLoad.lastError = t.toString()
        false
    }

    @Synchronized
    override fun generate(prompt: String, maxTokens: Int): String {
        check(isAvailable()) { "llama not available" }
        ensureLoaded()
        val bytes = bracketGpuReply { native.generate(handle, prompt, maxTokens) }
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
        ensureLoaded()
        val bytes = bracketGpuReply { native.generate(handle, prompt, maxTokens, sampling) }
        check(bytes != null) { "llama generation failed" }
        return String(bytes, Charsets.UTF_8)
    }

    /**
     * Loads once. A previous run that died during a GPU reply leaves its flag behind, and finding
     * it here pins this load to the CPU: that is the crash the flag exists for. The flag is then
     * cleared so the next launch may try the GPU again.
     */
    private fun ensureLoaded() {
        if (handle != 0L) return
        check(verifyModel(modelFile)) { "llama model verification failed" }
        val crashPending = guard?.pending() == true
        if (crashPending) {
            Log.i("NOVA_LLAMA", "previous run died during a GPU reply -> CPU for this load")
            guard?.clear()
        }
        val gpuAllowed = (guard?.allowedOnThisDevice() ?: true) && !crashPending
        native.setGpuAllowed(gpuAllowed)
        handle = native.init(modelFile.absolutePath, nCtx, threads)
        check(handle != 0L) { "llama model load failed" }
        gpuLayersUsed = native.gpuLayers(handle)
        Log.i("NOVA_LLAMA", "engine ready: gpu_layers=$gpuLayersUsed gpu_allowed=$gpuAllowed")
    }

    /**
     * The first reply on the GPU is the one that can take the process down with it. The flag file
     * says a reply is in flight, so the next load can tell a crash from a clean stop.
     */
    private inline fun <T> bracketGpuReply(reply: () -> T): T {
        val bracket = gpuLayersUsed > 0 && !firstGpuReplyDone
        if (bracket) guard?.mark()
        val out = reply()
        if (bracket) {
            firstGpuReplyDone = true
            guard?.clear()
        }
        return out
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
        gpuLayersUsed = 0
        firstGpuReplyDone = false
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
        override fun setGpuAllowed(allowed: Boolean) = LlamaNative.nativeSetGpuAllowed(allowed)
        override fun gpuLayers(handle: Long) = LlamaNative.nativeGpuLayers(handle)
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
    external fun nativeSetGpuAllowed(allowed: Boolean)
    external fun nativeGpuLayers(ptr: Long): Int

    /**
     * The one place the native argument order lives, so the callers cannot drift from the C shim.
     * The debug harness calls this too.
     */
    fun generate(handle: Long, prompt: String, maxTokens: Int, s: SamplingParams): ByteArray? =
        nativeGenerate(handle, prompt, maxTokens, s.temperature, s.topP, s.topK,
            s.repeatPenalty, s.repeatLastN, s.seed, s.stop.toTypedArray())
}
