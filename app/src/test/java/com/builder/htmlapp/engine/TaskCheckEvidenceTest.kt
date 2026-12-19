package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * «خلصت» is the model's word about its own work. These tests pin the rule that the word alone is
 * never a pass: a summary with no action behind it is inconclusive, and only an action that ran and
 * changed the screen can pass.
 */
class TaskCheckEvidenceTest {

    private fun ev(action: String, ran: Boolean = true, verified: Boolean = true) =
        TaskCheck.ActionEvidence(action, ran, before = "a", after = if (verified) "b" else "a", verified = verified)

    @Test
    fun `a confident summary with no action is not a pass`() {
        val v = TaskCheck.judge("افتح الإعدادات", "خلصت: عملت كل حاجة بنجاح", "")
        assertEquals(TaskCheck.Outcome.INCONCLUSIVE, v.outcome)
        assertEquals("قال خلص من غير ما ينفذ أي فعل", v.why)
    }

    @Test
    fun `an action that ran but changed nothing is not a pass either`() {
        val v = TaskCheck.judge("افتح الإعدادات", "خلصت: دوست على الزرار", "", listOf(ev("tap", verified = false)))
        assertEquals(TaskCheck.Outcome.INCONCLUSIVE, v.outcome)
        assertEquals(true, v.why.contains("مفيش ولا واحد اتأكد"))
    }

    @Test
    fun `an action that ran and changed the screen is a pass`() {
        val v = TaskCheck.judge("افتح الإعدادات", "خلصت: فتحت الإعدادات", "", listOf(ev("tap «الإعدادات»")))
        assertEquals(TaskCheck.Outcome.PASS, v.outcome)
        assertEquals(true, v.why.contains("tap"))
    }

    @Test
    fun `a failed action is recorded and never counts as proof`() {
        val v = TaskCheck.judge("افتح الإعدادات", "خلصت: حاولت", "", listOf(ev("tap", ran = false, verified = false)))
        assertEquals(TaskCheck.Outcome.INCONCLUSIVE, v.outcome)
    }

    @Test
    fun `the named target still has to be there`() {
        val v = TaskCheck.judge("افتح «الإعدادات»", "خلصت: عملت اللي طلبته", "", listOf(ev("tap")))
        assertEquals(TaskCheck.Outcome.FAIL, v.outcome)
    }

    @Test
    fun `a stop is a fail whatever the evidence says`() {
        val v = TaskCheck.judge("افتح الإعدادات", "وقفت قبل اللمس", "", listOf(ev("tap")))
        assertEquals(TaskCheck.Outcome.FAIL, v.outcome)
    }
}
