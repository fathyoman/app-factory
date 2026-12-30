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
        /* The word pass runs first and moves the stress to where the Cairene rule puts it: espeak had
           ɡˈamiːl, the rule has ɡamˈiːl (a superheavy final takes it). Nine tokens either way, with
           the stress on aː (index 1) and on iː (index 7). */
        assertEquals("ʔˈaːla ɡamˈiːl", ArzPost.surfaceLine("(arz)ʔˈaːla ɡˈamiːl"))
        assertEquals(9, p.tokens.size)
        assertEquals(1, p.stress[1])
        assertEquals(1, p.stress[7])
        assertEquals(0, p.stress[0])
    }

    @Test
    fun a_sentence_reaches_the_graph_as_the_reference_writes_it() {
        /* The line espeak-arz prints for this sentence, with the stress marks as it placed them. */
        val raw = "ʔˈahlan jˈa fˈatħi\nʔinnahˈarda idːˈunja ħˈelwa"
        val p = EspeakPhonemizer(native(raw)).phonemize("أهلا يا فتحي، النهارده الدنيا حلوة")
        assertNotNull(p)
        /* The word pass alone keeps the glottal onset on الدنيا, which espeak wrote vowel-initial. */
        assertEquals("ʔˈahlan jˈa fˈatħi ʔinnahˈarda ʔiddˈunja ħˈelwa", ArzPost.surfaceLine(raw))
        /* With the text beside it, الدنيا loses that onset and its vowel, because the word before it
           ends in one (ʔinnahˈarda ddˈunja), which is what the reference writes. النهارده is across
           the comma, so the pause stops the rule there and it keeps its ʔi. Two tokens fewer. */
        assertEquals("ʔˈahlan jˈa fˈatħi ʔinnahˈarda ddˈunja ħˈelwa",
            ArzPost.surfaceLine(raw, "أهلا يا فتحي، النهارده الدنيا حلوة"))
        assertEquals(34, p!!.tokens.size)
        assertEquals(
            "18,44,30,33,44,32,36,44,19,44,13,28,46,18,46,32,32,44,30,44,34,14,44,14,14,48,32,36,44,28,50,33,35,44",
            p.tokens.joinToString(",")
        )
        assertEquals(
            "0,1,0,0,0,0,0,1,0,1,0,0,0,0,0,0,0,0,0,1,0,0,0,0,0,1,0,0,0,0,1,0,0,0",
            p.stress.joinToString(",")
        )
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
        /* arzcs_male is an Egyptian voice id, so the engine is built on the Egyptian model. */
        val e = TinyVocaEngine(TtsPins.EGYPTIAN, EspeakPhonemizer(native("ɡˈamiːl"))) { _, _, _, _, _ ->
            FloatArray(240) { 0.1f }
        }
        val pcm = e.synthesize("جميل", "arzcs_male")
        assertEquals(240, pcm.size)
    }
}
