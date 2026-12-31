package com.builder.htmlapp.localbrain

/** Memory numbers read from the running process. Real values only; never estimated. */
data class MemorySnapshot(val pssKb: Long, val javaHeapUsedKb: Long, val nativeHeapKb: Long)

fun interface MemoryProbe { fun snapshot(): MemorySnapshot }

/**
 * What opening the model cost, split where the cost actually is: checking the file, mapping the
 * weights, creating the context/KV. [loadMs] is the wall clock the manager measured; the three
 * details are the engine's own readings, and stay -1 when the engine cannot measure them.
 */
data class LoadMetrics(
    val loadMs: Long,
    val before: MemorySnapshot?,
    val after: MemorySnapshot?,
    val verifyMs: Long = -1L,
    val openMs: Long = -1L,
    val initMs: Long = -1L
)

/**
 * What the engine measured for one reply, in the order nativeStats returns it: [evaluated] tokens it
 * had to evaluate this call, [kept] tokens it reused from the previous call's context, [trimmed]
 * tokens it had to drop to fit, [inContext] tokens now in the context, [nCtx] the context size the
 * engine is really running with (not the one that was asked for).
 */
data class TokenCounts(
    val evaluated: Int,
    val kept: Int,
    val trimmed: Int,
    val inContext: Int,
    val nCtx: Int
) {
    companion object {
        /** Exactly five ints, or it is not a reading: a short array would become a made-up number. */
        fun of(raw: IntArray?): TokenCounts? =
            if (raw != null && raw.size == 5) TokenCounts(raw[0], raw[1], raw[2], raw[3], raw[4]) else null
    }
}

/**
 * Timings of one reply. [charsPerSec] is a character rate. [genMs] is the wall clock around the
 * generation call itself, and [tokensPerSec] divides the tokens the engine says it evaluated by that
 * time. Both are null when there is nothing measured behind them, never a guess.
 */
data class ReplyMetrics(
    val firstChunkMs: Long,
    val totalMs: Long,
    val chunks: Int,
    val chars: Int,
    val memory: MemorySnapshot?,
    val genMs: Long = -1L,
    val tokens: TokenCounts? = null,
    /** Time spent opening the model for this request; zero when it was already loaded. */
    val loadMs: Long = 0L,
    /** Tokens the tokenizer produced for the prompt, straight from the engine. 0 = not reported. */
    val promptTokens: Int = 0
) {
    val charsPerSec: Double? get() = if (totalMs > 0) chars * 1000.0 / totalMs else null
    val tokensPerSec: Double? get() = if (tokens != null && genMs > 0) tokens.evaluated * 1000.0 / genMs else null
}

/**
 * The fields the page reads about the cost of the last reply, in one place so a test can hold them:
 * what goes into statusJson is exactly what the engine reported.
 */
object BrainStatsFields {
    fun of(m: ReplyMetrics?): Map<String, Any> {
        val t = m?.tokens
        val rate = m?.tokensPerSec
        val out = LinkedHashMap<String, Any>()
        out["tokensPerSec"] = if (rate != null) Math.round(rate * 10.0) / 10.0 else 0.0
        out["tokensEvaluated"] = t?.evaluated ?: 0
        out["tokensKept"] = t?.kept ?: 0
        out["tokensTrimmed"] = t?.trimmed ?: 0
        out["tokensInContext"] = t?.inContext ?: 0
        out["nCtxReal"] = t?.nCtx ?: 0
        out["genMs"] = if (m != null && m.genMs > 0) m.genMs else 0L
        out["loadMs"] = m?.loadMs ?: 0L
        out["firstResponseMs"] = if (m != null) m.loadMs + m.firstChunkMs else 0L
        /* ٣١ ديسمبر: الرقم الحقيقي للبرومبت + تقسيم زمن الفتح، عشان التحسين يتقاس مش يتوصف. */
        out["promptTokens"] = m?.promptTokens ?: 0
        out["firstTokenMs"] = m?.firstChunkMs ?: 0L
        out["trimmed"] = (t?.trimmed ?: 0) > 0
        return out
    }
}

/** Bounded in-memory log of what happened, for the developer screen and tests. */
class BrainLog(private val max: Int = 200, private val sink: (String) -> Unit = {}) {
    private val lines = ArrayList<String>()
    @Synchronized fun add(line: String) {
        if (lines.size >= max) lines.removeAt(0)
        lines.add(line)
        try { sink(line) } catch (_: Throwable) {}
    }
    @Synchronized fun all(): List<String> = lines.toList()
    @Synchronized fun clear() { lines.clear() }
}
