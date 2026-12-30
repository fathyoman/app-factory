package com.builder.htmlapp.engine.tts

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * سرعة الصوت المصري: فتحي قال إنها عالية عنده، فبقت إعداد افتراضي 0.9 (أهدى من 1.0 اللي كان ثابت).
 * التست بيمسك الفرق بين «السرعة اللي في الإعداد» و«السرعة اللي الموديل بياخدها فعلًا».
 */
class ArzSpeedTest {

    private class FakePh : TinyVocaEngine.Phonemizer {
        override fun phonemize(text: String) = TinyVocaEngine.Phones(longArrayOf(1, 2), longArrayOf(0, 0))
    }

    private var seen = -1f

    private fun engine(): TinyVocaEngine {
        val runner = TinyVocaEngine.Runner { _, _, _, speed, _ ->
            seen = speed
            FloatArray(8) { 0.1f }
        }
        /* The voice id below is the Egyptian one, so the engine is built on the Egyptian model;
           default() is the Levantine voice since 2026-12-30. */
        return TinyVocaEngine(model = TtsPins.EGYPTIAN, phonemizer = FakePh(), runner = runner)
    }

    @Test
    fun `the default speed is slower than the model's own one`() {
        val e = engine()
        assertEquals(0.9f, e.speed, 0.0001f)
        e.synthesize("أهلا", "arzcs_female")
        assertEquals(0.9f, seen, 0.0001f)
    }

    @Test
    fun `a speed the owner picks is the one the graph gets`() {
        val e = engine()
        e.speed = 0.8f
        e.synthesize("أهلا", "arzcs_female")
        assertEquals(0.8f, seen, 0.0001f)
    }

    @Test
    fun `a speed outside the range is clamped, not passed on`() {
        val e = engine()
        e.speed = 0.1f
        assertEquals(0.6f, e.speed, 0.0001f)
        e.speed = 5f
        assertEquals(1.4f, e.speed, 0.0001f)
    }
}
