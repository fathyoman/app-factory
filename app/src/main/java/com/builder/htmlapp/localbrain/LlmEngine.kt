package com.builder.htmlapp.localbrain

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** The only seam to the native runtime. Tests use a fake; the app uses [LiteRtLmEngine]. */
interface LlmEngine {
    fun load(modelPath: String, cacheDir: String?, maxTokens: Int?)
    /** Blocking. Calls [onChunk] for each streamed piece. Returns the full reply. */
    fun generate(system: String?, prompt: String, timeoutMs: Long, onChunk: (String) -> Unit): String
    fun close()

    /**
     * What the last reply cost: five ints as nativeStats returns them, or null when this engine does
     * not count. The default is null so an engine that cannot measure says so instead of inventing a
     * number the screen would then show as if it were real.
     */
    fun lastStats(): IntArray? = null

    /**
     * Sends a prompt that is already the model's own format, with no chat template applied on top.
     * Null when this engine has no such path: LiteRT-LM builds the prompt itself, so a caller that
     * owns the whole text (the Qwen tool loop) can only run on the llama.cpp engine.
     */
    fun generateRaw(prompt: String, timeoutMs: Long, onChunk: (String) -> Unit): String? = null
}

/**
 * An engine that can say how long opening the model took, in the two steps that cost anything:
 * verifying the file, mapping the weights, creating the context. [openTimings] returns
 * [verifyMs, loadMs, ctxMs], or null when the model has not been opened yet — never zeros pretending
 * to be measurements.
 */
interface OpenTimingReporter { fun openTimings(): LongArray? }

/** An engine that can say how many tokens the tokenizer produced for the last prompt. */
interface PromptTokenReporter { fun promptTokens(): Int }

/**
 * LiteRT-LM 0.18.1 (Kotlin API): Engine, Conversation, MessageCallback.
 *
 * The pinned model is Qwen3-1.7B 4-bit. Its model card says the GPU path is the fast one and the CPU
 * path decodes slowly, so load() tries the GPU backend first and falls back to the CPU when the
 * device cannot bring it up. The card also says thinking is on unless enable_thinking is false, so
 * every conversation carries that flag: without it the reply arrives on the thought channel.
 */
class LiteRtLmEngine : LlmEngine {
    @Volatile private var engine: Engine? = null

    /** Which backend actually came up, for the setup screen. */
    @Volatile var backendInUse: String = "none"
        private set

    override fun load(modelPath: String, cacheDir: String?, maxTokens: Int?) {
        var last: Throwable? = null
        for (backend in listOf(Backend.GPU(), Backend.CPU())) {
            val e = Engine(
                EngineConfig(
                    modelPath = modelPath,
                    backend = backend,
                    maxNumTokens = maxTokens,
                    cacheDir = cacheDir
                )
            )
            try {
                e.initialize()
                engine = e
                backendInUse = backend.toString()
                return
            } catch (t: Throwable) {
                last = t
                try { e.close() } catch (_: Throwable) {}
            }
        }
        backendInUse = "none"
        throw last ?: IllegalStateException("engine failed to load")
    }

    private fun conversationConfig(system: String?): ConversationConfig {
        val noThinking = mapOf<String, Any>("enable_thinking" to false)
        return if (system.isNullOrBlank()) ConversationConfig(extraContext = noThinking)
        else ConversationConfig(systemInstruction = Contents.of(system), extraContext = noThinking)
    }

    override fun generate(system: String?, prompt: String, timeoutMs: Long, onChunk: (String) -> Unit): String {
        val e = engine ?: throw IllegalStateException("engine not loaded")
        val conv = e.createConversation(conversationConfig(system))
        try {
            val sb = StringBuilder()
            val latch = CountDownLatch(1)
            var failure: Throwable? = null
            conv.sendMessageAsync(Message.user(prompt), object : MessageCallback {
                override fun onMessage(message: Message) {
                    val piece = message.contents.contents
                        .filterIsInstance<Content.Text>()
                        .joinToString("") { it.text }
                    if (piece.isNotEmpty()) {
                        synchronized(sb) { sb.append(piece) }
                        onChunk(piece)
                    }
                }
                override fun onDone() { latch.countDown() }
                override fun onError(throwable: Throwable) { failure = throwable; latch.countDown() }
            })
            if (!latch.await(timeoutMs, TimeUnit.MILLISECONDS)) {
                try { conv.cancelProcess() } catch (_: Throwable) {}
                throw TimeoutException("generation timed out after $timeoutMs ms")
            }
            failure?.let { throw it }
            return synchronized(sb) { sb.toString() }
        } finally {
            try { conv.close() } catch (_: Throwable) {}
        }
    }

    override fun close() {
        val e = engine
        engine = null
        backendInUse = "none"
        try { e?.close() } catch (_: Throwable) {}
    }
}
