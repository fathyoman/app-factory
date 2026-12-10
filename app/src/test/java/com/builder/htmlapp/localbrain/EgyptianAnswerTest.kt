package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** المسار: الاستخراج، الباس التاني، والفلاج. كله من غير إنجن ومن غير موديل. */
class EgyptianAnswerTest {

    private val q = "ايه تعريف الإخلاص عند الجنيد؟"

    @Test fun flag_off_returns_null_and_touches_nothing() {
        var called = 0
        assertEquals(false, EgyptianAnswer.ENABLED)
        val out = EgyptianAnswer.answer(q, false, true, { _, _ -> called++; "الإجابة: 6" }, { _, _ -> called++; "6" }, { "مقطع" })
        assertNull(out)
        assertEquals(0, called)
    }

    @Test fun takes_the_last_answer_line_not_the_first() {
        val raw = "الإجابة: مسودة\nبعد تفكير أطول\nالإجابة: تصفية القلب"
        assertEquals("تصفية القلب", EgyptianAnswer.extractAnswer(raw))
    }

    @Test fun no_answer_line_means_no_match() {
        assertNull(EgyptianAnswer.extractAnswer("كلام من غير السطر"))
    }

    @Test fun first_line_skips_the_think_block() {
        val raw = "</think>\n\nالإخلاص تصفية القلب.\nزيادة"
        assertEquals("الإخلاص تصفية القلب.", EgyptianAnswer.firstLine(raw))
    }

    @Test fun with_pass2_unavailable_an_echo_goes_straight_to_the_passage_in_one_call() {
        var p1 = 0
        var p2 = 0
        val out = EgyptianAnswer.answer(q, true, false, { _, _ -> p1++; "الإجابة: $q" }, { _, _ -> p2++; "x" }, { "مقطع من الكتاب" })
        assertEquals("مقطع من الكتاب", out)
        assertEquals(1, p1)
        assertEquals(0, p2)
    }

    @Test fun with_pass2_unavailable_a_bare_answer_line_also_goes_to_the_passage() {
        var p2 = 0
        val out = EgyptianAnswer.answer(q, true, false, { _, _ -> "الإجابة:" }, { _, _ -> p2++; "x" }, { "مقطع" })
        assertEquals("مقطع", out)
        assertEquals(0, p2)
    }

    @Test fun with_pass2_unavailable_a_clean_pass1_answer_is_still_used() {
        val out = EgyptianAnswer.answer(q, true, false, { _, _ -> "الإجابة: تصفية القلب" }, { _, _ -> "x" }, { "مقطع" })
        assertEquals("تصفية القلب", out)
    }

    @Test fun pass1_answer_is_used_and_pass2_never_runs() {
        var p2 = 0
        val out = EgyptianAnswer.answer(q, true, true, { _, _ -> "تفكير…\nالإجابة: تصفية القلب" }, { _, _ -> p2++; "x" }, { "مقطع" })
        assertEquals("تصفية القلب", out)
        assertEquals(0, p2)
    }

    @Test fun pass2_runs_exactly_once_when_pass1_has_no_answer_line() {
        var p2 = 0
        val out = EgyptianAnswer.answer(q, true, true, { _, _ -> "كلام من غير سطر" }, { _, _ -> p2++; "الإخلاص تصفية القلب." }, { "مقطع" })
        assertEquals("الإخلاص تصفية القلب.", out)
        assertEquals(1, p2)
    }

    @Test fun pass1_echo_runs_pass2_and_a_pass2_echo_falls_back_to_the_passage() {
        var p2 = 0
        val out = EgyptianAnswer.answer(q, true, true, { _, _ -> "الإجابة: $q" }, { _, _ -> p2++; q }, { "مقطع من الكتاب" })
        assertEquals("مقطع من الكتاب", out)
        assertEquals(1, p2)
    }
}
