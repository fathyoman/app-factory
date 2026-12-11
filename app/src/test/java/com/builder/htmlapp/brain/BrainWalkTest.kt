package com.builder.htmlapp.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two bugs that made the books look empty when they were not, and the words that make a
 * question's coverage measurable. These run without a database on purpose: they are the parts that
 * were wrong, and they must stay right whatever the index does.
 */
class BrainWalkTest {

    @Test
    fun normalisesTheAlefSoAQuoteIsFound() {
        // "الرؤية" in a question and "الرويه" in the books are the same word to the walk.
        assertEquals(BrainWalk.norm("الرؤية"), BrainWalk.norm("الرويه"))
        assertEquals(BrainWalk.norm("إسقاط"), BrainWalk.norm("اسقاط"))
        assertEquals(BrainWalk.norm("آدم"), BrainWalk.norm("ادم"))
        assertEquals(BrainWalk.norm("صلاة"), BrainWalk.norm("صلاه"))
        assertEquals(BrainWalk.norm("مصطفى"), BrainWalk.norm("مصطفي"))
    }

    @Test
    fun stripsDiacriticsAndTatweel() {
        assertEquals("الفناء", BrainWalk.norm("الْفَنَاءُ"))
        assertEquals("الفتوه", BrainWalk.norm("الفتــوة"))  // ta marbuta normalises to ha, by design
    }

    @Test
    fun keepsTheContentWordsOfAQuestion() {
        val t = BrainWalk.terms("ما معنى الفناء في التصوف")
        // "معني" is how the question is asked, not what it is about: it sits in BrainWalk.QWORDS and in
        // the page's own NV_SF list, so it is not a content term. The books have to answer for the two
        // words that remain, and coverage is measured on those two.
        assertEquals(listOf("الفناء", "التصوف"), t)
    }

    @Test
    fun dropsQuestionsMadeOnlyOfStopWords() {
        assertTrue(BrainWalk.terms("ما هو هذا الذي").isEmpty())
    }

    @Test
    fun capsTheTermsSoTheQueryStaysSmall() {
        val many = (1..30).joinToString(" ") { "كلمة$it" }
        assertTrue(BrainWalk.terms(many).size <= 12)
    }

    @Test
    fun refusalLineIsTheSameOneEverywhere() {
        // The walk, the prompt and the page all key off this sentence; it must not drift.
        assertTrue(BrainWalk.NOT_IN_BOOKS_AR.contains("مش هخترع"))
        assertTrue(BrainAnswer.SYSTEM_AR.contains(BrainWalk.NOT_IN_BOOKS_AR))
    }
}
