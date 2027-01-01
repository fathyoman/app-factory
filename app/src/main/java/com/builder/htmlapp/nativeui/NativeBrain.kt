package com.builder.htmlapp.nativeui

import android.content.Context
import com.builder.htmlapp.localbrain.EngineChoice
import com.builder.htmlapp.localbrain.EngineKind
import com.builder.htmlapp.localbrain.GenResult
import com.builder.htmlapp.localbrain.GgufBrain
import com.builder.htmlapp.localbrain.LocalBrain
import com.builder.htmlapp.localbrain.LocalBrainManager
import java.util.concurrent.Executors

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

    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "nova-native-chat").apply { isDaemon = true }
    }

    fun ask(
        ctx: Context,
        system: String,
        prompt: String,
        onChunk: (String) -> Unit,
        done: (Answer) -> Unit
    ) {
        val app = ctx.applicationContext
        worker.execute {
            val answer = try {
                run(app, system, prompt, onChunk)
            } catch (t: Throwable) {
                Answer.Failed(t.javaClass.simpleName + ": " + (t.message ?: ""), "ENGINE")
            }
            done(answer)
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

    /** زر «وقّف»: إلغاء التوليد الشغال. */
    fun stop() {
        try { GgufBrain.cancelGeneration() } catch (_: Throwable) {}
    }
}
