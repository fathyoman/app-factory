package com.builder.htmlapp.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The row finder, on pages whose rows are known exactly.
 *
 * These prove the geometry, not the reading: no model runs here. The accuracy numbers for the model
 * are in qa/ocr-receipt/, and the device behaviour needs the phone.
 */
class PageRowsTest {

    private fun page(width: Int, height: Int, bars: List<IntArray>, paper: Int = 245, ink: Int = 15,
                     lightAt: (Int) -> Double = { 1.0 }): GrayPage {
        val px = ByteArray(width * height)
        for (y in 0 until height) {
            val k = lightAt(y)
            for (x in 0 until width) {
                var v = paper
                for (b in bars) {
                    if (y >= b[0] && y < b[1] && x >= b[2] && x < b[3]) v = ink
                }
                px[y * width + x] = (v * k).toInt().coerceIn(0, 255).toByte()
            }
        }
        return GrayPage(width, height, px)
    }

    private val threeBars = listOf(
        intArrayOf(20, 40, 60, 540),
        intArrayOf(60, 80, 60, 460),
        intArrayOf(100, 120, 60, 500)
    )

    @Test
    fun `three bars become three rows in reading order`() {
        val rows = PageRows.rows(page(600, 160, threeBars))
        assertEquals("the number of rows", 3, rows.size)
        assertEquals(listOf(20, 60, 100), rows.map { it.top })
        assertEquals(listOf(40, 80, 120), rows.map { it.bottom })
    }

    @Test
    fun `a row keeps the columns that carry ink`() {
        val rows = PageRows.rows(page(600, 160, threeBars))
        assertEquals(60, rows[0].left)
        assertEquals(540, rows[0].right)
        assertEquals(460, rows[1].right)
    }

    @Test
    fun `dots above a line do not become their own row`() {
        // A 2 px mark 3 px above the bar: the gap is under the merge distance, so it belongs to the row.
        val bars = listOf(intArrayOf(20, 40, 60, 540), intArrayOf(17, 19, 200, 210), intArrayOf(90, 110, 60, 400))
        val rows = PageRows.rows(page(600, 160, bars))
        assertEquals(2, rows.size)
        assertEquals(17, rows[0].top)
    }

    @Test
    fun `a sliver of noise is not a row`() {
        val bars = listOf(intArrayOf(20, 40, 60, 540), intArrayOf(80, 83, 60, 540))
        val rows = PageRows.rows(page(600, 160, bars))
        assertEquals(1, rows.size)
    }

    @Test
    fun `a shadowed part of the page is read the same as the lit part`() {
        // The bottom half sits in deep shadow: its paper is darker than the lit half's grey, so one
        // global threshold turns the whole shadowed region into ink and the rows inside it are lost.
        val shadowed = page(600, 160, threeBars, lightAt = { y -> if (y < 70) 1.0 else 0.28 })
        val raw = PageRows.rows(shadowed).map { it.top }
        val flat = PageRows.rows(PageRows.flatten(shadowed)).map { it.top }
        assertEquals("after flattening the rows are where they were drawn", listOf(20, 60, 100), flat)
        assertNotEquals("the unflattened page was expected to lose them, it found $raw", listOf(20, 60, 100), raw)
    }

    @Test
    fun `otsu puts the threshold between ink and paper`() {
        val p = page(200, 100, listOf(intArrayOf(10, 90, 20, 180)))
        val t = PageRows.otsu(p)
        // Any value from the ink level up to just below the paper separates this page; Otsu is free to
        // pick the lowest one, so the test asks that ink is on one side and paper on the other.
        assertTrue("ink must be at or below the threshold, it was $t", 15 <= t)
        assertTrue("paper must be above the threshold, it was $t", t < 245)
    }

    @Test
    fun `a crop carries padding and the row's own columns`() {
        val p = page(600, 160, threeBars)
        val row = PageRows.rows(p)[0]
        val crop = PageRows.crop(p, row)
        assertTrue("crop is taller than the row", crop.height > row.height)
        assertEquals("crop keeps the row's columns", row.width, crop.width)
        assertTrue("crop starts above the row", crop.height >= row.height + 2)
    }

    @Test
    fun `an empty page has no rows`() {
        assertEquals(0, PageRows.rows(page(400, 200, emptyList())).size)
    }
}
