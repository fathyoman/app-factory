package com.builder.htmlapp.engine.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The token gate, ported from the model's own front end.
 *
 * These are the rules that decide whether the graph gets sensible input: a long vowel joins its
 * length mark, a stress mark must sit before a vowel, and anything outside the 25 consonants, 12
 * vowels and 2 stress marks is refused rather than passed through as an unknown symbol.
 */
class TinyVocaTokensTest {

    @Test
    fun a_word_splits_into_the_tokens_the_model_knows() {
        assertEquals(listOf("ɡ", "ˈ", "a", "m", "iː", "l"), TinyVocaTokens.tokens("ɡˈamiːl"))
        assertEquals(listOf("ˈ", "aː", "l", "a"), TinyVocaTokens.tokens("ˈaːla"))
    }

    @Test
    fun a_long_vowel_joins_its_length_mark_and_words_drop_their_spaces() {
        /* «ʔˈaːla ɡˈamiːl»: the stress sits on the syllable it belongs to, not at the front of the
           word — «ˈɡamiːl» would be a stress mark before a consonant, which the model refuses. */
        val t = TinyVocaTokens.tokens("ʔˈaːla ɡˈamiːl")
        assertEquals(listOf("ʔ", "ˈ", "aː", "l", "a", "ɡ", "ˈ", "a", "m", "iː", "l"), t)
        assertFalse("a space is a boundary, not a token", t.contains(" "))
    }

    @Test
    fun every_consonant_and_vowel_the_model_declares_is_accepted() {
        TinyVocaTokens.CONSONANTS.forEach { assertTrue("consonant $it", TinyVocaTokens.isToken(it)) }
        TinyVocaTokens.VOWELS.forEach { assertTrue("vowel $it", TinyVocaTokens.isToken(it)) }
        assertEquals("25 consonants as the model states", 25, TinyVocaTokens.CONSONANTS.size)
        assertEquals("12 vowels as the model states", 12, TinyVocaTokens.VOWELS.size)
        assertEquals(listOf("ˈ", "ˌ"), TinyVocaTokens.STRESS)
    }

    @Test
    fun a_stress_mark_must_come_before_a_vowel() {
        try { TinyVocaTokens.tokens("ˈbala"); fail("stress before a consonant was accepted") }
        catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("نبر")) }
        try { TinyVocaTokens.tokens("balˈ"); fail("a trailing stress mark was accepted") }
        catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("نبر")) }
    }

    @Test
    fun a_length_mark_after_a_consonant_is_refused() {
        try { TinyVocaTokens.tokens("bːa"); fail("a geminate written with a length mark was accepted") }
        catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("طول")) }
    }

    @Test
    fun an_english_phoneme_is_refused_instead_of_read_as_unknown() {
        listOf("ɪ", "ə", "ʊ", "ɹ", "ŋ", "θ").forEach { bad ->
            assertNull("$bad must not pass", TinyVocaTokens.tokensOrNull(bad))
            try { TinyVocaTokens.tokens(bad); fail("$bad was accepted") }
            catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("مش توكن")) }
        }
    }

    @Test
    fun the_kemetone_output_of_the_measured_sample_is_accepted() {
        /* The sample the research agent measured: «جميل آلة» — ɡˈamiːl ʔˈaːla. */
        val t = TinyVocaTokens.tokens("ɡˈamiːl ʔˈaːla")
        assertTrue(t.contains("ʔ"))
        assertTrue(t.contains("iː"))
        assertTrue(t.contains("aː"))
    }
}
