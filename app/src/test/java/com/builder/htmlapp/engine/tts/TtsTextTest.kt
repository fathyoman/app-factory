package com.builder.htmlapp.engine.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Two measured defects, pinned before the new voice is wired:
 *  - «الساعة ٧ ونص» was spoken as «الساعة ونص»: Arabic-Indic digits were dropped.
 *  - a whole paragraph in one synthesis call drifted; the same paragraph split into sentences did not.
 */
class TtsTextTest {

    @Test
    fun arabic_indic_digits_become_ascii_instead_of_disappearing() {
        assertEquals("الساعة 7 ونص", TtsText.normalizeDigits("الساعة ٧ ونص"))
        assertEquals("25 جنيه", TtsText.normalizeDigits("٢٥ جنيه"))
        assertEquals("0123456789", TtsText.normalizeDigits("٠١٢٣٤٥٦٧٨٩"))
        assertEquals("persian 1402", TtsText.normalizeDigits("persian ۱۴۰۲"))
    }

    @Test
    fun ascii_and_plain_arabic_are_left_alone() {
        val s = "فاتحي عنده 3 رسايل، ومفيش حاجة تانية."
        assertEquals(s, TtsText.normalizeDigits(s))
        assertEquals("", TtsText.normalizeDigits(""))
    }

    @Test
    fun a_sentence_ends_the_piece() {
        val pieces = TtsText.splitSentences("جملة أولى. جملة تانية؟ جملة تالتة!")
        assertEquals(3, pieces.size)
        assertEquals("جملة أولى.", pieces[0])
        assertEquals("جملة تانية؟", pieces[1])
        assertEquals("جملة تالتة!", pieces[2])
    }

    @Test
    fun a_newline_ends_the_piece_too() {
        val pieces = TtsText.splitSentences("سطر أول\nسطر تاني")
        assertEquals(listOf("سطر أول", "سطر تاني"), pieces)
    }

    @Test
    fun nothing_speakable_means_no_pieces() {
        assertTrue(TtsText.splitSentences("").isEmpty())
        assertTrue(TtsText.splitSentences("   \n  ").isEmpty())
        assertFalse(TtsText.speakable("..."))
        assertTrue(TtsText.speakable("أهلا"))
    }

    @Test
    fun a_long_paragraph_is_cut_into_pieces_within_the_limit() {
        val sentence = "النهارده الصبح نزلت السوق واشتريت طماطم وخيار وبطاطس ورجعت البيت عملت غدا وبعدين قعدت أشتغل شوية على المشروع. "
        val paragraph = sentence.repeat(6)
        val pieces = TtsText.splitSentences(paragraph, maxChars = 120)
        assertTrue("expected several pieces, got " + pieces.size, pieces.size > 3)
        pieces.forEach { p ->
            assertTrue("piece longer than the limit: " + p.length + " — " + p, p.length <= 120)
        }
        assertTrue("the first piece must start where the text starts", pieces.first().startsWith("النهارده الصبح"))
        assertTrue("the last piece must reach the end", paragraph.trim().trimEnd('.', ' ').endsWith(pieces.last().trimEnd('.', ' ')))
    }

    @Test
    fun a_long_run_without_punctuation_is_broken_at_a_space_not_mid_word() {
        val words = (1..60).joinToString(" ") { "كلمة$it" }
        val pieces = TtsText.splitSentences(words, maxChars = 40)
        assertTrue(pieces.size > 3)
        pieces.forEach { p -> assertTrue("cut in the middle of a word: " + p, p.length <= 40) }
        assertEquals(words, pieces.joinToString(" "))
    }

    @Test
    fun a_single_word_longer_than_the_limit_is_kept_whole() {
        val word = "ا".repeat(60)
        val pieces = TtsText.splitSentences("قبل $word بعد", maxChars = 20)
        assertTrue("the long word must survive whole, not cut: " + pieces, pieces.any { it.contains(word) })
    }
}
