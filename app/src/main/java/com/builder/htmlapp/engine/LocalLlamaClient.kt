package com.builder.htmlapp.engine

import java.io.File
import java.security.MessageDigest

/** The native side (llama.cpp through JNI). Production code supplies it later; tests use a fake. */
interface LlamaEngine {
    fun isAvailable(): Boolean
    /** Runs the model on the phone. No network. Returns the generated text. */
    fun generate(prompt: String, maxTokens: Int): String

    /**
     * Frees what the engine holds. Called when the owner of the engine is done with it, so a model
     * that is no longer wanted does not stay in memory after its reference is dropped. Engines with
     * nothing to free keep this as it is.
     */
    fun close() {}

    /**
     * Whether this engine runs a real sampling chain. The JNI engine does; an engine without a
     * sampler says so instead of accepting parameters it cannot honour.
     */
    fun honoursSampling(): Boolean = false

    /**
     * Generates with a sampling chain. Only call it when [honoursSampling] is true; an engine that
     * cannot honour the parameters throws instead of quietly returning a greedy reply.
     */
    fun generate(prompt: String, maxTokens: Int, sampling: SamplingParams): String =
        throw UnsupportedOperationException("this engine has no sampling chain")
}

/**
 * An engine whose native side can say how much of the prompt it dropped to make room. A reply that
 * came back after the prompt was trimmed is not the answer to the question that was asked, so the
 * caller has to be able to tell it apart from a normal one.
 */
interface TrimReporting {
    fun lastTrimmedTokens(): Int
}

/** Default local model: Qwen2.5-1.5B-Instruct Q4_K_M (Apache-2.0), pinned by size and sha256. Downloaded in the app, never in git. */
object LlamaModel {
    const val FILE_NAME = "qwen2.5-1.5b-instruct-q4_k_m.gguf"
    const val SIZE_BYTES = 1_117_320_736L
    const val SHA256 = "6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e"

    /** True only when the file has the pinned size and hash. A partial or swapped download is rejected. */
    fun verify(file: File, size: Long = SIZE_BYTES, sha256: String = SHA256): Boolean {
        if (!file.isFile || file.length() != size) return false
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { s ->
            val buf = ByteArray(1 shl 16)
            while (true) { val n = s.read(buf); if (n <= 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { b -> Integer.toHexString((b.toInt() and 0xff) + 0x100).substring(1) }.equals(sha256, ignoreCase = true)
    }
}

/**
 * Local model behind the same ModelClient interface as Ollama and Gemini, so ModelRouter and the gates
 * treat it like any other backend: the model only proposes, RiskGate/ApprovalGate/AppPolicy decide.
 * When the native engine is missing it throws, so a FallbackClient moves on to Ollama or Gemini.
 */
class LocalLlamaClient(private val engine: LlamaEngine, private val maxTokens: Int = 256) : ModelClient {
    override fun decide(system: String, user: String): String {
        if (!engine.isAvailable()) {
            val why = (engine as? GuardedLlamaEngine)?.problemText()
            throw IllegalStateException(why ?: "llama not available")
        }
        val out = engine.generate(chatMl(system, user), maxTokens.coerceIn(16, 1024))
        return out.substringBefore("<|im_end|>").trim()
    }

    companion object {
        /** Qwen2.5 ChatML prompt. */
        fun chatMl(system: String, user: String): String =
            "<|im_start|>system\n" + neutralize(system).trim() + "<|im_end|>\n" +
                "<|im_start|>user\n" + neutralize(user).trim() + "<|im_end|>\n" +
                "<|im_start|>assistant\n"

        /** Screen text must not forge ChatML turns: break both special tokens with a space after the bar. */
        internal fun neutralize(text: String): String =
            text.replace("<|im_start|>", "<| im_start|>").replace("<|im_end|>", "<| im_end|>")
    }
}

