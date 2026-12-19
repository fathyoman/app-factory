package com.builder.htmlapp.share.core

/**
 * When the audio held so far should be handed on instead of waiting for a full chunk.
 *
 * The live session used to send a chunk only when it filled up, so a short question waited for the
 * rest of the five seconds before anything was transcribed. [EndPointer] already knows when the
 * question ended; this is the one decision the mic loop makes from that answer, kept here so it can
 * be checked without a microphone.
 */
object UtteranceFlush {

    /** Below this there is nothing worth encoding: it is the tail of a click, not a word. */
    const val MIN_BUFFER_MS = 200L

    /**
     * True when the buffer should be encoded and sent now: the question ended with voice in it, and
     * what is held is long enough to be more than a click.
     */
    @JvmStatic
    fun now(decision: EndPointer.Decision, bufferedMs: Long, hasSpeech: Boolean): Boolean {
        if (decision !is EndPointer.Decision.Ended) return false
        if (!decision.speech) return false
        if (!hasSpeech) return false
        return bufferedMs >= MIN_BUFFER_MS
    }
}
