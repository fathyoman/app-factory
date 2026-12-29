package com.nova.egyptian.tts

import android.content.Context
import java.io.File
import java.io.FileInputStream

/**
 * Concrete adapter for the exact three KemeTone int8 graphs already used by Nova.
 * Model downloads are verified by KemetoneDownload; synthesis itself is fully offline.
 */
class KemetoneOnnxModel private constructor(
    private val engine: KemetoneEngine
) : EgyptianModel {
    override val sampleRate: Int = KemetoneVoice.SAMPLE_RATE

    override fun synthesizeIpa(ipa: String): FloatArray {
        val chunks = KemetoneVoice.chunk(ipa, KemetoneVoice.CONTEXT)
        if (chunks.isEmpty()) return FloatArray(0)
        val parts = chunks.map { engine.synthesize(it) }
        val size = parts.sumOf { it.size }
        val joined = FloatArray(size)
        var offset = 0
        for (part in parts) {
            System.arraycopy(part, 0, joined, offset, part.size)
            offset += part.size
        }
        return KemetonePost.process(joined, sampleRate, KemetonePost.Settings())
    }

    override fun close() = engine.close()

    companion object {
        /** Opens already-downloaded, checksum-verified model files. Does not access the network. */
        fun open(context: Context, modelDir: File): KemetoneOnnxModel {
            val config = context.assets.open("kemetone/config.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            val voiceFile = File(modelDir, "voice.npy")
            require(voiceFile.isFile) { "KemeTone voice.npy missing; download and verify the model first" }
            val voice = FileInputStream(voiceFile).use { KemetoneVoice.parseNpy(it.readBytes()) }
                ?: error("KemeTone voice.npy is invalid")
            val vocab = KemetoneVoice.vocabFromConfig(config)
            require(vocab.size == 178) { "Unexpected KemeTone vocabulary size: ${vocab.size}" }
            return KemetoneOnnxModel(KemetoneEngine(modelDir, vocab, voice))
        }
    }
}
