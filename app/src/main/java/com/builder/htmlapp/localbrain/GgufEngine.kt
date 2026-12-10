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
    },
    /** Where the attempt log goes. Injected so a unit test can read it without Android's log. */
    private val log: (String) -> Unit = { android.util.Log.i(TAG, it) },
    /**
     * Whether the owner still wants this model. Asked before every attempt after the first: a tier
     * change, a cancelled job or an unload means the chain stops instead of opening a model he no
     * longer wants.
     */
    private val stillWanted: () -> Boolean = { true }
) : LlmEngine {

    companion object {
        const val N_CTX = 2048
        const val DEFAULT_MAX_TOKENS = 512

        /** How far a step raises the context in one go, and where it stops. */
        const val CTX_STEP = 1024
        const val MAX_CTX = 6144

        /** The reply budget of the last attempt, which is the one that has to fit in what is left. */
        const val TRIM_BUDGET = 256

        const val TAG = "NOVA_GEN"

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

    /** The context size the engine is actually open with, which attempt 3 may have raised. */
    @Volatile var nCtxNow: Int = nCtx
        private set

    private val modelPathRef = java.util.concurrent.atomic.AtomicReference<String>("")

    /**
     * A failed generation has three attempts, in this order and never at the same time. The order is
     * by how much of the question is lost, least first:
     *
     * 1. as-is: the whole prompt, in the context the engine already has. This is the normal path.
     * 2. bigger-context: open the engine again with a context big enough for the whole prompt, so
     *    nothing is cut. Only the context grows; the question is untouched.
     * 3. trimmed-prompt: the last resort, and the only attempt that loses anything. The oldest lines
     *    of the question are dropped, and the log says exactly how many characters and lines went and
     *    how many were kept. Nothing is cut silently: the earlier attempts keep the whole prompt, so a
     *    silent trim can never win over the attempt that loses nothing.
     *
     * Each attempt hands off to the next only when the engine says it failed, and each says so in the
     * log. The owner's intent is checked before every attempt after the first.
     */
    enum class GenStep(val label: String) {
        AS_IS("as-is"),
        BIGGER_CONTEXT("bigger-context"),
        TRIMMED_PROMPT("trimmed-prompt")
    }

    /** The chain stopped because the owner cancelled, changed the tier, or the job ended. */
    class Cancelled(message: String) : IllegalStateException(message)

    /** The native side dropped part of the question, so this reply is not an answer to it. */
    class Trimmed(val tokens: Int) : IllegalStateException("the native side dropped " + tokens + " prompt tokens to make room")

    /** The model produced nothing. An empty reply is not an answer. */
    class EmptyReply : IllegalStateException("the model returned an empty reply")

    /** Which attempt answered the last reply. Null until a reply succeeds. */
    @Volatile var lastStep: GenStep? = null
        private set

    /** One line per attempt that failed, plus what the last attempt dropped, in the order they ran. */
    @Volatile var lastAttemptLog: List<String> = emptyList()
        private set

    /** How many characters the last attempt dropped from the question. Zero unless it trimmed. */
    @Volatile var lastTrimmedChars: Int = 0
        private set

    /** What a prompt needs in context: its own tokens, the reply budget, and a margin for the template. */
    fun needCtxFor(prompt: String, budget: Int): Int {
        val need = PromptTrim.estimateTokens(prompt.length) + budget + PromptTrim.CONTEXT_MARGIN
        val stepped = ((need + CTX_STEP - 1) / CTX_STEP) * CTX_STEP
        return stepped.coerceIn(N_CTX, MAX_CTX)
    }

    override fun load(modelPath: String, cacheDir: String?, maxTokens: Int?) {
        this.maxTokens = (maxTokens ?: DEFAULT_MAX_TOKENS).coerceIn(32, 1024)
        modelPathRef.set(modelPath)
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
        if (engine == null) throw IllegalStateException("engine not loaded")
        val built = Qwen3Prompt.build(system, prompt)
        val want = params.maxTokensOr(maxTokens)
        val failures = ArrayList<String>()
        lastTrimmedChars = 0

        /* Attempt 1: the whole question, as it is. Nothing is cut here. */
        try {
            val text = runOnce(built, want)
            lastStep = GenStep.AS_IS
            lastAttemptLog = failures
            if (text.isNotEmpty()) onChunk(text)
            return text
        } catch (t: Throwable) { failures.add(note(GenStep.AS_IS, t)) }

        /* Attempt 2: the context grows until the whole question fits, so nothing is lost. */
        checkWanted()
        try {
            val need = needCtxFor(built, want)
            if (need <= nCtxNow) {
                throw IllegalStateException(
                    "this question needs " + need + " of context and the engine is already at " + nCtxNow +
                        ", so a bigger context cannot help it"
                )
            }
            reopenAt(need)
            val text = runOnce(built, want)
            lastStep = GenStep.BIGGER_CONTEXT
            lastAttemptLog = failures
            log("attempt 2 (bigger context " + nCtxNow + ") answered")
            if (text.isNotEmpty()) onChunk(text)
            return text
        } catch (c: Cancelled) { throw c } catch (t: Throwable) { failures.add(note(GenStep.BIGGER_CONTEXT, t)) }

        /* Attempt 3: the only attempt that loses anything, and it says exactly what it lost. */
        checkWanted()
        try {
            val budget = minOf(want, TRIM_BUDGET)
            val fit = PromptTrim.fit(built, nCtxNow, budget)
            lastTrimmedChars = fit.droppedChars
            failures.add(fit.line())
            log(fit.line())
            val text = runOnce(fit.prompt, budget, tolerateTrim = true)
            lastStep = GenStep.TRIMMED_PROMPT
            lastAttemptLog = failures
            if (text.isNotEmpty()) onChunk(text)
            return text
        } catch (c: Cancelled) { throw c } catch (t: Throwable) { failures.add(note(GenStep.TRIMMED_PROMPT, t)) }

        lastAttemptLog = failures
        throw IllegalStateException("generation failed after three attempts: " + failures.joinToString("; "))
    }

    /**
     * One call to the engine, timed. Throws what the engine throws, and throws on its own for the two
     * answers that are not answers:
     *
     * - the native side dropped part of the question to make room, so this is a reply to a shorter
     *   question. That is a failure the chain can act on, not a success, except on the last attempt
     *   where the question was already trimmed on purpose and [tolerateTrim] records it instead.
     * - the reply is empty.
     */
    private fun runOnce(prompt: String, tokens: Int, tolerateTrim: Boolean = false): String {
        val e = engine ?: throw IllegalStateException("engine not loaded")
        val t0 = System.currentTimeMillis()
        val raw = e.generate(prompt, tokens)
        lastGenerateMs = System.currentTimeMillis() - t0
        val dropped = (e as? com.builder.htmlapp.engine.TrimReporting)?.lastTrimmedTokens() ?: 0
        if (dropped > 0) {
            if (!tolerateTrim) throw Trimmed(dropped)
            lastTrimmedChars += dropped * PromptTrim.CHARS_PER_TOKEN
            log("the native side dropped " + dropped + " more prompt tokens on the last attempt")
        }
        val text = Qwen3Prompt.clean(raw)
        if (text.isEmpty()) throw EmptyReply()
        return text
    }

    private fun note(step: GenStep, t: Throwable): String {
        val line = "attempt " + (step.ordinal + 1) + " (" + step.label + ") failed: " +
            t.javaClass.simpleName + ": " + t.message.orEmpty().take(120)
        log(line)
        return line
    }

    /** Stops before touching the model when the owner no longer wants it. */
    private fun checkWanted() {
        if (!stillWanted()) {
            throw Cancelled("generation stopped: the tier changed or the job ended, so the model was not opened again")
        }
    }

    /**
     * Opens the engine again with [target] of context. The owner is asked before the old engine is
     * closed and again before the new one is kept, so a tier change during the reopen neither keeps
     * the old model nor leaves a new one loaded on his time.
     */
    private fun reopenAt(target: Int) {
        checkWanted()
        val path = modelPathRef.get()
        if (path.isEmpty()) throw IllegalStateException("no model path to reopen")
        val next = target.coerceAtMost(MAX_CTX)
        if (next <= nCtxNow) throw IllegalStateException("the context is already " + nCtxNow + ", it cannot grow to " + next)
        val wasOpen = nCtxNow
        /* The old model is freed before the new one is opened: two models on a phone is not an option,
           and a freed engine is never put back. */
        close()
        val e = create(File(path), next, threads) { candidate -> GgufCheck.check(candidate, pin).ok }
        if (!e.isAvailable()) {
            val back = try { create(File(path), wasOpen, threads) { candidate -> GgufCheck.check(candidate, pin).ok } } catch (_: Throwable) { null }
            if (back != null && back.isAvailable()) {
                engine = back
                throw IllegalStateException("reopen with context " + next + " failed; the engine is open again at " + wasOpen)
            }
            throw IllegalStateException("reopen with context " + next + " failed and the engine at " + wasOpen + " could not be opened again")
        }
        /* The load has happened by now, so the owner is asked once more after it: if he changed his
           mind during the load, the new model is freed and the old one is NOT put back, because
           putting it back would keep a model he has already rejected. */
        if (!stillWanted()) {
            close()
            throw Cancelled("generation stopped while the model was being loaded; nothing was kept")
        }
        engine = e
        nCtxNow = next
        log("reopened with context " + next)
    }

    override fun close() {
        /* Free what the engine holds before dropping it: a reopen used to leave the old model in
           memory, because nothing told the native side to let go of it. */
        try { engine?.close() } catch (_: Throwable) {}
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

/**
 * The last attempt's move: drop the oldest lines of the question until what is left fits the context.
 * The template and the system turn stay; only the question's own lines are dropped, whole lines at a
 * time, and the count of what went is returned so the log and the screen can state it.
 */
object PromptTrim {
    /** Three characters per token, the ratio the rest of the app measures with. */
    const val CHARS_PER_TOKEN = 3

    /** Room kept free in the context for the template and the reply's own markers. */
    const val CONTEXT_MARGIN = 128

    private const val USER_OPEN = "<|im_start|>user\n"
    private const val IM_END = "<|im_end|>"

    fun estimateTokens(chars: Int): Int = (chars + CHARS_PER_TOKEN - 1) / CHARS_PER_TOKEN

    data class Fit(val prompt: String, val droppedChars: Int, val droppedLines: Int, val keptChars: Int) {
        fun line(): String =
            "attempt 3 (trimmed-prompt) dropped " + droppedChars + " chars in " + droppedLines +
                " lines, kept " + keptChars
    }

    fun fit(prompt: String, nCtx: Int, budget: Int): Fit {
        val limit = (nCtx - budget - CONTEXT_MARGIN) * CHARS_PER_TOKEN
        if (prompt.length <= limit) return Fit(prompt, 0, 0, prompt.length)
        val head = prompt.indexOf(USER_OPEN)
        /* Not the template this engine builds: nothing here is safe to cut, so nothing is cut. */
        if (head < 0) return Fit(prompt, 0, 0, prompt.length)
        val bodyStart = head + USER_OPEN.length
        val endAt = prompt.indexOf(IM_END, bodyStart)
        val bodyEnd = if (endAt < 0) prompt.length else endAt
        val before = prompt.substring(0, bodyStart)
        val body = prompt.substring(bodyStart, bodyEnd)
        val after = prompt.substring(bodyEnd)
        val lines = body.split("\n")
        var keep = lines.size
        var keptBody = body
        while (keep > 1 && before.length + keptBody.length + after.length > limit) {
            keep--
            keptBody = lines.subList(lines.size - keep, lines.size).joinToString("\n")
        }
        val dropped = lines.subList(0, lines.size - keep)
        return Fit(
            prompt = before + keptBody + after,
            droppedChars = dropped.sumOf { it.length + 1 },
            droppedLines = dropped.size,
            keptChars = keptBody.length
        )
    }
}
