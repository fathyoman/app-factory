package com.builder.htmlapp.engine

/**
 * Where to press when the node itself will not take the press.
 *
 * Some controls in some apps are drawn on top of a view that does not accept a click action, so the
 * press that TapGuard correctly approved still comes back false. The idea comes from MuseDive's
 * GestureDriver (Apache-2.0): fall back to a touch at the point on the screen.
 *
 * Only the point is decided here, and only after TapGuard has already approved the press: a refusal
 * for a gone, doubled, hidden or covered control never reaches this. Percentages in, pixels out, so
 * the arithmetic can be checked without a phone.
 */
object FallbackTap {

    /**
     * The middle of the box, in pixels, or null when the box is not a real target: off the screen,
     * upside down, or thinner than [MIN_SPAN_PCT] in either direction.
     */
    @JvmStatic
    fun point(
        leftPct: Int,
        topPct: Int,
        rightPct: Int,
        bottomPct: Int,
        widthPx: Int,
        heightPx: Int
    ): IntArray? {
        if (widthPx <= 0 || heightPx <= 0) return null
        val l = clamp(leftPct)
        val t = clamp(topPct)
        val r = clamp(rightPct)
        val b = clamp(bottomPct)
        if (r - l < MIN_SPAN_PCT || b - t < MIN_SPAN_PCT) return null
        val x = ((l + r) * widthPx) / 200
        val y = ((t + b) * heightPx) / 200
        if (x <= 0 || y <= 0 || x >= widthPx || y >= heightPx) return null
        return intArrayOf(x, y)
    }

    /** A box has to be at least this wide and this tall to be worth touching. */
    const val MIN_SPAN_PCT = 1

    private fun clamp(pct: Int): Int = if (pct < 0) 0 else if (pct > 100) 100 else pct
}
