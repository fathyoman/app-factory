package com.nova.egyptian.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** KemeTone's text-to-audio contract. Implement with the pinned KemeTone ONNX graphs + Arz G2P. */
fun interface EgyptianPhonemizer {
    @Throws(Exception::class)
    fun toKemeToneIpa(arabicText: String): String
}

/** Model adapter contract keeps the Kotlin API independent from WebView and Nova's bridge. */
interface EgyptianModel : AutoCloseable {
    val sampleRate: Int
    /** Implement the three KemeTone int8 ONNX stages and return mono float samples in [-1, 1]. */
    fun synthesizeIpa(ipa: String): FloatArray
}

/** Settings the KemeTone checkpoint actually supports. Pitch and emotion are intentionally absent. */
data class EgyptianTtsSettings(
    val speed: Float = 1.0f
) {
    init { require(speed in 0.75f..1.25f) { "speed must be 0.75..1.25" } }
}

data class EgyptianAudio(val wav: File, val generationMs: Long, val sampleRate: Int)

/**
 * Standalone Android API. Caller owns the model lifecycle and supplies the exact dialect phonemizer.
 * First call includes model/session startup if the caller lazily constructs [model].
 */
class EgyptianTts(
    private val context: Context,
    private val model: EgyptianModel,
    private val phonemizer: EgyptianPhonemizer,
    settings: EgyptianTtsSettings = EgyptianTtsSettings()
) : AutoCloseable {
    @Volatile var settings: EgyptianTtsSettings = settings

    @Synchronized
    fun synthesizeToFile(text: String, output: File = File(context.cacheDir, "nova-egyptian.wav")): EgyptianAudio {
        require(text.isNotBlank()) { "النص فاضي" }
        val started = System.nanoTime()
        val spoken = KemetoneNumbers.normalize(normalizeArabic(text))
        val ipa = phonemizer.toKemeToneIpa(spoken)
        require(ipa.isNotBlank()) { "النص لم ينتج أصواتًا مصرية قابلة للنطق" }
        val raw = model.synthesizeIpa(ipa)
        require(raw.isNotEmpty()) { "نموذج الصوت رجّع ملفًا فارغًا" }
        val adjusted = changeSpeed(raw, settings.speed)
        writeWav(output, adjusted, model.sampleRate)
        return EgyptianAudio(output, (System.nanoTime() - started) / 1_000_000L, model.sampleRate)
    }

    fun speak(text: String): EgyptianAudio {
        val audio = synthesizeToFile(text)
        play(audio.wav, audio.sampleRate)
        return audio
    }

    fun play(file: File, sampleRate: Int = model.sampleRate) {
        val pcm = readPcm16(file)
        val min = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(4096)
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(maxOf(min, pcm.size * 2))
            .setTransferMode(AudioTrack.MODE_STATIC).build()
        try {
            check(track.write(pcm, 0, pcm.size) == pcm.size) { "AudioTrack write failed" }
            track.play()
            while (track.playState == AudioTrack.PLAYSTATE_PLAYING) Thread.sleep(12)
        } finally { track.release() }
    }

    override fun close() = model.close()

    companion object {
        /** Opens the real KemeTone ONNX graphs. Supply an arz/espeak phonemizer callback. */
        @JvmStatic fun open(context: Context, modelDir: File,
                            settings: EgyptianTtsSettings = EgyptianTtsSettings()): EgyptianTts {
            require(KemetoneModelInstaller.isInstalled(modelDir)) { "KemeTone model is not installed or failed SHA-256 verification" }
            return EgyptianTts(context, KemetoneOnnxModel.open(context, modelDir),
                EgyptianPhonemizerFactory.create(context), settings)
        }

        /** Advanced entry point for an app that already owns a compatible Arz phonemizer. */
        @JvmStatic fun open(context: Context, modelDir: File, phonemizer: EgyptianPhonemizer,
                            settings: EgyptianTtsSettings): EgyptianTts {
            require(KemetoneModelInstaller.isInstalled(modelDir)) { "KemeTone model is not installed or failed SHA-256 verification" }
            return EgyptianTts(context, KemetoneOnnxModel.open(context, modelDir), phonemizer, settings)
        }
    }

    private fun writeWav(file: File, samples: FloatArray, rate: Int) {
        file.parentFile?.mkdirs()
        val pcm = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach {
            val v = it.coerceIn(-1f, 1f)
            pcm.putShort((v * 32767f).toInt().toShort())
        }
        BufferedOutputStream(FileOutputStream(file)).use { out ->
            val dataBytes = pcm.position()
            val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            h.put("RIFF".toByteArray(Charsets.US_ASCII)); h.putInt(36 + dataBytes)
            h.put("WAVE".toByteArray(Charsets.US_ASCII)); h.put("fmt ".toByteArray(Charsets.US_ASCII))
            h.putInt(16); h.putShort(1); h.putShort(1); h.putInt(rate)
            h.putInt(rate * 2); h.putShort(2); h.putShort(16)
            h.put("data".toByteArray(Charsets.US_ASCII)); h.putInt(dataBytes)
            out.write(h.array()); out.write(pcm.array(), 0, dataBytes)
        }
    }

    private fun readPcm16(file: File): ShortArray {
        val bytes = file.readBytes()
        require(bytes.size >= 44 && String(bytes, 0, 4) == "RIFF") { "Invalid WAV" }
        val b = ByteBuffer.wrap(bytes, 44, bytes.size - 44).order(ByteOrder.LITTLE_ENDIAN)
        return ShortArray(b.remaining() / 2) { b.short }
    }

    private fun changeSpeed(input: FloatArray, speed: Float): FloatArray {
        if (speed == 1f || input.size < 2) return input
        val n = (input.size / speed).toInt().coerceAtLeast(1)
        return FloatArray(n) { i ->
            val pos = i * speed
            val left = pos.toInt().coerceIn(0, input.lastIndex)
            val right = (left + 1).coerceAtMost(input.lastIndex)
            val f = pos - left
            input[left] * (1f - f) + input[right] * f
        }
    }

    private fun normalizeArabic(s: String): String = s
        .replace('\u0640'.toString(), "")
        .replace(Regex("\\s+"), " ")
        .trim()
}
