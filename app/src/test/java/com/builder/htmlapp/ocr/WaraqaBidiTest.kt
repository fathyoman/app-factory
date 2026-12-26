package com.builder.htmlapp.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Reading order for a line the recogniser wrote left to right.
 *
 * The inputs are what the model emits for a printed line: the characters in the order they appear
 * on the page. The expected outputs are what the page says. The directionality table under these
 * is the one thing that has to be right: with a table off by one, Arabic letters are classified as
 * European numbers and the line comes back exactly as it went in — which is what happened once.
 */
class WaraqaBidiTest {

    @Test
    fun anArabicLineComesBackInReadingOrder() {
        assertEquals("القرآن الكرمي", WaraqaBidi.logical("يمركلا نآرقلا"))
    }

    @Test
    fun aRealLineFromAPrintedPage() {
        val visual = "نيققحملا يأر هيلع رقتسا يذلا نكلو ، يثيللا ديز نب ةماسأ وه : تلق"
        assertEquals("قلت : هو أسامة بن زيد الليثي ، ولكن الذي استقر عليه رأي المحققين",
            WaraqaBidi.logical(visual))
    }

    @Test
    fun aLatinWordStaysItsOwnWayUp() {
        assertEquals("العالم Hello", WaraqaBidi.logical("Hello ملاعلا"))
    }

    @Test
    fun bracketsAreMirroredBack() {
        assertEquals("(١) أي عالٍ شديد", WaraqaBidi.logical("ديدش ٍلاع يأ (١)"))
    }

    @Test
    fun aLineWithNoArabicIsLeftAlone() {
        val latin = "Kitab al-Salihin, p. 16"
        assertEquals(latin, WaraqaBidi.logical(latin))
        assertFalse(WaraqaBidi.hasRtl(latin))
        assertTrue(WaraqaBidi.hasRtl("صفحة"))
    }

    /*
     * ٢٦ ديسمبر (مراجعة): مرجع الحديث كان بيتقطع. «٤/ ٢١١ (٣٤٧٠)» كان بيطلع
     * «٤/ (٣٤٧٠) ٢١١» — الرقم اللي بين قوسين بيتحشر جوه رقم الجزء/الصفحة.
     */
    @Test
    fun aPartAndPageNumberStaysInOnePiece() {
        val visual = ".(٤٨)و (٤٧)و (٤٦) (٢٧٦٦) ١٠٣ /٨ ملسمو ،(٣٤٧٠) ٢١١ /٤ يراخبلا :هجرخأ - ٢٠"
        val logical = WaraqaBidi.logical(visual)
        assertTrue("the page and volume number has to stay together: $logical",
            logical.contains("٢١١ /٤"))
        assertTrue("the bracketed hadith number follows it, not inside it: $logical",
            logical.indexOf("٢١١ /٤") < logical.indexOf("(٣٤٧٠)"))
        assertTrue("and so does the second reference: $logical", logical.contains("١٠٣ /٨"))
        assertTrue("the first word is the footnote number: $logical", logical.contains("٢٠-"))
    }

    @Test
    fun aSlashBetweenTwoNumbersDoesNotSplitThem() {
        val logical = WaraqaBidi.logical("٤٢/٢١١ :ةلأسملا")
        assertTrue("$logical", logical.contains("٤٢/٢١١") || logical.contains("٢١١/٤٢"))
    }
}
