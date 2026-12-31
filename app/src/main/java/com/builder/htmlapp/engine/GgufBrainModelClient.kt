package com.builder.htmlapp.engine

import android.content.Context
import com.builder.htmlapp.localbrain.GgufBrain
import com.builder.htmlapp.localbrain.GenResult

/**
 * Agent adapter for the one process-wide GGUF brain.
 *
 * Chat and agent requests must not create separate llama.cpp contexts for the same model: the native
 * model is large, and the brain manager already owns the process-wide HeavyModelSlot. Routing agent
 * inference through this adapter reuses that manager and its loaded engine instead of opening a
 * second JniLlamaEngine that would contend for the slot or duplicate native memory.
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
        /** Build an adapter over the exact manager used by Nova's local chat brain. */
        @JvmStatic
        fun forContext(context: Context): GgufBrainModelClient {
            val app = context.applicationContext
            /* تذكرة جيل جديدة لكل طلب: من غيرها أي إلغاء سابق بيسيب تذكرة ميتة والطلب ده يفشل
               فورًا. مش جوه generate نفسها عشان حلقة الأدوات مايتلغاش إلغاء وسطها (٣١ ديسمبر). */
            GgufBrain.beginGeneration()
            return GgufBrainModelClient { system, user ->
                GgufBrain.manager(app).generate(system, user)
            }
        }
    }
}
