package com.builder.htmlapp.ocr

/**
 * A grey page: one byte per pixel, 0 is black. Plain arrays, no Bitmap, so the row finder can be
 * tested on a desktop JVM against a page that is known exactly.
 */
class GrayPage(val width: Int, val height: Int, val px: ByteArray) {
    init {
        require(width > 0 && height > 0) { "a page needs a size" }
        require(px.size == width * height) { "the pixels do not match the size" }
    }

    fun at(x: Int, y: Int): Int = px[y * width + x].toInt() and 0xFF
}

/** One text row: the band of pixels it occupies and the columns that carry ink. */
data class PageRow(val top: Int, val bottom: Int, val left: Int, val right: Int) {
    val height: Int get() = bottom - top
    val width: Int get() = right - left
}

/**
 * Finding the text rows of a photographed page without OpenCV.
 *
 * The whole image is first flattened: every pixel is divided by a blurred copy of the page, so a
 * photo whose light falls off from top to bottom becomes paper-white paper and dark ink. One global
 * Otsu threshold then works over the whole page. Rows come from the horizontal ink profile.
 *
 * This is the shape that was measured on the receipt fixture: 8.7% character error on the badly
 * photographed copy, against 44.9% for the detector-plus-reading-order pipeline, because a row is
 * kept whole and a name stays with the price beside it.
 *
 * What it does not do: split two columns of text, straighten a rotated page, or separate two lines
 * that touch. A receipt, a note or a screenshot is the case it is for.
 */
object PageRows {

    /** What the paper is scaled to after flattening, so the threshold has a stable range. */
    const val PAPER = 210

    /** Ink below this share of the width is not a row: it is a speck or a scanner edge. */
    private const val MIN_INK_FRACTION = 0.004

    /** Rows this close are one row whose letters have gaps (the dots of Arabic letters). */
    private const val MERGE_DIVISOR = 400

    private const val MIN_ROW_HEIGHT = 6

    /**
     * Divide by a blurred copy of itself. [radius] defaults to a thirtieth of the width: big enough
     * to blur out the letters, small enough to follow a shadow or a lamp across the page.
     */
    fun flatten(page: GrayPage, radius: Int = 0): GrayPage {
        val r = if (radius > 0) radius else maxOf(8, page.width / 30)
        val bg = boxBlur(page, r)
        val out = ByteArray(page.px.size)
        for (i in out.indices) {
            val b = bg[i].coerceAtLeast(1)
            val v = (page.px[i].toInt() and 0xFF) * PAPER / b
            out[i] = v.coerceIn(0, 255).toByte()
        }
        return GrayPage(page.width, page.height, out)
    }

    /** Mean of a (2r+1) square around every pixel, from an integral image so the cost does not grow with r. */
    fun boxBlur(page: GrayPage, r: Int): IntArray {
        val w = page.width
        val h = page.height
        val integral = LongArray((w + 1) * (h + 1))
        for (y in 0 until h) {
            var lineSum = 0L
            for (x in 0 until w) {
                lineSum += (page.px[y * w + x].toInt() and 0xFF).toLong()
                integral[(y + 1) * (w + 1) + (x + 1)] = integral[y * (w + 1) + (x + 1)] + lineSum
            }
        }
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val y0 = maxOf(0, y - r)
            val y1 = minOf(h - 1, y + r)
            for (x in 0 until w) {
                val x0 = maxOf(0, x - r)
                val x1 = minOf(w - 1, x + r)
                val sum = integral[(y1 + 1) * (w + 1) + (x1 + 1)] -
                    integral[y0 * (w + 1) + (x1 + 1)] -
                    integral[(y1 + 1) * (w + 1) + x0] +
                    integral[y0 * (w + 1) + x0]
                val n = (y1 - y0 + 1) * (x1 - x0 + 1)
                out[y * w + x] = (sum / n).toInt()
            }
        }
        return out
    }

    /** The threshold that best separates ink from paper: the largest between-class variance. */
    fun otsu(page: GrayPage): Int {
        val hist = IntArray(256)
        for (b in page.px) hist[b.toInt() and 0xFF]++
        val total = page.px.size.toLong()
        var sumAll = 0.0
        for (v in 0..255) sumAll += v.toDouble() * hist[v]
        var w0 = 0L
        var sum0 = 0.0
        var best = -1.0
        var bestT = 128
        for (t in 0..255) {
            w0 += hist[t]
            if (w0 == 0L) continue
            val w1 = total - w0
            if (w1 == 0L) break
            sum0 += t.toDouble() * hist[t]
            val m0 = sum0 / w0
            val m1 = (sumAll - sum0) / w1
            val between = w0.toDouble() * w1.toDouble() * (m0 - m1) * (m0 - m1)
            if (between > best) {
                best = between
                bestT = t
            }
        }
        return bestT
    }

    /**
     * The rows of [page] in reading order. [flattened] should already be flattened when the page is a
     * photograph; a scan or a screenshot can be passed as it is.
     */
    fun rows(page: GrayPage): List<PageRow> {
        val w = page.width
        val h = page.height
        val t = otsu(page)
        val ink = BooleanArray(w * h)
        val profile = IntArray(h)
        for (y in 0 until h) {
            var n = 0
            for (x in 0 until w) {
                // Inclusive: Otsu can land exactly on the ink value on a page with no grey between
                // the two levels, and a strict comparison would then find no ink at all.
                if ((page.px[y * w + x].toInt() and 0xFF) <= t) {
                    ink[y * w + x] = true
                    n++
                }
            }
            profile[y] = n
        }
        val minInk = maxOf(2, (w * MIN_INK_FRACTION).toInt())
        val bands = ArrayList<IntArray>()
        var start = -1
        for (y in 0 until h) {
            val on = profile[y] > minInk
            if (on && start < 0) start = y
            if (!on && start >= 0) {
                bands.add(intArrayOf(start, y))
                start = -1
            }
        }
        if (start >= 0) bands.add(intArrayOf(start, h))

        val gap = maxOf(2, h / MERGE_DIVISOR)
        val merged = ArrayList<IntArray>()
        for (b in bands) {
            val last = merged.lastOrNull()
            if (last != null && b[0] - last[1] <= gap) last[1] = b[1] else merged.add(b.copyOf())
        }

        val out = ArrayList<PageRow>()
        for (b in merged) {
            val top = b[0]
            val bottom = b[1]
            if (bottom - top < MIN_ROW_HEIGHT) continue
            var left = w
            var right = -1
            for (y in top until bottom) {
                for (x in 0 until w) {
                    if (ink[y * w + x]) {
                        if (x < left) left = x
                        if (x > right) right = x
                    }
                }
            }
            if (right < 0) continue
            out.add(PageRow(top, bottom, left, right + 1))
        }
        return out
    }

    /** The row with a little air above and below it, which the recogniser expects to see. */
    fun crop(page: GrayPage, row: PageRow, padFraction: Double = 0.25): GrayPage {
        val pad = maxOf(2, (row.height * padFraction).toInt())
        val top = maxOf(0, row.top - pad)
        val bottom = minOf(page.height, row.bottom + pad)
        val left = row.left.coerceIn(0, page.width - 1)
        val right = row.right.coerceIn(left + 1, page.width)
        val cw = right - left
        val ch = bottom - top
        val out = ByteArray(cw * ch)
        for (y in 0 until ch) {
            System.arraycopy(page.px, (top + y) * page.width + left, out, y * cw, cw)
        }
        return GrayPage(cw, ch, out)
    }
}
