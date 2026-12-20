package com.builder.htmlapp.engine.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The id table, checked against the two independent statements of it: the model's text module, which
 * defines the order, and its config.json, which states vocab_size 84.
 */
class TinyVocaIdsTest {

    @Test
    fun the_table_is_the_size_the_model_config_states() {
        assertEquals("config.json says vocab_size 84", 84, TinyVocaIds.SYMBOLS.size)
        assertEquals("ids are unique", 84, TinyVocaIds.SYMBOLS.toSet().size)
    }

    @Test
    fun the_specials_and_punctuation_sit_where_the_model_puts_them() {
        assertEquals(0, TinyVocaIds.PAD)
        assertEquals("<pad>", TinyVocaIds.SYMBOLS[0])
        assertEquals("<bos>", TinyVocaIds.SYMBOLS[1])
        assertEquals("<eos>", TinyVocaIds.SYMBOLS[2])
        assertEquals("<sp>", TinyVocaIds.SYMBOLS[3])
        assertEquals("<unk>", TinyVocaIds.SYMBOLS[4])
        assertEquals(5, TinyVocaIds.idOf(","))
        assertEquals(12, TinyVocaIds.idOf("b"))
    }

    @Test
    fun every_token_the_gate_allows_has_a_real_embedding() {
        TinyVocaTokens.CONSONANTS.forEach { assertTrue("consonant $it must be known", TinyVocaIds.known(it)) }
        TinyVocaTokens.VOWELS.forEach { assertTrue("vowel $it must be known", TinyVocaIds.known(it)) }
        assertEquals(TinyVocaIds.UNK, TinyVocaIds.idOf("not-a-symbol"))
    }

    @Test
    fun stress_is_a_feature_not_a_symbol() {
        assertFalse("the stress mark is not in the table", TinyVocaIds.known("ˈ"))
        assertEquals(1, TinyVocaIds.stressValue("ˈ"))
        assertEquals(2, TinyVocaIds.stressValue("ˌ"))
        assertEquals(0, TinyVocaIds.stressValue("a"))
    }

    @Test
    fun encoding_puts_the_stress_on_the_token_after_the_mark() {
        val tokens = TinyVocaTokens.tokens("ɡˈamiːl")
        val (ids, stress) = TinyVocaIds.encode(tokens)
        assertEquals(tokens.size - 1, ids.size)
        assertEquals(ids.size, stress.size)
        /* ɡ ˈ a m iː l  ->  stress sits on the vowel after the mark, and nowhere else. */
        assertEquals(1, stress[1])
        assertEquals(0, stress[0])
        assertEquals(0, stress[2])
        assertEquals(TinyVocaIds.idOf("ɡ"), ids[0])
        assertEquals(TinyVocaIds.idOf("iː"), ids[3])
    }

    @Test
    fun a_trailing_stress_mark_and_an_unknown_symbol_are_refused() {
        try { TinyVocaIds.encode(listOf("ɡ", "a", "ˈ")); fail("a trailing stress mark was accepted") }
        catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("نبر")) }
        try { TinyVocaIds.encode(listOf("ɡ", "Q")); fail("an unknown symbol was accepted") }
        catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("Q")) }
    }
}
