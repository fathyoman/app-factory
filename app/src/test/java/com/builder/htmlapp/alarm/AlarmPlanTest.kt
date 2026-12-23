package com.builder.htmlapp.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Android 14 can refuse an exact alarm. Salma's review (23 December) said this was never checked:
 * the prayer alarm asked for an exact alarm inside `catch (Throwable ignored)`, so a refusal armed
 * nothing and said nothing. These tests hold the decision and the sentence that goes with it.
 */
class AlarmPlanTest {

    @Test
    fun `an allowed phone gets an exact alarm`() {
        assertEquals(AlarmPlan.Mode.EXACT, AlarmPlan.choose(true))
    }

    @Test
    fun `a refusing phone still gets an alarm, and it is not called exact`() {
        assertEquals(AlarmPlan.Mode.INEXACT, AlarmPlan.choose(false))
    }

    @Test
    fun `the inexact note says it may be late and where the permission lives`() {
        val n = AlarmPlan.note(AlarmPlan.Mode.INEXACT, "الأذان")
        assertTrue("names what is affected: $n", n.contains("الأذان"))
        assertTrue("says it may be late: $n", n.contains("يتأخر"))
        assertTrue("says where to fix it: $n", n.contains("إذن المنبه الدقيق"))
    }

    @Test
    fun `the exact note does not carry a warning`() {
        val n = AlarmPlan.note(AlarmPlan.Mode.EXACT, "التذكير")
        assertTrue(n.contains("التذكير"))
        assertTrue("no warning when there is nothing to warn about: $n", !n.contains("يتأخر"))
    }
}
