package com.builder.htmlapp.engine

/**
 * Two readings of one screen: what it is made of, and what it says.
 *
 * The loop used to compare whole screen texts to decide whether an action did anything. That works on
 * a test fixture and fails on a phone: a clock that ticks, a counter, a price that updates or a feed
 * that scrolls makes every read different, so "the screen did not change" almost never fired and the
 * loop kept pressing the same control.
 *
 * [shape] is the screen with runs of digits replaced, so the clock and the counter stop counting as
 * change while a different screen, a dialog on top or a list that grew still do. [values] is the exact
 * text, so the two can be told apart: same shape and same values is a screen that did not move at all,
 * same shape with other values is the same screen showing something new, which is progress.
 */
data class ScreenSignature(val shape: String, val values: Int) {

    fun sameShapeAs(that: ScreenSignature): Boolean = shape == that.shape

    fun identicalTo(that: ScreenSignature): Boolean = shape == that.shape && values == that.values

    companion object {
        /** A run of digits is the clock, the counter and the price, which move on their own. */
        private val DIGITS = Regex("\\d+")

        fun ofText(text: String): ScreenSignature {
            val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val shape = lines.joinToString("\n") { DIGITS.replace(it, "#") }
            return ScreenSignature(shape, text.hashCode())
        }
    }
}
