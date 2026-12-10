package com.builder.htmlapp.engine.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The microphone's three answers must run in order, one at a time, and each must know it failed
 * before the next one starts. The page asks for the reason twice per failed open, so the chain is
 * counted once per failure rather than once per question.
 */
class MicFallbackTest {

    @Before fun fresh() { MicFallback.reset() }

    @Test
    fun the_first_failure_starts_the_second_answer_and_says_the_first_one_failed() {
        assertEquals(MicFallback.Step.RELEASE_BEFORE_GRANT, MicFallback.current())
        val r = MicFallback.afterFailure(1_000)
        assertEquals(MicFallback.Step.CLOSE_AND_RETRY, r.step)
        assertTrue("the first failure must move the chain on", r.advanced)
        assertEquals(
            "each step is logged as the one running and the one that failed",
            listOf("release-before-grant failed", "close-and-retry running"),
            MicFallback.log()
        )
    }

    @Test
    fun the_two_questions_about_one_failure_move_the_chain_once() {
        MicFallback.afterFailure(1_000)
        val again = MicFallback.afterFailure(1_000 + MicFallback.SAME_FAILURE_MS - 1)
        assertFalse("the same failure asked twice is not a second failure", again.advanced)
        assertEquals(MicFallback.Step.CLOSE_AND_RETRY, again.step)
        assertEquals("one failure, one pair of log lines", 2, MicFallback.log().size)
    }

    @Test
    fun the_second_failure_asks_the_owner_to_close_other_apps() {
        MicFallback.afterFailure(1_000)
        val r = MicFallback.afterFailure(1_000 + MicFallback.SAME_FAILURE_MS + 600)
        assertEquals(MicFallback.Step.ASK_TO_CLOSE_OTHERS, r.step)
        assertEquals(
            listOf("release-before-grant failed", "close-and-retry running", "close-and-retry failed", "ask-to-close-others running"),
            MicFallback.log()
        )
        val msg = MicFallback.message(r.step)
        assertTrue("the last answer asks the owner to close other apps", msg.contains("اقفل"))
        assertFalse("and does not name a cause it cannot see", msg.contains("جهاز تاني"))
    }

    @Test
    fun the_chain_never_goes_back_or_runs_two_steps_at_once() {
        var t = 1_000L
        val seen = ArrayList<MicFallback.Step>()
        repeat(6) { seen.add(MicFallback.afterFailure(t).step); t += 1_000 }
        assertEquals(
            "it moves forward once per failure and stops at the last answer instead of looping",
            listOf(
                MicFallback.Step.CLOSE_AND_RETRY, MicFallback.Step.ASK_TO_CLOSE_OTHERS, MicFallback.Step.ASK_TO_CLOSE_OTHERS,
                MicFallback.Step.ASK_TO_CLOSE_OTHERS, MicFallback.Step.ASK_TO_CLOSE_OTHERS, MicFallback.Step.ASK_TO_CLOSE_OTHERS
            ),
            seen
        )
        assertTrue("every step that ran is in the log", MicFallback.log().contains("ask-to-close-others running"))
        assertEquals("a step is only ever started once", 1, MicFallback.log().count { it == "close-and-retry running" })
    }
}
