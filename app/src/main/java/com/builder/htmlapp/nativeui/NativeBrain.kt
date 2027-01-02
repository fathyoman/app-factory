package com.builder.htmlapp.nativeui

import android.content.Context
import com.builder.htmlapp.localbrain.EngineChoice
import com.builder.htmlapp.localbrain.EngineKind
import com.builder.htmlapp.localbrain.GenResult
import com.builder.htmlapp.localbrain.GgufBrain
import com.builder.htmlapp.localbrain.LocalBrain
import com.builder.htmlapp.localbrain.LocalBrainManager
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit


/**
 * المكان الوحيد اللي الشاشة الأصلية بتكلّم منه الموديل اللي على الموبايل.
 *
 * نفس اختيار المحرك اللي الجسر بيستخدمه (EngineChoice: GGUF أو LiteRT-LM)، ونفس حارس
 * «العامل علّق» اللي NovaBrain بيستخدمه، عشان الواجهتين مايختلفوش في حاجة أساسية.
 * الشغل كله على خيط واحد جانب الواجهة: الرد بيتدفّق بالحتت، والشاشة مابتتجمّدش.
 */
object NativeBrain {

    sealed class Answer {
        data class Ok(val text: String) : Answer()
        data class Failed(val reason: String, val kind: String) : Answer()
    }

    /**
     * أقصى وقت تقعد فيه الشاشة مستنية. المحرك نفسه عنده مهلة، وده حزام تاني للحالة اللي المحرك
     * فيها معلّق فعلًا: الشاشة بتقول «اتأخر» وبتفضى، والمحاولة الأصلية بتكمّل في الخلفية ونتيجتها
     * بتترمي — أحسن من زرار «وقّف» مايردّش.
     */
    const val WATCHDOG_MS = 95_000L

    /** مهلة قصيرة بعد الإلغاء قبل ما القفل يتفك لو المحرك ما رجعش. */
    const val RELEASE_GRACE_MS = 5_000L

    /** رد شغال بالفعل؟ واحد بس في المرة: الخيط واحد، والطابور معناه سؤال مستني من غير ما يدري. */
    @Volatile private var inFlight = false

    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "nova-native-chat").apply { isDaemon = true }
    }
    private val watchdog: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "nova-native-watchdog").apply { isDaemon = true }
    }

    fun ask(
        ctx: Context,
        system: String,
        prompt: String,
        onChunk: (String) -> Unit,
        done: (Answer) -> Unit
    ) {
        val app = ctx.applicationContext
        /* طلب والتاني شغال: بنقولها له بدل ما الطلب يصطف بصمت ورا توليد ممكن يكون علّق. */
        if (!BrainAsk.canStart(inFlight)) {
            done(Answer.Failed(BrainAsk.busyText(), BrainAsk.KIND_BUSY))
            return
        }
        inFlight = true
        val gate = AnswerGate()
        val deliver: (Answer) -> Unit = { a -> gate.deliver { done(a) } }
        watchdog.schedule({
            /* المهلة بتلغي التوليد فعلًا قبل ما تقول إنه طال: قبل كده كانت بتسيب المحرك بيكمّل
               وشغله بيترمي، والشغل اللي بعده بيصطف على نفس الخيط. */
            try { stop(app) } catch (_: Throwable) {}
            deliver(Answer.Failed(BrainAsk.timeoutText(), BrainAsk.KIND_TIMEOUT))
            /* لو الإلغاء ما رجعش بالخيط بسرعة، بنفكّ القفل بعد مهلة قصيرة — تطبيق «مشغول»
               للأبد أسوأ من محاولة جديدة، واللوج بيقول إن ده اللي حصل. */
            watchdog.schedule({
                if (inFlight) {
                    inFlight = false
                    android.util.Log.i("NOVA_CHAT", "watchdog: المحرك ما رجعش بعد الإلغاء — فكيت القفل")
                }
            }, RELEASE_GRACE_MS, TimeUnit.MILLISECONDS)
        }, WATCHDOG_MS, TimeUnit.MILLISECONDS)
        worker.execute {
            val answer = try {
                run(app, system, prompt, onChunk)
            } catch (t: Throwable) {
                Answer.Failed(t.javaClass.simpleName + ": " + (t.message ?: ""), "ENGINE")
            }
            inFlight = false
            deliver(answer)
        }
    }

    private fun run(app: Context, system: String, prompt: String, onChunk: (String) -> Unit): Answer {
        /* عامل علّق: الرسالة بتظهر فورًا، ومش بنبدأ تحميل ولا استدلال تاني وهو ممكن يكون شغال. */
        GgufBrain.hungMessage()?.let { return Answer.Failed(it, "ENGINE") }
        GgufBrain.beginGeneration()
        val manager: LocalBrainManager =
            if (EngineChoice.get(app) == EngineKind.LITERTLM) LocalBrain.manager(app) else GgufBrain.manager(app)
        return when (val r = manager.generate(system.ifBlank { null }, prompt, onChunk)) {
            is GenResult.Ok -> Answer.Ok(r.text.trim())
            is GenResult.Failed -> Answer.Failed(r.reason, r.kind.name)
        }
    }

    /**
     * زر «وقّف»: بيلغي المحرك الشغال فعلًا. قبل كده كان بينادي GgufBrain دايمًا، فلو المحرك
     * LiteRT الإلغاء كان بيروح لمحرك مش شغال والمحرك الحقيقي بيكمّل.
     */
    fun stop(ctx: Context?) {
        val app = ctx?.applicationContext
        val kind = try { if (app != null) EngineChoice.get(app) else EngineKind.GGUF } catch (_: Throwable) { EngineKind.GGUF }
        if (kind == EngineKind.LITERTLM) {
            try { LocalBrain.current()?.cancel() } catch (_: Throwable) {}
            try { LocalBrain.unload() } catch (_: Throwable) {}
        } else {
            try { GgufBrain.cancelGeneration() } catch (_: Throwable) {}
        }
    }
}
