package com.builder.htmlapp.engine

import com.builder.htmlapp.localbrain.Qwen3Prompt
import java.io.File
import java.security.MessageDigest

/** The native side (llama.cpp through JNI). Production code supplies it later; tests use a fake. */
interface LlamaEngine {
    /** Opens the native model and reserves its memory on a worker thread. */
    fun preload() {}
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

/** A native GGUF engine can format a system/user turn with the chat template stored in that model. */
interface ChatTemplateFormatter {
    /** Returns null only when the model has no template or llama.cpp cannot apply it. */
    fun formatChat(system: String?, user: String): String?
}

/**
 * The on-device model this path loads.
 *
 * It used to be a second pin of its own - Qwen2.5-1.5B, 1,117,320,736 bytes - while the brain screen
 * downloaded Qwen3-0.6B, 396,705,472 bytes, so the app had two models under one name and the phone
 * report named a file the downloader never fetched. The definition now comes from
 * [com.builder.htmlapp.localbrain.BrainPins.SMALL], the same object the tier picker and the downloader
 * read, so the size, the hash and the file name cannot disagree again.
 *
 * Which tier a phone gets is decided by its free RAM (BrainPins.pick), not here: Fathy's phone showed
 * 2.1 GB free, below the 2.2 GB the 1.7B tier needs, so it gets the 0.6B one.
 */
object LlamaModel {
    /* @JvmField, because the Java call sites read these as static fields (NovaCommands, MainActivity). */
    @JvmField val FILE_NAME: String = com.builder.htmlapp.localbrain.BrainPins.SMALL.file
    @JvmField val SIZE_BYTES: Long = com.builder.htmlapp.localbrain.BrainPins.SMALL.bytes
    @JvmField val SHA256: String = com.builder.htmlapp.localbrain.BrainPins.SMALL.sha256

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
        val out = engine.generate(Qwen3Prompt.build(system, user), maxTokens.coerceIn(16, 1024))
        return Qwen3Prompt.clean(out)
    }

    companion object {
        /** All shipped brain tiers are Qwen3: use its no-think ChatML template. */
        fun chatMl(system: String, user: String): String = Qwen3Prompt.build(system, user)

        /** Screen text must not forge ChatML turns. */
        internal fun neutralize(text: String): String = Qwen3Prompt.neutralize(text)
    }
}

