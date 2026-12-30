package com.builder.htmlapp.engine.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The voice choice has to be boring and predictable: one registry, one default, an honest fallback,
 * and a line that says which voice actually spoke.
 *
 * The failure this prevents is the one the owner keeps hitting: a screen that says "the new voice is
 * ready" while a different voice is what he hears.
 */
class TtsChoiceTest {

    private val egy = TtsPins.default().id

    @Test
    fun the_new_model_speaks_when_it_is_actually_ready() {
        val sel = TtsChoice.select(egy, tinyVocaReady = true)
        assertEquals(TtsChoice.TINY_VOCA, sel.backend)
        assertEquals(egy, sel.modelId)
        assertFalse(sel.fellBackToDefault)
        assertTrue(TtsChoice.isRequestedVoice(sel))
    }

    @Test
    fun a_model_that_is_not_installed_does_not_pretend_to_speak() {
        /* No second engine any more: not installed means it says so and stays quiet. */
        val sel = TtsChoice.select(egy, tinyVocaReady = false)
        assertEquals("nothing else speaks in its place", TtsChoice.NONE, sel.backend)
        assertTrue("and the line says why: " + sel.reason, sel.reason.contains("مش منزّل"))
        assertFalse(TtsChoice.isRequestedVoice(sel))
    }

    @Test
    fun an_unknown_setting_falls_back_to_the_default_and_says_so() {
        val sel = TtsChoice.select("piper-ar-jo", tinyVocaReady = true)
        assertEquals(egy, sel.modelId)
        assertTrue(sel.fellBackToDefault)
        assertTrue("the line must name the stale setting: " + sel.reason, sel.reason.contains("piper-ar-jo"))
    }

    @Test
    fun an_empty_setting_is_the_default_not_a_fallback() {
        val sel = TtsChoice.select(null, tinyVocaReady = true)
        assertEquals(egy, sel.modelId)
        assertFalse(sel.fellBackToDefault)
        assertEquals(TtsChoice.TINY_VOCA, sel.backend)
    }

    @Test
    fun with_nothing_ready_it_says_so_instead_of_choosing_silently() {
        val sel = TtsChoice.select(egy, tinyVocaReady = false)
        assertEquals(TtsChoice.NONE, sel.backend)
        assertTrue(sel.reason.contains("مش منزّل"))
    }

    @Test
    fun the_default_is_the_female_levantine_voice_the_owner_chose() {
        assertEquals("lv_female", TtsPins.default().defaultVoice)
        assertEquals(1, TtsPins.default().defaultVoiceValue())
    }
}
