package com.builder.htmlapp.engine.tts

/**
 * What every offline voice backend has to answer, so the model can be swapped without rewriting the
 * path that speaks.
 *
 * A backend produces mono 16-bit PCM at the rate it declares. Nothing downstream needs to know which
 * model made it, and a backend that cannot speak says why instead of returning empty audio that plays
 * as silence.
 */
interface TtsBackend {

    /** The model id this backend speaks for; it must exist in [TtsPins]. */
    val modelId: String

    /** The rate of the samples it returns. Read from the registry, not from the model at runtime. */
    val sampleRate: Int

    /** True when the files are on disk, verified, and the runtime loaded. */
    fun ready(): Boolean

    /**
     * Speak [text] with the voice [voiceId] (one of the model's voices). Returns 16-bit mono PCM.
     * Throws when it cannot, with a message a person can read; never returns empty audio.
     */
    fun synthesize(text: String, voiceId: String): ShortArray
}
