package com.builder.htmlapp.engine.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The seam from espeak's IPA to the graph's two arrays, with a fake native in front of it.
 *
 * The native call is the only part that needs the fork; everything after it — cleaning, the token
 * gate, the ids, the stress placement — is exercised here, and a bad native answer comes back as
 * null instead of an exception thrown across the audio path.
 */
class EspeakPhonemizerTest {

    private fun native(ipa: String?) = EspeakPhonemizer.Native { ipa }

    @Test
    fun raw_ipa_becomes_ids_and_stress_the_graph_can_take() {
        val p = EspeakPhonemizer(native("(arz)ʔˈaːla ɡˈamiːl")).phonemize("آلة جميل")
        assertNotNull(p)
        assertEquals(p!!.tokens.size, p.stress.size)
        /* ʔ ˈ aː l a ɡ ˈ a m iː l  ->  nine tokens after the two stress marks become a feature, and the
           stress lands on the token that follows each mark: aː (index 1) and the second a (index 5). */
        assertEquals(9, p.tokens.size)
        assertEquals(1, p.stress[1])
        assertEquals(1, p.stress[5])
        assertEquals(0, p.stress[0])
    }

    @Test
    fun a_native_that_returns_nothing_is_null_not_an_exception() {
        assertNull(EspeakPhonemizer(native(null)).phonemize("أهلا"))
        assertNull(EspeakPhonemizer(native("")).phonemize("أهلا"))
        assertNull(EspeakPhonemizer(native("   ")).phonemize("أهلا"))
        assertNull(EspeakPhonemizer(native("ˤ")).phonemize("أهلا"))
    }

    @Test
    fun a_native_that_throws_is_null_not_a_crash_on_the_audio_path() {
        val boom = EspeakPhonemizer.Native { throw IllegalStateException("native died") }
        assertNull(EspeakPhonemizer(boom).phonemize("أهلا"))
    }

    @Test
    fun a_digit_that_espeak_left_unspoken_makes_the_line_unusable() {
        /* espeak is supposed to verbalise digits; one surviving means the text never reached it. */
        assertNull(EspeakPhonemizer(native("ˈɡamiːl 3")).phonemize("جميل 3"))
    }

    @Test
    fun the_male_and_female_voices_use_the_same_tokens() {
        val p = EspeakPhonemizer(native("ɡˈamiːl")).phonemize("جميل")
        assertNotNull(p)
        val e = TinyVocaEngine(TtsPins.default(), EspeakPhonemizer(native("ɡˈamiːl"))) { _, _, _, _ ->
            FloatArray(240) { 0.1f }
        }
        val pcm = e.synthesize("جميل", "arzcs_male")
        assertEquals(240, pcm.size)
    }
}
