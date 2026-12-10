package com.builder.htmlapp.localbrain

import com.builder.htmlapp.engine.JniLlamaEngine
import com.builder.htmlapp.engine.LlamaEngine
import java.io.File

/**
 * The on-device brain on llama.cpp (MIT), through the JNI shim in app/src/main/cpp-llama/llama_jni.c.
 *
 * CPU only. Context 2048 to start, as decided. Thinking is off by default: the Qwen3 chat template
 * honours a "/no_think" line in the system turn, and any thinking block that still arrives is removed
 * before the reply is shown, so a short question gets a short answer.
 *
 * One honest limit: llama_decode cannot be interrupted from Java, so [timeoutMs] is advisory. The
 * caller runs this on its own thread and shows progress; when the native call returns, its text is
 * used. Nothing here pretends to have cancelled a decode that is still running.
 */
class GgufEngine(
    private val pin: GgufPin,
    private val nCtx: Int = N_CTX,
    private val threads: Int = defaultThreads(),
    private val create: (File, Int, Int, (File) -> Boolean) -> LlamaEngine = { file, ctx, th, verify ->
        JniLlamaEngine(file, ctx, th, verify)
    }
) : LlmEngine {

    companion object {
        const val N_CTX = 2048
        const val DEFAULT_MAX_TOKENS = 512

        /** Half the cores, never more than four: llama.cpp slows down past that on a phone. */
        fun defaultThreads(): Int {
            val cores = try { Runtime.getRuntime().availableProcessors() } catch (e: Throwable) { 4 }
            return (cores / 2).coerceIn(2, 4)
        }
    }

    @Volatile private var engine: LlamaEngine? = null
    @Volatile private var maxTokens: Int = DEFAULT_MAX_TOKENS
    @Volatile var backendInUse: String = "none"
        private set

    /**
     * What the last reply cost the engine: [evaluated, keptFromTheLastTurn, trimmed, inContext, nCtx].
     * Null when the engine in use is not the llama.cpp one. This is the token counter the screen
     * divides by the measured time, so the rate it shows is tokens per second, not characters.
     */
    override fun lastStats(): IntArray? = (engine as? JniLlamaEngine)?.lastStats()

    @Volatile var lastGenerateMs: Long = 0L
        private set

    override fun load(modelPath: String, cacheDir: String?, maxTokens: Int?) {
        this.maxTokens = (maxTokens ?: DEFAULT_MAX_TOKENS).coerceIn(32, 1024)
        val file = File(modelPath)
        val e = create(file, nCtx, threads) { candidate -> GgufCheck.check(candidate, pin).ok }
        if (!e.isAvailable()) {
            backendInUse = "none"
            val why = com.builder.htmlapp.engine.NativeLoad.lastError
            throw IllegalStateException("llama native lib not loaded (libnova_llama.so)" + (if (why.isNotEmpty()) ": " + why else " (the library is not in the APK)"))
        }
        engine = e
        backendInUse = "cpu/llama.cpp"
    }

    override fun generate(system: String?, prompt: String, timeoutMs: Long, onChunk: (String) -> Unit): String =
        generate(system, prompt, timeoutMs, GenParams.DEFAULT, onChunk)

    /**
     * نفس [generate] بمعاملات. أي معامل الحلقة الحالية ما تقدرش تحترمه بيرمي استثناء باسمه، مش
     * بيتبلع: قياس على معامل متجاهَل هو قياس كداب.
     */
    fun generate(system: String?, prompt: String, timeoutMs: Long, params: GenParams,
                 onChunk: (String) -> Unit): String {
        val bad = params.unsupported()
        if (bad.isNotEmpty())
            throw IllegalArgumentException("this engine cannot honour: " + bad.joinToString("; "))
        val e = engine ?: throw IllegalStateException("engine not loaded")
        val t0 = System.currentTimeMillis()
        val raw = e.generate(Qwen3Prompt.build(system, prompt), params.maxTokensOr(maxTokens))
        lastGenerateMs = System.currentTimeMillis() - t0
        val text = Qwen3Prompt.clean(raw)
        if (text.isNotEmpty()) onChunk(text)
        return text
    }

    override fun close() {
        engine = null
        backendInUse = "none"
    }
}

/**
 * The Qwen3 chat template, built here rather than in C so it is plain Kotlin that a unit test can
 * read: ChatML turns, and "/no_think" in the system turn to switch thinking off.
 */
object Qwen3Prompt {
    private const val IM_START = "<|im_start|>"
    private const val IM_END = "<|im_end|>"

    fun build(system: String?, user: String): String {
        val sys = neutralize(system.orEmpty()).trim()
        val sysTurn = if (sys.isEmpty()) "/no_think" else sys + "\n/no_think"
        return IM_START + "system\n" + sysTurn + IM_END + "\n" +
            IM_START + "user\n" + neutralize(user).trim() + IM_END + "\n" +
            IM_START + "assistant\n"
    }

    /** Screen text must not forge chat turns: break both special tokens with a space after the bar. */
    fun neutralize(text: String): String =
        text.replace(IM_START, "<| im_start|>").replace(IM_END, "<| im_end|>")

    /** Drops a thinking block if the model wrote one anyway, and any stray turn markers. */
    fun clean(reply: String): String {
        var out = Regex("(?s)<think>.*?</think>").replace(reply, "")
        val open = out.indexOf("<think>")
        if (open >= 0) out = out.substring(0, open)
        val strayClose = out.indexOf("</think>")
        if (strayClose >= 0) out = out.substring(strayClose + "</think>".length)
        out = out.replace(IM_END, "").replace(IM_START + "assistant", "")
        return out.trim()
    }
}
