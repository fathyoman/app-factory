package com.builder.htmlapp.engine

/**
 * A sentence that asks for more than one command.
 *
 * «افتح يوتيوب والكاميرا» is two commands joined by و. The parser understands one, so the whole
 * sentence used to go to the model: a cloud round trip, on a slow phone, for a word the rules could
 * have split. The idea comes from the way `line` splits a sentence on its conjunctions (MIT).
 *
 * The split only counts when every part is a command the parser already knows; anything else is a
 * sentence, and sentences still go to the model. Pure: the parser arrives as a function.
 */
object CompoundCommand {

    /**
     * The conjunctions that join two commands. The waw is written attached to the next word
     * («يوتيوب والكاميرا»), so it is the space before it that marks the join; whether the split is
     * real is decided by [parts], which asks the parser about every piece.
     */
    private val JOINERS = listOf(" ثم ", " بعدين ", " وبعدين ", " and ", " then ", " و")

    /**
     * The parts of [text] when it is a compound command, or a single part when it is not. [parses] is
     * the caller's own parser: a part that it does not understand makes the whole thing one part.
     */
    @JvmStatic
    fun parts(text: String, parses: (String) -> Boolean): List<String> {
        val whole = text.trim()
        if (whole.isEmpty()) return listOf(whole)
        val pieces = split(whole)
        if (pieces.size < 2) return listOf(whole)
        return if (pieces.all { parses(it) }) pieces else listOf(whole)
    }

    /** Splits on the joining words, keeping the words inside each command. */
    @JvmStatic
    fun split(text: String): List<String> {
        var work = " " + text.trim() + " "
        for (j in JOINERS) {
            work = work.replace(j, "\u0000")
        }
        return work.split('\u0000').map { it.trim() }.filter { it.isNotEmpty() }
    }
}
