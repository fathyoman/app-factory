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
 * Agent and chat share the process-wide manager. The selected engine is read for each request,
 * so changing GGUF/LiteRT-LM never leaves the agent pinned to the other engine.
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
        /** Build a client that follows the same engine selector as Nova's local chat. */
        @JvmStatic
        fun forContext(context: Context): ModelClient {
            val app = context.applicationContext
            val gguf = GgufBrainModelClient { system, user ->
                GgufBrain.manager(app).generate(system, user)
            }
            val litert = GgufBrainModelClient { system, user ->
                LocalBrain.manager(app).generate(system, user)
            }
            return SelectedLocalEngineClient({ EngineChoice.get(app) }, gguf, litert)
        }
    }
}

/** Small, testable dispatch layer: every request follows the currently selected on-device engine. */
internal class SelectedLocalEngineClient(
    private val selected: () -> EngineKind,
    private val gguf: ModelClient,
    private val litert: ModelClient
) : ModelClient {
    override fun decide(system: String, user: String): String =
        when (selected()) {
            EngineKind.GGUF -> gguf.decide(system, user)
            EngineKind.LITERTLM -> litert.decide(system, user)
        }
}
