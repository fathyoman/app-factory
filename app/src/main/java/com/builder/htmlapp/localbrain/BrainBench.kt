package com.builder.htmlapp.localbrain

import android.content.Context

/**
 * «قيس الموديل»: قياس واحد كامل للموديل المحلي على الجهاز ده، من جوّه التطبيق وبإعداده الحقيقي.
 *
 * ليه موجود: الأرقام كلها كانت بتتقاس فعلًا ([ReplyMetrics]: زمن أول حتة، زمن التوليد، التوكنز اللي
 * المحرك قال إنه قيّمها، وحجم العملية)، بس مفيش طريقة تطلب القياس من غير ما تسأل سؤال وتستنى رد.
 * الأمر ده بيسأل سؤال ثابت قصير ويرجّع سطر واحد بالأرقام، أو سبب الفشل بنوعه ([FailureKind]).
 *
 * مفيش رقم هنا محسوب بالتخمين: كل حقل جاي من المحرك أو من ساعة النظام، واللي مش مقاس بيقول إنه
 * مش مقاس بدل ما يتحسب.
 */
object BrainBench {
    const val TAG = "NOVA_BENCH"
    const val SYSTEM = "أنت مساعد مختصر. رد بجملة واحدة قصيرة."
    const val PROMPT = "اكتب جملة واحدة قصيرة عن القاهرة."

    data class Result(val ok: Boolean, val line: String)

    fun run(ctx: Context, onChunk: (String) -> Unit = {}): Result {
        val app = ctx.applicationContext
        /* المحرك المختار الأول: القياس ده بيقيس llama.cpp، فلو المختار LiteRT-LM الرد بيقول كده
           بدل ما يحمّل محرك تاني ويسمّي أرقامه «قياس الموديل». */
        val engine = try { EngineChoice.get(app) } catch (_: Throwable) { EngineKind.GGUF }
        BenchGate.refusal(engine)?.let { return Result(false, it) }
        val engineName = BenchGate.engineName(engine)
        val manager = try {
            GgufBrain.manager(app)
        } catch (t: Throwable) {
            return Result(false, engineName + ": " + where("المحرك", t))
        }
        /* التحميل برّه زمن التوليد: زمن التحميل رقم لوحده، ومش داخل في التوكن/ثانية. */
        val loadStart = System.currentTimeMillis()
        val loaded = try {
            manager.load()
        } catch (t: Throwable) {
            LoadResult.Failed(where("التحميل", t), FailureKind.ENGINE)
        }
        val loadMs = System.currentTimeMillis() - loadStart
        if (loaded is LoadResult.Failed) {
            return Result(false, engineName + ": الموديل ماتحمّلش (" + loaded.kind + "): " + loaded.reason)
        }
        val r = try {
            manager.generate(SYSTEM, PROMPT, onChunk)
        } catch (t: Throwable) {
            return Result(false, engineName + ": " + where("التوليد", t))
        }
        return when (r) {
            is GenResult.Ok -> Result(true, line(r.metrics, loadMs, engine))
            is GenResult.Failed -> Result(false, engineName + ": التوليد فشل (" + r.kind + "): " + r.reason)
        }
    }

    /**
     * سطر واحد: كل رقم مقاس ومكتوب جانبه إيه هو، عشان مايتقريش على إنه حاجة تانية.
     * [engine] اسم المحرك اللي اتقاس بيتكتب في أول السطر، لأن رقم محرك مايتقريش على إنه رقم التاني.
     */
    fun line(m: ReplyMetrics, loadMs: Long, engine: EngineKind = EngineKind.GGUF): String {
        val t = m.tokens
        val rate = m.tokensPerSec
        val perToken = if (t != null && t.evaluated > 0 && m.genMs > 0) m.genMs / t.evaluated else -1L
        val sb = StringBuilder("قياس الموديل (" + BenchGate.engineName(engine) + "): تحميل ")
        sb.append(loadMs).append(" مللي")
        sb.append(" · أول حتة ").append(m.firstChunkMs).append(" مللي")
        if (rate != null) sb.append(" · ").append(Math.round(rate * 10.0) / 10.0).append(" توكن/ث")
        else sb.append(" · السرعة مش مقاسة")
        if (perToken > 0) sb.append(" (").append(perToken).append(" مللي/توكن)")
        if (t != null) {
            sb.append(" · ").append(t.evaluated).append(" توكن في ").append(m.genMs).append(" مللي")
            sb.append(" · سياق ").append(t.inContext).append("/").append(t.nCtx)
        }
        sb.append(" · ").append(m.chunks).append(" حتة")
        sb.append(" · رام ").append((m.memory?.pssKb ?: -1L) / 1024).append(" ميجا")
        return sb.toString()
    }

    private fun where(step: String, t: Throwable): String =
        step + " فشل: " + t.javaClass.simpleName + ": " + (t.message ?: "")
}
