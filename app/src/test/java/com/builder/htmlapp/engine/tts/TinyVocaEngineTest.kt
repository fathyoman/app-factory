package com.builder.htmlapp.engine.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * The model runner, driven with a fake phonemiser and a fake graph.
 *
 * What is pinned here is everything around the ONNX call: the voice number and speed that reach the
 * graph, the float-to-16-bit conversion, the WAV that comes out being one the app would play, and the
 * refusals — empty text, a voice that is not in the model, a graph that returns nothing or silence.
 */
class TinyVocaEngineTest {

    /* The voice ids below are the Egyptian ones (arzcs_*), so this test names the Egyptian model.
       default() is the Levantine voice since 2026-12-30, and its ids are lv_*. */
    private val model = TtsPins.EGYPTIAN

    private fun phones(n: Int) = TinyVocaEngine.Phones(LongArray(n) { it.toLong() }, LongArray(n))

    private fun tone(n: Int, amp: Float = 0.5f): FloatArray =
        FloatArray(n) { i -> if (i % 2 == 0) amp else -amp }

    private fun engine(
        ph: TinyVocaEngine.Phonemizer = object : TinyVocaEngine.Phonemizer {
            override fun phonemize(text: String) = phones(4)
        },
        runner: TinyVocaEngine.Runner = TinyVocaEngine.Runner { _, _, _, _, _ -> tone(2400) }
    ) = TinyVocaEngine(model, ph, runner)

    @Test
    fun the_graph_gets_the_voice_and_speed_from_the_registry() {
        var voice = -1L
        var speed = -1f
        var tokens = 0
        val e = engine(runner = TinyVocaEngine.Runner { t, s, v, sp, _ ->
            voice = v; speed = sp; tokens = t.size
            tone(240)
        })
        e.synthesize("أهلا يا فتحي", "arzcs_female")
        assertEquals(1L, voice)
        /* Speed is a setting now (default 0.9, slower than the model's own 1.0); the engine's default
           is what a fresh engine must hand the graph. */
        assertEquals(TinyVocaEngine.DEFAULT_SPEED, speed, 0.0001f)
        assertEquals(4, tokens)

        e.synthesize("أهلا يا فتحي", "arzcs_male")
        assertEquals("the male voice is index 0 in config.json's speaker list", 0L, voice)
    }

    @Test
    fun the_samples_become_sixteen_bit_pcm_the_app_can_play() {
        val e = engine()
        val pcm = e.synthesize("أهلا", "arzcs_female")
        assertEquals(2400, pcm.size)
        val wav = TtsWav.wav(pcm, e.sampleRate)
        assertEquals("the wav must be one this app would play", "", TtsWav.check(wav, model.sampleRate))
        assertEquals(16383, TtsWav.peak(wav))
    }

    @Test
    fun samples_outside_the_range_are_clamped_not_wrapped() {
        val pcm = TinyVocaEngine.toPcm(floatArrayOf(2f, -2f, 0f, 0.5f))
        assertEquals(32767.toShort(), pcm[0])
        assertEquals((-32767).toShort(), pcm[1])
        assertEquals(0.toShort(), pcm[2])
        assertEquals((0.5f * 32767f).toInt().toShort(), pcm[3])
    }

    @Test
    fun it_refuses_instead_of_returning_silence() {
        val silent = engine(runner = TinyVocaEngine.Runner { _, _, _, _, _ -> FloatArray(100) })
        try { silent.synthesize("أهلا", "arzcs_female"); fail("silence was accepted") }
        catch (e: IllegalStateException) { assertTrue(e.message!!.contains("صمت")) }

        val empty = engine(runner = TinyVocaEngine.Runner { _, _, _, _, _ -> FloatArray(0) })
        try { empty.synthesize("أهلا", "arzcs_female"); fail("empty audio was accepted") }
        catch (e: IllegalStateException) { assertTrue(e.message!!.contains("فاضي")) }
    }

    @Test
    fun it_refuses_text_with_nothing_to_say_and_a_voice_that_is_not_in_the_model() {
        val e = engine()
        try { e.synthesize("   ...  ", "arzcs_female"); fail("empty text was accepted") }
        catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("مفيش كلام")) }
        try { e.synthesize("أهلا", "piper-ar-jo"); fail("unknown voice was accepted") }
        catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("piper-ar-jo")) }
    }

    @Test
    fun a_phonemiser_that_returns_mismatched_arrays_is_a_failure_not_a_crash() {
        val bad = object : TinyVocaEngine.Phonemizer {
            override fun phonemize(text: String) = TinyVocaEngine.Phones(LongArray(3), LongArray(2))
        }
        try { engine(ph = bad).synthesize("أهلا", "arzcs_female"); fail("mismatched phones were accepted") }
        catch (e: IllegalStateException) { assertTrue(e.message!!.contains("فونيمات غلط")) }
    }

    /**
     * Ready is size *and* verification now, not size alone.
     *
     * The files this test used to call ready were zeros written to the pinned length — exactly the
     * case the review found: the right size with the wrong bytes counted as installed and the engine
     * loaded it. A pin with a hash cannot be satisfied by zeros, so the ready-true half runs on a
     * size-only model (the shape a config file has), and the hashed case asserts the refusal.
     * [TtsStampTest] owns the hashing itself.
     */
    @Test
    fun ready_means_the_pinned_files_are_there_and_verified() {
        val dir = File(System.getProperty("java.io.tmpdir"), "nova-tv-" + System.nanoTime())
        assertFalse("no folder means not ready", engine().ready())

        /* The real model: files at the pinned length, filled with zeros. Not ready. */
        val real = engine()
        val realDir = TtsInstall.dirFor(dir, model)
        realDir.mkdirs()
        model.files.forEach { f ->
            java.io.RandomAccessFile(File(realDir, f.name), "rw").use { raf -> raf.setLength(f.bytes) }
        }
        real.baseDir = dir
        assertFalse("the pinned length with the wrong bytes is not ready", real.ready())
        realDir.deleteRecursively()

        /* A size-only model: the pinned size is the whole check. */
        val sizeOnly = TtsPins.TtsModel(
            id = "test", label = "اختبار", repo = "r/r", revision = "abc", license = "x",
            sampleRate = 24000,
            files = listOf(TtsPins.TtsFile("a.bin", 4L, ""), TtsPins.TtsFile("b.bin", 3L, "")),
            voices = listOf(TtsPins.TtsVoice("v", 1, "v")),
            defaultVoice = "v", dir = "tts/test", note = ""
        )
        val e = TinyVocaEngine(sizeOnly, object : TinyVocaEngine.Phonemizer {
            override fun phonemize(text: String) = phones(4)
        }, TinyVocaEngine.Runner { _, _, _, _, _ -> tone(240) })
        val sizeDir = TtsInstall.dirFor(dir, sizeOnly)
        sizeDir.mkdirs()
        File(sizeDir, "a.bin").writeBytes(byteArrayOf(1, 2, 3, 4))
        File(sizeDir, "b.bin").writeBytes(byteArrayOf(5, 6, 7))
        e.baseDir = dir
        assertTrue("every file at the pinned size, with no hash pinned", e.ready())
        File(sizeDir, "b.bin").delete()
        assertFalse("one missing file means not ready", e.ready())
        dir.deleteRecursively()
    }
}
