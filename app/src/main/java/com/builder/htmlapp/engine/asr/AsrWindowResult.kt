package com.builder.htmlapp.engine.asr

import kotlin.math.exp

/**
 * What a finished decode pass produced, decided without ONNX.
 *
 * Split out of [com.builder.htmlapp.share.NawahAsr] on purpose: the end of a window used to be
 * judged by the token counter, which goes back to zero on every blank frame, so a window whose
 * last frame was silence returned an empty piece and its whole text was dropped. The rule now
 * looks at the text itself. Keeping it here makes that a JVM test instead of a claim, because
 * NawahAsr needs ONNX Runtime and an Android Context and cannot run in a unit test.
 */
object AsrWindowResult {

    /** SentencePiece marks a space with U+2581; GPT-2 style vocabularies use U+0120. */
    private const val SPACE_MARK = '\u2581'
    private const val ALT_SPACE_MARK = '\u0120'
    private val RUNS = Regex(" +")

    data class Piece(val text: String, val confidence: Double, val tokens: Int)

    fun text(raw: String): String =
        raw.replace(SPACE_MARK, ' ').replace(ALT_SPACE_MARK, ' ').let { RUNS.replace(it, " ") }.trim()

    /**
     * Null only when the window produced no text at all, so a silent window still answers empty
     * and nothing is invented from silence.
     *
     * [tokensSinceReset] is the counter that resets on every blank frame. It being zero is not a
     * reason to throw the text away, it only means the last frames of the window were blank.
     * Confidence keeps the scale the app already uses (mean token probability over that same
     * counter), so AsrGate sees the same numbers it saw before for windows that end on a token.
     */
    fun of(raw: String, probSum: Double, tokensSinceReset: Int): Piece? {
        val t = text(raw)
        if (t.isEmpty()) return null
        val n = if (tokensSinceReset > 0) tokensSinceReset else 1
        return Piece(t, exp(probSum / n), tokensSinceReset)
    }
}
