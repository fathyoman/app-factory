package com.builder.htmlapp.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The books path answers with the passage itself. These checks pin the three things the owner sees:
 * the book is named, the quote ends on a sentence rather than mid-word, and no more than three
 * passages are shown however many the walk found.
 */
class PassageAnswerTest {

    private fun hit(book: String, heading: String, text: String, id: Long = 1L) =
        BrainWalk.Hit(id, book, heading, text, 1.0, "seed", "")

    private fun walk(vararg hits: BrainWalk.Hit, notInBooks: Boolean = false) =
        BrainWalk.Walk("سؤال", listOf("سؤال"), hits.toList(), notInBooks, "reason")

    @Test
    fun theAnswerIsThePassageWithItsBook() {
        val w = walk(hit("بهجة الأسرار", "الباب الأول", "الكلام اللي في الكتاب نفسه."))
        val a = BrainAnswer.passageAnswer(w)
        assertTrue("the book must be named", a.contains("بهجة الأسرار"))
        assertTrue("the heading must be shown", a.contains("الباب الأول"))
        assertTrue("the passage text must be the answer", a.contains("الكلام اللي في الكتاب نفسه."))
    }

    @Test
    fun threePassagesAtMost() {
        val hits = (1..5).map { hit("كتاب $it", "باب $it", "نص المقطع $it.", it.toLong()) }
        val a = BrainAnswer.passageAnswer(walk(*hits.toTypedArray()))
        assertTrue(a.contains("كتاب 1"))
        assertTrue(a.contains("كتاب 3"))
        assertFalse("a fourth passage must not be shown", a.contains("كتاب 4"))
        assertFalse(a.contains("كتاب 5"))
    }

    @Test
    fun noPassagesMeansNotInTheBooks() {
        assertEquals(BrainWalk.NOT_IN_BOOKS_AR, BrainAnswer.passageAnswer(walk(notInBooks = true)))
    }

    @Test
    fun aLongPassageEndsOnASentence() {
        val sentence = "الجملة الأولى كاملة هنا. "
        val text = sentence.repeat(40) + "جملة أخيرة."
        val q = BrainAnswer.quote(text, 200)
        assertTrue("the cut must land on a sentence end", q.endsWith("."))
        assertFalse("nothing is cut mid-sentence into an ellipsis", q.endsWith("…"))
        assertTrue(q.length <= 200)
    }

    @Test
    fun aPassageWithNoSentenceEndCutsAtASpaceAndSaysSo() {
        val text = "كلمة ".repeat(200)
        val q = BrainAnswer.quote(text, 100)
        assertTrue("the ellipsis marks a cut that has no sentence end", q.endsWith("…"))
        assertTrue(q.length <= 102)
        assertFalse("never ends mid-word", q.removeSuffix("…").trim().endsWith("كلم"))
    }

    @Test
    fun aShortPassageIsNotCut() {
        val text = "نص قصير."
        assertEquals(text, BrainAnswer.quote(text, 700))
    }
}
