package com.builder.htmlapp.engine.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The cleaner's rules, from the model's own clean.py.
 *
 * Each test is one step of that file: language markers, the pharyngealization mark with its backed
 * vowel kept, syllable dots and brackets, whitespace, and the two loud failures — a digit that was
 * never spoken, and a symbol with no embedding.
 */
class TinyVocaCleanTest {

    @Test
    fun espeak_language_markers_are_markup_and_go() {
        assertEquals("aɪ lʌv masr", TinyVocaClean.clean("(en)aɪ lʌv(arz) masˤr"))
        assertEquals("ɡamiːl", TinyVocaClean.clean("(arz)ɡamiːl"))
    }

    @Test
    fun the_emphatic_mark_goes_and_the_backed_vowel_stays() {
        /* صار against سار: the contrast lives in the vowel, which is why stripping the mark is safe. */
        assertEquals("sɑːr", TinyVocaClean.clean("sˤɑːr"))
        assertEquals("saːr", TinyVocaClean.clean("saːr"))
    }

    @Test
    fun syllable_dots_bridges_and_brackets_are_stripped() {
        assertEquals("ˈɡamiːl", TinyVocaClean.clean("ˈɡa.miːl"))
        assertEquals("dar", TinyVocaClean.clean("d̪ar"))
        assertEquals("x", TinyVocaClean.clean("[x]"))
        assertEquals("x", TinyVocaClean.clean("{x}"))
    }

    @Test
    fun whitespace_is_collapsed_and_trimmed() {
        assertEquals("ˈaːla ɡamiːl", TinyVocaClean.clean("  ˈaːla   ɡamiːl \n"))
        assertEquals("", TinyVocaClean.clean("   "))
    }

    @Test
    fun a_digit_that_was_never_spoken_is_a_failure_not_a_token() {
        listOf("3", "٢٥", "ˈɡamiːl 7").forEach { bad ->
            try { TinyVocaClean.clean(bad); fail("a surviving digit was accepted: $bad") }
            catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("رقم")) }
        }
    }

    @Test
    fun a_symbol_with_no_embedding_is_refused_with_its_source() {
        try { TinyVocaClean.clean("ɡam€l", "جميل"); fail("an unknown symbol was accepted") }
        catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("€"))
            assertTrue("the message must name the input it came from: " + e.message, e.message!!.contains("جميل"))
        }
    }

    @Test
    fun a_cleaned_line_still_passes_the_token_gate() {
        val cleaned = TinyVocaClean.clean("(arz)ʔˈaːla ɡˈamiːl")
        val tokens = TinyVocaTokens.tokens(cleaned)
        assertTrue(tokens.contains("ʔ"))
        assertTrue(tokens.contains("iː"))
    }
}
