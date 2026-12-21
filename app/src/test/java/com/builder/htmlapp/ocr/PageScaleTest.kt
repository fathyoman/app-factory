package com.builder.htmlapp.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Scaling a photographed page down to the size the recogniser reads.
 *
 * The numbers this rule comes from are in [PageScale]: a 147-pixel line read at 58.9% character
 * error against 1.5% for a 29-pixel one, because every line is squashed to 32 pixels before the
 * model sees it. These tests prove the geometry of the rule, not the reading.
 */
class PageScaleTest {

    private fun page(width: Int, height: Int, bars: List<IntArray>): GrayPage {
        val px = ByteArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                var v = 245
                for (b in bars) if (y >= b[0] && y < b[1] && x >= b[2] && x < b[3]) v = 15
                px[y * width + x] = v.toByte()
            }
        }
        return GrayPage(width, height, px)
    }

    /** Five bars 80 pixels tall, far apart so the row finder keeps them apart. */
    private fun tallPage(): GrayPage {
        val bars = (0 until 5).map { intArrayOf(40 + it * 160, 40 + it * 160 + 80, 30, 500) }
        return page(600, 900, bars)
    }

    @Test
    fun medianOfTheRowsIsTheMiddleHeight() {
        val rows = PageRows.rows(tallPage())
        assertEquals(5, rows.size)
        assertEquals(80, PageScale.medianRowHeight(rows))
    }

    @Test
    fun aTallPageIsScaledToTheTargetLineHeight() {
        val median = PageScale.medianRowHeight(PageRows.rows(tallPage()))
        val factor = PageScale.factorFor(median)
        assertTrue("an 80 px line should be scaled down, got $factor", factor < 0.9)
        val scaled = PageScale.resize(tallPage(), factor)
        val after = PageScale.medianRowHeight(PageRows.rows(scaled))
        assertTrue("line height after scaling was $after, wanted near ${PageScale.TARGET}",
            after >= PageScale.TARGET - 12 && after <= PageScale.TARGET + 12)
    }

    @Test
    fun aPageAlreadyAtTheTargetIsLeftAlone() {
        assertEquals(1.0, PageScale.factorFor(PageScale.TARGET), 0.0001)
        assertEquals(1.0, PageScale.factorFor(40), 0.0001)
        assertEquals(1.0, PageScale.factorFor(56), 0.0001)
        val same = PageScale.resize(tallPage(), 1.0)
        assertEquals(600, same.width)
        assertEquals(900, same.height)
    }

    @Test
    fun aShortPageIsNeverBlownUp() {
        assertEquals(1.0, PageScale.factorFor(18), 0.0001)
    }

    @Test
    fun scalingKeepsInkDarkAndPaperLight() {
        val scaled = PageScale.resize(tallPage(), 0.5)
        val t = PageRows.otsu(scaled)
        val ink = scaled.px.count { (it.toInt() and 0xFF) <= t }
        assertTrue("a page of five dark bars kept no ink after scaling", ink > 0)
        assertTrue("scaling turned the whole page into ink", ink < scaled.px.size / 2)
    }
}
