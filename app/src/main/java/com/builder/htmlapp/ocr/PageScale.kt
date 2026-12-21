package com.builder.htmlapp.ocr

/**
 * Bringing a photographed page down to the size the recogniser actually reads.
 *
 * [NanoLine] resizes every line crop to 32 pixels high before it goes into the model, so a photo
 * whose lines are 150 pixels tall is squashed more than four times, and squashing a blurred, noisy
 * photo aliases it instead of using the detail. Measured on the Egyptian receipt fixture, rendered
 * at three widths and photographed the same way each time:
 *
 *   700 px wide, median line  29 px, 1.5% character error
 *   1400 px wide, median line 64 px, 12.8%
 *   3000 px wide, median line 147 px, 58.9%
 *
 * The higher the resolution, the worse it read, and the cause is the 32-pixel input, not the photo.
 * So a page whose lines are much taller than the target is scaled down first, to about [TARGET]
 * pixels a line, and the rows are found again on the smaller page.
 *
 * What this is not: a claim that a real phone photo reads well. The three numbers above are a
 * synthetic receipt; a real photographed receipt still needs measuring.
 */
object PageScale {

    /** The line height the recogniser was trained around. [NanoLine.HEIGHT] is the squash it does. */
    const val TARGET = 40

    /**
     * Above this the page is worth scaling down. Between [TARGET] and here the change measured
     * under two points of character error, which is inside the noise of the fixture, so the page is
     * left alone and the phone keeps its detail for the next thing that reads it.
     */
    const val NO_SCALE_BELOW = 56

    /** The middle row height of a page: half the rows are taller, half are shorter. */
    fun medianRowHeight(rows: List<PageRow>): Int {
        if (rows.isEmpty()) return 0
        val h = IntArray(rows.size) { rows[it].height }
        h.sort()
        return h[h.size / 2]
    }

    /**
     * How much to shrink a page whose rows are [median] tall: 1.0 means leave it alone. A page with
     * short rows is never blown up, because enlarging adds no detail to what the photo caught.
     */
    fun factorFor(median: Int): Double {
        if (median <= NO_SCALE_BELOW) return 1.0
        return TARGET.toDouble() / median.toDouble()
    }

    /**
     * Shrink a grey page by [factor] with a box average over each output pixel's own area, so a
     * speck of noise is averaged out rather than picked up. A factor of 1 or more returns the page.
     */
    fun resize(page: GrayPage, factor: Double): GrayPage {
        if (factor >= 0.999) return page
        val f = factor.coerceAtLeast(0.05)
        val w = maxOf(1, Math.round(page.width * f).toInt())
        val h = maxOf(1, Math.round(page.height * f).toInt())
        val out = ByteArray(w * h)
        for (y in 0 until h) {
            val sy0 = (y * page.height / h)
            val sy1 = maxOf(sy0 + 1, ((y + 1) * page.height / h))
            for (x in 0 until w) {
                val sx0 = (x * page.width / w)
                val sx1 = maxOf(sx0 + 1, ((x + 1) * page.width / w))
                var sum = 0L
                var n = 0
                for (sy in sy0 until minOf(sy1, page.height)) {
                    val base = sy * page.width
                    for (sx in sx0 until minOf(sx1, page.width)) {
                        sum += (page.px[base + sx].toInt() and 0xFF)
                        n++
                    }
                }
                out[y * w + x] = (if (n > 0) sum / n else 0).toByte()
            }
        }
        return GrayPage(w, h, out)
    }
}
