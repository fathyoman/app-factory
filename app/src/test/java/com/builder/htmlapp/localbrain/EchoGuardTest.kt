package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** الحارس: الحالات اللي لازم يحملها، بنصوص ثابتة ومن غير موديل. */
class EchoGuardTest {

    private val q = "ايه تعريف الإخلاص عند الجنيد دلوقتي؟"

    @Test fun exact_echo_above_threshold_is_discarded() {
        assertTrue(EchoGuard.isEcho(q, q))
    }

    @Test fun echo_with_prefix_and_trailer_is_still_an_echo() {
        assertTrue(EchoGuard.isEcho(q, "الإجابة: ايه تعريف الإخلاص عند الجنيد دلوقتي؟ [end of text]"))
    }

    @Test fun short_answer_that_is_not_an_echo_is_kept() {
        assertFalse(EchoGuard.isEcho(q, "الإخلاص هو تصفية القلب من كل ما سوى الله."))
    }

    @Test fun long_answer_is_never_checked() {
        val long = (1..60).joinToString(" ") { "كلمة$it" } + " " + q
        assertEquals(60 + EchoGuard.tokens(q), EchoGuard.tokens(long))
        assertFalse(EchoGuard.isEcho(q, long))
    }

    @Test fun cleaning_strips_prefix_trailer_and_punctuation() {
        assertEquals("الاخلاص تصفيه القلب", EchoGuard.clean("الإجابة: الإخلاص، تصفية القلب. [end of text]"))
    }

    @Test fun pass2_echo_falls_back_to_the_passage_and_never_tries_a_third_time() {
        var secondCalls = 0
        val out = EchoGuard.choose(q, q, { secondCalls++; q }, { "مقطع من الكتاب" })
        assertEquals("مقطع من الكتاب", out)
        assertEquals(1, secondCalls)
    }

    @Test fun pass2_answer_is_used_when_it_is_not_an_echo() {
        val out = EchoGuard.choose(q, q, { "الإخلاص تصفية القلب." }, { "مقطع" })
        assertEquals("الإخلاص تصفية القلب.", out)
    }

    @Test fun good_first_answer_never_runs_pass2() {
        var secondCalls = 0
        val out = EchoGuard.choose(q, "الإخلاص تصفية القلب.", { secondCalls++; "x" }, { "مقطع" })
        assertEquals("الإخلاص تصفية القلب.", out)
        assertEquals(0, secondCalls)
    }
}
