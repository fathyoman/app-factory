package com.builder.htmlapp.engine

import android.content.Context
import com.builder.htmlapp.localbrain.EngineChoice
import com.builder.htmlapp.localbrain.EngineKind
import com.builder.htmlapp.localbrain.GgufBrain
import com.builder.htmlapp.localbrain.GenResult
import com.builder.htmlapp.localbrain.LocalBrain

/**
 * Adapter for Nova's selected on-device engine.
 *
 * Agent and chat share the process-wide manager. The engine choice is checked for every request,
 * so the agent cannot keep sending work to GGUF after the owner selected LiteRT-LM (or vice versa).
 */
class GgufBrainModelClient(
    private val generate: (String?, String) -> GenResult
) : ModelClient {
    override fun decide(system: String, user: String): String =
        when (val result = generate(system, user)) {
            is GenResult.Ok -> result.text
            is GenResult.Failed -> throw IllegalStateException(result.reason)
        }

    companion object {
        /** Build an adapter over the same selected manager used by Nova's local chat brain. */
        @JvmStatic
        fun forContext(context: Context): GgufBrainModelClient {
            val app = context.applicationContext
            /* تذكرة جيل جديدة لكل طلب: من غيرها أي إلغاء سابق بيسيب تذكرة ميتة والطلب ده يفشل
               فورًا. مش جوه generate نفسها عشان حلقة الأدوات مايتلغاش إلغاء وسطها (٣١ ديسمبر). */
            GgufBrain.beginGeneration()
            return GgufBrainModelClient { system, user ->
                val manager = selectedLocalManager(
                    EngineChoice.get(app),
                    { GgufBrain.manager(app) },
                    { LocalBrain.manager(app) }
                )
                manager.generate(system, user)
            }
        }
    }
}

/** Pure dispatch seam, kept small so both engine choices are covered by JVM tests. */
internal fun <T> selectedLocalManager(
    kind: EngineKind,
    gguf: () -> T,
    litert: () -> T
): T = when (kind) {
    EngineKind.GGUF -> gguf()
    EngineKind.LITERTLM -> litert()
}
