package com.builder.htmlapp.engine.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The only accepted proof that a voice model speaks: a WAV that plays.
 *
 * Every check here is one a new model has to pass before it can be called ready — header, rate,
 * channel count, and samples that are not silence. A test that only counts files is what let a voice
 * look installed and say nothing.
 */
class TtsWavTest {

    private fun tone(n: Int, amp: Int = 8000): ShortArray =
        ShortArray(n) { i -> if (i % 2 == 0) amp.toShort() else (-amp).toShort() }

    @Test
    fun a_wav_round_trips_through_the_checker() {
        val bytes = TtsWav.wav(tone(2400), 24000)
        assertEquals("", TtsWav.check(bytes, 24000))
        assertEquals(44 + 2400 * 2, bytes.size)
        assertEquals(8000, TtsWav.peak(bytes))
    }

    @Test
    fun the_header_says_what_the_model_declares() {
        val bytes = TtsWav.wav(tone(100), 24000)
        assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(bytes, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(bytes, 12, 4, Charsets.US_ASCII))
        assertEquals("data", String(bytes, 36, 4, Charsets.US_ASCII))
        /* data size at 40, little-endian */
        val dataSize = (bytes[40].toInt() and 0xFF) or ((bytes[41].toInt() and 0xFF) shl 8)
        assertEquals(200, dataSize)
    }

    @Test
    fun silence_is_not_a_voice() {
        val silent = TtsWav.wav(ShortArray(2400), 24000)
        assertEquals("صمت: كل العيّنات صفر", TtsWav.check(silent, 24000))
    }

    @Test
    fun the_wrong_rate_is_refused() {
        val bytes = TtsWav.wav(tone(240), 16000)
        assertTrue(TtsWav.check(bytes, 24000).contains("24000"))
    }

    @Test
    fun a_truncated_or_foreign_file_is_refused() {
        assertTrue(TtsWav.check(ByteArray(10), 24000).isNotEmpty())
        val bytes = TtsWav.wav(tone(240), 24000)
        val cut = bytes.copyOf(bytes.size - 100)
        assertTrue("a file whose data chunk does not match its bytes must be refused",
            TtsWav.check(cut, 24000).contains("حجم البيانات"))
        val foreign = bytes.copyOf()
        foreign[0] = 'X'.code.toByte()
        assertTrue(TtsWav.check(foreign, 24000).contains("RIFF"))
    }

    @Test
    fun the_registry_names_the_rate_the_checker_expects() {
        val model = TtsPins.default()
        val bytes = TtsWav.wav(tone(2400), model.sampleRate)
        assertEquals("the model's declared rate is the one a WAV must carry", "", TtsWav.check(bytes, model.sampleRate))
        assertTrue("a backend must speak for a model the registry knows", TtsPins.byId(model.id) != null)
    }
}
