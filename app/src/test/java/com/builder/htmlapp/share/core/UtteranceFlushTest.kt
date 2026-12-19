package com.builder.htmlapp.share.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The buffer goes out the moment the question ends, and only then: a silence that held no voice, a
 * buffer too short to be a word, or a loop that is still listening all wait.
 */
class UtteranceFlushTest {

    private val endedWithVoice = EndPointer.Decision.Ended(EndPointer.Reason.SILENCE, true, 2_400L)
    private val endedEmpty = EndPointer.Decision.Ended(EndPointer.Reason.SILENCE, false, 1_300L)

    @Test
    fun a_question_that_ended_with_voice_goes_out_at_once() {
        assertTrue(UtteranceFlush.now(endedWithVoice, bufferedMs = 2_400L, hasSpeech = true))
    }

    @Test
    fun a_buffer_too_short_to_be_a_word_waits_for_the_full_chunk() {
        assertFalse(UtteranceFlush.now(endedWithVoice, bufferedMs = 100L, hasSpeech = true))
        assertFalse(UtteranceFlush.now(endedWithVoice, bufferedMs = UtteranceFlush.MIN_BUFFER_MS - 1, hasSpeech = true))
    }

    @Test
    fun a_chunk_the_gate_calls_silent_is_not_sent_early() {
        assertFalse(UtteranceFlush.now(endedWithVoice, bufferedMs = 2_400L, hasSpeech = false))
    }

    @Test
    fun an_end_with_no_voice_in_the_whole_buffer_sends_nothing() {
        assertFalse(UtteranceFlush.now(endedEmpty, bufferedMs = 2_400L, hasSpeech = true))
    }

    @Test
    fun a_loop_that_is_still_listening_keeps_filling() {
        assertFalse(UtteranceFlush.now(EndPointer.Decision.Listening, bufferedMs = 2_400L, hasSpeech = true))
    }

    @Test
    fun the_hard_stop_also_flushes() {
        val cap = EndPointer.Decision.Ended(EndPointer.Reason.CAP, true, 20_000L)
        assertTrue(UtteranceFlush.now(cap, bufferedMs = 5_000L, hasSpeech = true))
    }
}
