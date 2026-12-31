package com.builder.htmlapp.localbrain

import com.builder.htmlapp.engine.ChatTemplateFormatter
import com.builder.htmlapp.engine.JniLlamaEngine
import com.builder.htmlapp.engine.LlamaEngine
import java.io.File

/**
 * The on-device brain on llama.cpp (MIT), through the JNI shim in app/src/main/cpp-llama/llama_jni.c.
 *
 * CPU only. Context 2048 to start, as decided. The engine applies the chat template embedded in each
 * GGUF through llama.cpp; Qwen3 has a guarded Kotlin fallback with "/no_think". Unsupported templates
 * are refused instead of silently receiving Qwen3 ChatML. Thinking blocks are removed before display.
 *
 * One honest limit: llama_decode cannot be interrupted from Java, so [timeoutMs] is advisory. The
 * caller runs this on its own thread and shows progress; when the native call returns, its text is
 * used. Nothing here pretends to have cancelled a decode that is still running.
 */
class GgufEngine(
    private val pin: GgufPin,
    /** 0 means "decide from the tier and the memory this phone has"; a positive value is honoured. */
    private val nCtx: Int = 0,
    private val threads: Int = defaultThreads(),
    private val create: (File, Int, Int, (File) -> Boolean) -> LlamaEngine = { file, ctx, th, verify ->
        JniLlamaEngine(file, ctx, th, verify)
    },
    /** Where the attempt log goes. Injected so a unit test can read it without Android's log. */
    /* The log is a record, not a requirement: a run without a usable android.util.Log (a plain JVM
       test) must not turn a reply into an exception. */
    private val log: (String) -> Unit = { msg -> try { android.util.Log.i(TAG, msg) } catch (_: Throwable) {} },
    /**
     * Whether the owner still wants this model. Asked before every attempt after the first: a tier
     * change, a cancelled job or an unload means the chain stops instead of opening a model he no
     * longer wants.
     */
    private val stillWanted: () -> Boolean = { true },
    /**
     * Memory this phone can actually give right now, in bytes, or a negative number when it cannot be
     * read. The context ceiling is computed from it: growing the context on a phone eats the same RAM
     * the model already sits in, and an over-grown context does not just run slower, it can have the
     * process killed.
     */
    private val freeRamBytes: () -> Long = { -1L }
) : LlmEngine, SlotBound {

    companion object {
        const val N_CTX = 2048
        /* موبايل: الرد القصير هو اللي ينفع. ٥١٢ كان بيخلّي الحلقة تلف دقايق على POCO C85،
           والشاشة معلّقة على «بفكر…». القصير الأول، والطول بعد ما القصير يشتغل. */
        const val DEFAULT_MAX_TOKENS = 160
        /** سقف مطلق: مفيش طلب من الصفحة يعدّيه. */
        const val MAX_MAX_TOKENS = 256

        /** How far a step raises the context in one go. */
        const val CTX_STEP = 1024

        /**
         * The most context this engine will ever open, whatever the phone looks like. The real limit
         * is [ContextBudget.ceiling], which is computed from the memory the phone has right now; this
         * is only the number it can never pass.
         */
        const val MAX_CTX = 6144

        /** The context the light tier opens with, below [MAX_CTX] so a long question can still grow. */
        const val LIGHT_CTX = 4096

        /** The reply budget of the last attempt, which is the one that has to fit in what is left. */
        const val TRIM_BUDGET = 256

        /** The smallest reply budget worth asking for when a prompt does not fit. */
        const val MIN_BUDGET = 64

        /** Room kept free in the context for the template and the reply's own markers. */
        const val BUDGET_MARGIN = 128

        const val TAG = "NOVA_GEN"

        /**
         * The context to open with. The light tier starts at [LIGHT_CTX], not at the ceiling: it is
         * big enough for an ordinary question and its reply, and it leaves the growth to attempt 2 for
         * the long prompts that actually need it. Opening every question at the largest context this
         * phone allows would hold the whole window's memory from the first token, which is the wrong
         * trade on a phone that is short of it; the bigger tiers start small for the same reason.
         */
        fun initialCtxFor(pin: GgufPin, ceiling: Int): Int {
            val want = if (pin.tier == BrainPins.TIER_SMALL) LIGHT_CTX else N_CTX
            return want.coerceIn(N_CTX, maxOf(N_CTX, ceiling))
        }

        /** A runtime window can be smaller than the phone ceiling, never larger than model training. */
        fun contextWithinTraining(requested: Int, contextTrain: Int): Int =
            if (contextTrain > 0) minOf(requested.coerceAtLeast(1), contextTrain)
            else requested.coerceAtLeast(1)

        /**
         * How many cores the model gets: two fewer than the phone has, never more than six.
         *
         * Two things set the ceiling. Decoding a small model on a phone is bound by memory bandwidth,
         * not by arithmetic, so the curve flattens around four to six threads and the extra ones on a
         * little core cost more than they return. And generation now runs while the page paints, so
         * two cores stay with the UI: a fully saturated phone is what makes a waiting screen feel
         * frozen. Eight cores give six, six give four, four give two.
         */
        fun defaultThreads(): Int = bigCores(readMaxFreqs()) ?: allCoresMinusTwo()

        /** The old rule, kept as the fallback when the phone will not say how its cores are grouped. */
        fun allCoresMinusTwo(): Int {
            val cores = try { Runtime.getRuntime().availableProcessors() } catch (e: Throwable) { 4 }
            return (cores - 2).coerceIn(2, 6)
        }

        /**
         * Cores in the fastest frequency cluster, or null when the phone does not publish two clusters.
         *
         * On a 2+6 phone (Helio G81-Ultra: 2×A75 + 6×A55) the old rule gave six threads, and six
         * threads on six little cores is slower than two on the big ones: decoding a small model is
         * bound by memory bandwidth per core, and the little cores stall the big ones. The clusters are
         * read from the same files Android itself reads, and the answer is the size of the top cluster.
         * A phone that reports one frequency for every core gets the old rule instead of a guess.
         */
        fun bigCores(freqs: List<Long>): Int? {
            if (freqs.size < 2) return null
            val top = freqs.maxOrNull() ?: return null
            val grouped = freqs.distinct().size
            if (grouped < 2) return null
            val big = freqs.count { it == top }
            if (big <= 0) return null
            return big.coerceIn(1, 6)
        }

        /** The per-core maximum frequencies Android exposes, empty when they are not readable. */
        fun readMaxFreqs(): List<Long> {
            val out = ArrayList<Long>()
            for (i in 0 until 32) {
                try {
                    val f = java.io.File("/sys/devices/system/cpu/cpu" + i + "/cpufreq/cpuinfo_max_freq")
                    if (!f.canRead()) continue
                    val v = f.readText().trim().toLongOrNull() ?: continue
                    if (v > 0L) out.add(v)
                } catch (_: Throwable) {
                }
            }
            return out
        }
    }

    @Volatile private var engine: LlamaEngine? = null

    /**
     * The slot owner this engine's llama.cpp engine must reserve under, set by the manager that
     * created it. Empty means "standalone": the inner engine keeps its own name.
     */
    @Volatile private var boundSlot: String = ""

    override fun bindSlot(owner: String) {
        boundSlot = owner
        (engine as? JniLlamaEngine)?.bindSlot(owner)
    }

    /** Binds a freshly created inner engine to this engine's owner, so the two are one reservation. */
    private fun <T : LlamaEngine> slotBound(created: T): T {
        if (boundSlot.isNotBlank()) (created as? JniLlamaEngine)?.bindSlot(boundSlot)
        return created
    }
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
    @Volatile var nCtxNow: Int = if (nCtx > 0) nCtx else N_CTX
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

    /**
     * Whether the reply on screen came out of a real sampling chain. False means the engine in use has
     * no sampler and the reply is greedy; the log says so, and nothing pretends otherwise.
     */
    @Volatile var lastSamplingHonoured: Boolean = true
        private set

    /** What the repetition detector said about the reply that was returned. Clean before the first one. */
    @Volatile var lastRepeat: RepeatGuard.Verdict = RepeatGuard.Verdict.CLEAN
        private set

    /** Whether the reply on screen is the second draw, made because the first one repeated itself. */
    @Volatile var lastRepeatRetried: Boolean = false
        private set

    /**
     * The reply budget that fits beside this prompt in the context that is open right now.
     *
     * The shim refuses the whole call when the prompt plus the reply budget does not fit the context,
     * and it refuses before a single token is decoded, so asking for a fixed 1280 next to a books
     * prompt was never going to work. This is the number that does: what is left of the context after
     * the prompt, with a margin, and never more than was asked for. The estimate counts two characters
     * per token, which over-counts Arabic, so the clamp errs towards a smaller reply instead of a
     * refused call.
     */
    fun budgetFor(promptText: String, want: Int): Int {
        val room = nCtxNow - PromptTrim.estimateTokens(promptText.length) - BUDGET_MARGIN
        return minOf(want, room).coerceAtLeast(MIN_BUDGET)
    }

    /** The largest context this phone can hold right now, from the memory it reports. */
    fun ceiling(): Int = ContextBudget.ceiling(freeRamBytes())

    /**
     * The context this question would need if memory were free: its own tokens, the reply budget and a
     * margin for the template, rounded up to a step. Capped only by the engine's own hard limit, so the
     * memory check can compare it with what the phone allows and say which one is short.
     */
    fun wantedCtxFor(prompt: String, budget: Int): Int {
        val need = PromptTrim.estimateTokens(prompt.length) + budget + PromptTrim.CONTEXT_MARGIN
        val stepped = ((need + CTX_STEP - 1) / CTX_STEP) * CTX_STEP
        return stepped.coerceIn(N_CTX, MAX_CTX)
    }

    /** The same, held inside what this phone can actually give right now. */
    fun needCtxFor(prompt: String, budget: Int): Int = wantedCtxFor(prompt, budget).coerceIn(N_CTX, ceiling())

    override fun load(modelPath: String, cacheDir: String?, maxTokens: Int?) {
        this.maxTokens = (maxTokens ?: DEFAULT_MAX_TOKENS).coerceIn(32, MAX_MAX_TOKENS)
        modelPathRef.set(modelPath)
        val file = File(modelPath)
        val requestedCtx = if (nCtx > 0) nCtx else initialCtxFor(pin, ceiling())
        /* RAM planning already reads context_length from the GGUF. Runtime must honor that same
           training ceiling too; a larger phone/setting cannot make the model know longer context. */
        val trainedCtx = GgufMeta.read(file)?.contextTrain ?: 0
        val startCtx = contextWithinTraining(requestedCtx, trainedCtx)
        nCtxNow = startCtx
        log("opening with context " + startCtx + " (ceiling " + ceiling() + ", tier " + pin.tier + ")")
        val e = slotBound(create(file, startCtx, threads) { candidate -> GgufCheck.check(candidate, pin).ok })
        if (!e.isAvailable()) {
            backendInUse = "none"
            val why = com.builder.htmlapp.engine.NativeLoad.lastError
            throw IllegalStateException("llama native lib not loaded (libnova_llama.so)" + (if (why.isNotEmpty()) ": " + why else " (the library is not in the APK)"))
        }
        engine = e
        backendInUse = "cpu/llama.cpp"
    }

    override fun generate(system: String?, prompt: String, timeoutMs: Long, onChunk: (String) -> Unit): String =
        generate(system, prompt, timeoutMs, GenParams.tuned(), onChunk)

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
        /* كل توليد بيبدأ بعلم إلغاء نضيف: علم قديم من رد اتلغى كان بيقطع اللي بعده من أول توكن. */
        try { com.builder.htmlapp.engine.LlamaNative.clearCancel() } catch (_: Throwable) {}
        val built = buildPrompt(system, prompt)
        val configured = params.maxTokensOr(maxTokens)
        /* Reply budget is per request: a previous long prompt must not cap later short answers. */
        val want = configured
        val failures = ArrayList<String>()
        /* Counted as they happen: the last attempt also writes the trim line, so the list alone cannot
           say whether every attempt came back empty. */
        var emptyReplies = 0
        lastTrimmedChars = 0
        lastRepeatRetried = false

        /* Attempt 1: the whole question, as it is. Nothing is cut here. */
        try {
            val text = runOnce(built, prompt, budgetFor(built, want), params)
            lastStep = GenStep.AS_IS
            lastAttemptLog = failures
            if (text.isNotEmpty()) onChunk(text)
            return text
        } catch (c: Cancelled) { throw c } catch (t: Throwable) { if (t is EmptyReply) emptyReplies++; failures.add(note(GenStep.AS_IS, t)) }

        /* Attempt 2: the context grows until the whole question fits, so nothing is lost. */
        checkWanted()
        try {
            /* The estimate of how much context a question needs was wrong often enough to be worth
               dropping as a gate: the native refusal is the fact, and the answer to it is the largest
               context this phone allows. Reopening at the same size, which the estimate could cause,
               bought nothing. */
            val ceil = minOf(ceiling(), MAX_CTX)
            if (nCtxNow >= ceil) {
                throw IllegalStateException(
                    "the context is already " + nCtxNow + ", and this phone allows " + ceil +
                        " (" + ContextBudget.label(freeRamBytes()) + "), so a bigger one cannot help"
                )
            }
            reopenAt(ceil)
            val text = runOnce(built, prompt, budgetFor(built, want), params)
            lastStep = GenStep.BIGGER_CONTEXT
            lastAttemptLog = failures
            log("attempt 2 (bigger context " + nCtxNow + ") answered")
            if (text.isNotEmpty()) onChunk(text)
            return text
        } catch (c: Cancelled) { throw c } catch (t: Throwable) { if (t is EmptyReply) emptyReplies++; failures.add(note(GenStep.BIGGER_CONTEXT, t)) }

        /* Attempt 3: the only attempt that loses anything, and it says exactly what it lost. */
        checkWanted()
        try {
            val budget = minOf(budgetFor(built, want), TRIM_BUDGET)
            val fit = PromptTrim.fit(built, nCtxNow, budget)
            lastTrimmedChars = fit.droppedChars
            failures.add(fit.line())
            log(fit.line())
            val text = runOnce(fit.prompt, prompt, budget, params, tolerateTrim = true)
            lastStep = GenStep.TRIMMED_PROMPT
            lastAttemptLog = failures
            if (text.isNotEmpty()) onChunk(text)
            return text
        } catch (c: Cancelled) { throw c } catch (t: Throwable) { if (t is EmptyReply) emptyReplies++; failures.add(note(GenStep.TRIMMED_PROMPT, t)) }

        lastAttemptLog = failures
        /* Three empty replies is its own outcome and says so: a model that only wrote thinking has
           produced no answer, and the caller must not show that as an empty message with no reason. */
        val onlyEmpty = emptyReplies == 3
        throw IllegalStateException(
            if (onlyEmpty) "the model produced no answer on any of three attempts: every reply was empty after its thinking was removed"
            else "generation failed after three attempts: " + failures.joinToString("; ")
        )
    }

    override fun generateRaw(prompt: String, timeoutMs: Long, onChunk: (String) -> Unit): String =
        generateRaw(prompt, timeoutMs, GenParams.tuned(), onChunk)

    /**
     * A prompt that is already the model's own format: [buildPrompt] is not applied, so the text the
     * caller wrote is exactly what the engine sees. Used by the Qwen tool loop, which builds the
     * whole conversation (system, `<tools>` block, history, generation prompt) itself.
     *
     * The chain is shorter than [generate]'s on purpose: one attempt as it is, then one with the
     * largest context this phone allows. There is no trimmed attempt, because a tool prompt cut in
     * half is not a prompt.
     */
    fun generateRaw(prompt: String, timeoutMs: Long, params: GenParams, onChunk: (String) -> Unit): String {
        val bad = params.unsupported()
        if (bad.isNotEmpty())
            throw IllegalArgumentException("this engine cannot honour: " + bad.joinToString("; "))
        if (engine == null) throw IllegalStateException("engine not loaded")
        try { com.builder.htmlapp.engine.LlamaNative.clearCancel() } catch (_: Throwable) {}
        val want = params.maxTokensOr(maxTokens)
        lastTrimmedChars = 0
        lastRepeatRetried = false
        try {
            val text = runOnce(prompt, prompt, budgetFor(prompt, want), params)
            lastStep = GenStep.AS_IS
            if (text.isNotEmpty()) onChunk(text)
            return text
        } catch (c: Cancelled) { throw c } catch (t: Throwable) {
            lastAttemptLog = listOf(note(GenStep.AS_IS, t))
        }
        checkWanted()
        val ceil = minOf(ceiling(), MAX_CTX)
        if (nCtxNow >= ceil) {
            throw IllegalStateException(
                "the context is already " + nCtxNow + ", and this phone allows " + ceil + ", so a bigger one cannot help"
            )
        }
        reopenAt(ceil)
        val text = runOnce(prompt, prompt, budgetFor(prompt, want), params)
        lastStep = GenStep.BIGGER_CONTEXT
        if (text.isNotEmpty()) onChunk(text)
        return text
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
    private fun runOnce(prompt: String, question: String, tokens: Int, params: GenParams,
                        tolerateTrim: Boolean = false): String {
        val e = engine ?: throw IllegalStateException("engine not loaded")
        val t0 = System.currentTimeMillis()
        var p = params
        var retried = false
        var jaisWidened = false
        while (true) {
            val raw = runEngine(e, prompt, tokens, p)
            lastGenerateMs = System.currentTimeMillis() - t0
            /* The model opens on this call, not when the engine object was built. The owner is asked
               again now that it has opened, so a tier change during the load cannot come back as a reply
               from the tier he left. */
            if (!stillWanted()) throw Cancelled("generation stopped: the tier changed while the model was loading")
            val dropped = (e as? com.builder.htmlapp.engine.TrimReporting)?.lastTrimmedTokens() ?: 0
            if (dropped > 0) {
                if (!tolerateTrim) throw Trimmed(dropped)
                lastTrimmedChars += dropped * PromptTrim.CHARS_PER_TOKEN
                log("the native side dropped " + dropped + " more prompt tokens on the last attempt")
            }
            var text = if (isJaisPin()) K2HorizonPrompt.clean(raw) else Qwen3Prompt.clean(raw)
            /* Jais thinks before it answers, and a reply that runs out of tokens before the thinking
               block closes used to become EmptyReply - the owner saw an error. Ask once more with more
               room; if it still never closes, say so in one line. The thinking text is never shown. */
            if (text.isEmpty() && isJaisPin() && K2HorizonPrompt.unterminated(raw) && !jaisWidened) {
                jaisWidened = true
                val wider = (tokens + tokens / 2).coerceAtMost(maxOf(tokens, ceiling()))
                log("K2 reply ran out while thinking: one more draw with " + wider + " tokens")
                val second = runEngine(e, prompt, wider, p)
                lastGenerateMs = System.currentTimeMillis() - t0
                text = K2HorizonPrompt.clean(second)
                if (text.isEmpty() && K2HorizonPrompt.unterminated(second)) return K2HorizonPrompt.STILL_THINKING
            }
            if (text.isEmpty()) throw EmptyReply()
            val verdict = RepeatGuard.inspect(question, text)
            if (!verdict.repeated) { lastRepeat = verdict; return text }
            log("repetition caught at " + verdict.stage.label + ": " + verdict.detail)
            /* One more draw with a different seed, and only when the chain can actually give a
               different answer. Under greedy the same bytes come back, so asking again is a wasted
               decode and not a retry. */
            if (!retried && lastSamplingHonoured && (p.temperature ?: 0.0) > 0.0) {
                retried = true
                lastRepeatRetried = true
                /* السحبة التانية بتكسر اللف بعقوبة أعلى، مش بزرع تاني بس: نفس النص بيرجع مع
                   نفس التوزيع لو العقوبة زي ما هي. التوليد العادي (السحبة الأولى) ما اتغيّرش. */
                p = p.withSeed((p.seed ?: GenParams.DEFAULT_SEED) + 1).copy(
                    repeatPenalty = GenTuning.retryPenalty(p.repeatPenalty),
                    repeatLastN = GenTuning.retryLastN(p.repeatLastN)
                )
                log("repetition retry: repeat_penalty " + p.repeatPenalty + " on the last " +
                    p.repeatLastN + " tokens, seed " + p.seed)
                continue
            }
            /* Still repeating and there is no second draw to make: the reply goes back as it is and
               the verdict says what was wrong with it. Nothing is hidden. */
            lastRepeat = verdict
            return text
        }
    }

    /**
     * One call to the engine. The sampling chain is used when the engine has one; when it does not,
     * the greedy call is made and the fact is written down instead of the parameters being silently
     * dropped.
     */
    private fun runEngine(e: LlamaEngine, prompt: String, tokens: Int, params: GenParams): String {
        if (!e.honoursSampling()) {
            lastSamplingHonoured = false
            log("no sampling chain on this engine: the reply is greedy and the parameters were not applied")
            return e.generate(prompt, tokens)
        }
        lastSamplingHonoured = true
        val stops = when {
            isQwen3Pin() -> Qwen3Prompt.STOP_TOKENS
            isJaisPin() -> K2HorizonPrompt.STOP_TOKENS
            else -> emptyList()
        }
        return e.generate(prompt, tokens, params.sampling(stops))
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
     * Prefer the chat template embedded in the GGUF. Qwen3 is the only family with a deliberate
     * Kotlin fallback; a different model with an absent/unsupported template is refused rather than
     * being silently fed Qwen3 ChatML (the old behavior that broke catalog models).
     */
    private fun isQwen3Pin(): Boolean = Qwen3Prompt.isQwen3Family(pin.model, pin.repo)

    private fun isJaisPin(): Boolean =
        pin.tier == BrainPins.TIER_JAIS &&
            pin.repo.equals("IFM/Jais-3-0.9B-GGUF", ignoreCase = true)

    private fun buildPrompt(system: String?, user: String): String {
        val qwen3 = isQwen3Pin()
        val neutralize: (String) -> String =
            if (isJaisPin()) K2HorizonPrompt::neutralize else Qwen3Prompt::neutralize
        val safeSystem = neutralize(system.orEmpty()).trim()
        val safeUser = neutralize(user).trim()
        /* Qwen3 reads /no_think in the user turn. Putting it in the system message can be
           ignored by the chat template, leaving a small model thinking until its token budget ends. */
        val templateUser = if (qwen3) safeUser + "\n/no_think" else safeUser
        val native = (engine as? ChatTemplateFormatter)?.formatChat(safeSystem, templateUser)
        if (!native.isNullOrBlank()) return native
        if (qwen3) return Qwen3Prompt.build(system, user)
        throw IllegalStateException(
            "قالب محادثة الموديل ده مش مدعوم في نسخة llama.cpp الحالية؛ رفضت استخدام قالب Qwen3 على موديل مختلف."
        )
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
        val next = target.coerceAtMost(minOf(ceiling(), MAX_CTX))
        if (next <= nCtxNow) throw IllegalStateException("the context is already " + nCtxNow + ", it cannot grow to " + next)
        val wasOpen = nCtxNow
        /* The old model is freed before the new one is opened: two models on a phone is not an option,
           and a freed engine is never put back. */
        close()
        val e = slotBound(create(File(path), next, threads) { candidate -> GgufCheck.check(candidate, pin).ok })
        if (!e.isAvailable()) {
            val back = try { slotBound(create(File(path), wasOpen, threads) { candidate -> GgufCheck.check(candidate, pin).ok }) } catch (_: Throwable) { null }
            if (back != null && back.isAvailable()) {
                engine = back
                throw IllegalStateException("reopen with context " + next + " failed; the engine is open again at " + wasOpen)
            }
            throw IllegalStateException("reopen with context " + next + " failed and the engine at " + wasOpen + " could not be opened again")
        }
        /* The engine object is built here; the model itself opens on the first call. The owner is
           asked again after the build and again after that call (in runOnce), because a tier change
           between the two must not leave a model he has already rejected. */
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
 * K2 Horizon / Jais 3 response handling. The prompt opens a thinking section; its closing
 * marker separates private reasoning from the user-facing answer. Turn markers are stop sequences.
 */
object K2HorizonPrompt {
    val STOP_TOKENS: List<String> = listOf(
        "<|ifm|im_end|>",
        "<|ifm|endoftext|>",
        "<|ifm|im_start|>"
    )

    fun neutralize(text: String): String = text
        .replace("<|ifm|", "<| ifm|")
        .replace("<ifm|", "< ifm|")
        .replace("</ifm|", "</ ifm|")

    /** The markers that close the thinking block, i.e. that the model stopped thinking. */
    private val THINK_CLOSE = listOf("</ifm|think>", "</ifm|think_fast>", "</ifm|think_faster>")

    /** What the owner sees when the model never stopped thinking and there is nothing to show. */
    const val STILL_THINKING = "لسه بيفكر، جرّب تاني"

    /**
     * True when the reply never closed its thinking block.
     *
     * The opening marker comes from the *prompt*, not from the reply: the K2 template renders
     * `assistant\n<ifm|think>` at the end of the prompt, generation continues inside that block, and the
     * bridge returns the new tokens only. So a reply that carries no close marker is a thought that never
     * finished - the absence alone is the signal, and requiring an opening marker in the reply would miss
     * every real case and hand the thinking text to the owner as the answer.
     */
    fun unterminated(reply: String): Boolean = THINK_CLOSE.none { reply.contains(it) }

    fun clean(reply: String): String {
        /* No close marker: this is thinking, not an answer. "" is what tells the engine to draw again or
           to say «لسه بيفكر» - never to show the thought. */
        val closingMatch = THINK_CLOSE
            .map { marker -> marker to reply.indexOf(marker) }
            .filter { it.second >= 0 }
            .minByOrNull { it.second } ?: return ""
        var out = reply.substring(closingMatch.second + closingMatch.first.length)
        val stops = listOf("<|ifm|im_end|>", "<|ifm|endoftext|>", "<|ifm|im_start|>")
        val stopAt = stops.map { out.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: -1
        if (stopAt >= 0) out = out.substring(0, stopAt)
        return out.trim()
    }
}

/**
 * Explicit fallback for the pinned Qwen3 family only. Other GGUFs must use the template embedded in
 * their own model through llama.cpp; this builder must never be applied to an unrelated architecture.
 */
object Qwen3Prompt {
    /**
     * Qwen3.5 is published with a dotted family name. The old "Qwen3-" prefix check missed it,
     * so when llama.cpp could not expose the GGUF's embedded template the engine rejected a
     * supported Qwen-family model instead of using the known ChatML fallback and stop tokens.
     * Keep the match narrow: unrelated Qwen families must still use their own native template.
     */
    internal fun isQwen3Family(model: String, repo: String): Boolean {
        val m = model.trim()
        val r = repo.trim()
        return m.startsWith("Qwen3-", ignoreCase = true) ||
            m.startsWith("Qwen3.5-", ignoreCase = true) ||
            r.contains("/Qwen3-", ignoreCase = true) ||
            r.contains("/Qwen3.5-", ignoreCase = true)
    }

    private const val IM_START = "<|im_start|>"
    private const val IM_END = "<|im_end|>"

    /**
     * رموز نهاية الدور اللي القالب بيمليها، ودي اللي الحلقة الأصلية بتوقف عليها: نهاية الدور،
     * نهاية النص، وبداية دور جديد. التالتة مهمة لأن موديل صغير بيكمّل ويكتب <|im_start|> بنفسه،
     * وده لازم يتمسك كوقوف مش يتساب يكتب دور تاني.
     */
    val STOP_TOKENS: List<String> = listOf(IM_END, "<|endoftext|>", IM_START)

    fun build(system: String?, user: String): String {
        val sys = neutralize(system.orEmpty()).trim()
        val safeUser = neutralize(user).trim()
        /* Qwen3 reads /no_think as a directive in the user turn, not the system turn. */
        val userTurn = if (safeUser.isEmpty()) "/no_think" else safeUser + "\n/no_think"
        return IM_START + "system\n" + sys + IM_END + "\n" +
            IM_START + "user\n" + userTurn + IM_END + "\n" +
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
        /* الموديل اللي عدّى نهاية دوره بيبدأ يكتب الدور اللي بعده. اللي بعد أول علامة دور مش جزء
           من الرد ده، فبيتشال كله مش العلامة لوحدها. */
        val nextTurn = out.indexOf(IM_START)
        val endTurn = out.indexOf(IM_END)
        val cutAt = listOf(nextTurn, endTurn).filter { it >= 0 }.minOrNull() ?: -1
        if (cutAt >= 0) out = out.substring(0, cutAt)
        return out.trim()
    }
}

/**
 * The last attempt's move: drop the oldest lines of the question until what is left fits the context.
 * The template and the system turn stay; only the question's own lines are dropped, whole lines at a
 * time, and the count of what went is returned so the log and the screen can state it.
 */
object PromptTrim {
    /**
     * Two characters per token: the ratio used to decide how much of a question fits.
     *
     * The rest of the app measures with three, which is right for English and wrong for Arabic, where
     * a letter with its marks costs more tokens. Guessing low keeps a question that is too long for
     * the context from being trimmed to a size that is still too long, which is exactly how three
     * attempts used to fail one after another.
     */
    const val CHARS_PER_TOKEN = 2

    /** Room kept free in the context for the template and the reply's own markers. */
    const val CONTEXT_MARGIN = 128

    private const val USER_OPEN = "<|im_start|>user\n"
    private const val IM_END = "<|im_end|>"
    private const val K2_USER_OPEN = "<|ifm|im_start|>user\n"
    private const val K2_IM_END = "<|ifm|im_end|>"

    fun estimateTokens(chars: Int): Int = (chars + CHARS_PER_TOKEN - 1) / CHARS_PER_TOKEN

    data class Fit(val prompt: String, val droppedChars: Int, val droppedLines: Int, val keptChars: Int) {
        fun line(): String =
            "attempt 3 (trimmed-prompt) dropped " + droppedChars + " chars in " + droppedLines +
                " lines, kept " + keptChars
    }

    fun fit(prompt: String, nCtx: Int, budget: Int): Fit {
        val limit = (nCtx - budget - CONTEXT_MARGIN) * CHARS_PER_TOKEN
        if (prompt.length <= limit) return Fit(prompt, 0, 0, prompt.length)
        val userMarkers = listOf(USER_OPEN, K2_USER_OPEN)
        val selected = userMarkers
            .map { marker -> marker to prompt.indexOf(marker) }
            .filter { it.second >= 0 }
            .minByOrNull { it.second }
        /* Not one of this engine's known templates: nothing here is safe to cut, so nothing is cut. */
        if (selected == null) return Fit(prompt, 0, 0, prompt.length)
        val userOpen = selected.first
        val head = selected.second
        val bodyStart = head + userOpen.length
        val endMarker = if (userOpen == K2_USER_OPEN) K2_IM_END else IM_END
        val endAt = prompt.indexOf(endMarker, bodyStart)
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

/**
 * How much context this phone can hold, computed from the memory it has at that moment.
 *
 * On a phone there is no separate video memory: the model, its context and everything else come out of
 * one RAM budget. Raising the context therefore does not just cost speed, it can cost the process. The
 * ceiling is the memory available right now, divided by what one context token costs, rounded down to a
 * step and never above the engine's own hard limit.
 *
 * The number passed in is the system's own "available memory" (ActivityManager.MemoryInfo.availMem, via
 * AndroidProbes.availRamBytes). That figure is what the system can still hand out, so the model already
 * loaded is counted as used and its bytes are NOT subtracted again here: doing that would charge the
 * model twice and hold the ceiling at the minimum on a phone that has room.
 *
 * A memory reading that failed (zero or negative) does not fall back to the engine's hard limit: it
 * falls back to the smallest context, and the diagnostics say the reading failed and the ceiling is
 * conservative. An unmeasured ceiling is not a licence to open the biggest one.
 *
 * The per-token cost is a conservative figure for the tiers this app ships: the KV cache of the 4B tier
 * is about 147 KiB per token, and this is set above it, so the estimate errs towards a smaller context.
 */
object ContextBudget {
    /** Bytes of KV cache one context token costs, above the largest tier this app ships. */
    const val BYTES_PER_TOKEN = 160L * 1024L

    const val MIN_CTX = 2048
    const val STEP = 1024

    /**
     * [availableBytes] is the system's available memory, which already leaves out what this app holds.
     * A reading of zero or less means the phone could not be read: the smallest context is used.
     */
    fun ceiling(availableBytes: Long): Int {
        if (availableBytes <= 0L) return MIN_CTX
        val tokens = availableBytes / BYTES_PER_TOKEN
        val stepped = (tokens / STEP * STEP).toInt()
        return stepped.coerceIn(MIN_CTX, GgufEngine.MAX_CTX)
    }

    /** The same number in words, for a failure line that has to say what the phone has. */
    fun label(availableBytes: Long): String {
        if (availableBytes <= 0L) return "the phone's memory could not be read, so the smallest context was used"
        return (availableBytes / (1024L * 1024L)).toString() + " MB available to the app"
    }

    /** Empty when the reading worked; otherwise the diagnostics line says the ceiling is a guess. */
    fun diagNote(availableBytes: Long): String =
        if (availableBytes <= 0L) "(ram unread: conservative)" else ""
}
