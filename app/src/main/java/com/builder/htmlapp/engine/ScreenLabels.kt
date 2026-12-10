package com.builder.htmlapp.engine

/**
 * The label of one numbered element in the screen text the model was shown.
 *
 * The loop only ever sees the rendered text, so that is where a label has to come from: the same
 * text the model read, not a second read of the tree that could disagree with it. Both renderers put
 * the number in square brackets at the start of a line and the element's own text in double quotes
 * (`[3] Button "Place your order"`), which is what this reads.
 */
object ScreenLabels {

    /**
     * The text of element [index], or null when that element is not in the text or carries no text.
     * A control with no text at all (an icon button, a picture) cannot be judged, and null says so.
     */
    fun labelOf(screen: String, index: Int): String? {
        val head = "[$index]"
        for (raw in screen.lineSequence()) {
            val line = raw.trimStart()
            if (!line.startsWith(head)) continue
            val rest = line.substring(head.length)
            /* [1] must not answer for [12]. */
            if (rest.isNotEmpty() && rest[0].isDigit()) continue
            val open = rest.indexOf('"')
            if (open < 0) return null
            val close = rest.indexOf('"', open + 1)
            if (close < 0) return null
            return rest.substring(open + 1, close).trim().ifEmpty { null }
        }
        return null
    }
}
