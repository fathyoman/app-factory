package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * schedule_reminder: السقوف، وإن النجاح معناه «اتسجّل واتقرا» مش «هيرن».
 */
class NativeReminderSkillsTest {

    private class Fake(var result: NativeReminderSkills.Reminder? = null) :
        NativeReminderSkills.Reminders {
        val asked = ArrayList<Pair<String, Long>>()
        override fun schedule(text: String, seconds: Long): NativeReminderSkills.Reminder? {
            asked.add(text to seconds)
            return result ?: NativeReminderSkills.Reminder(7, 1_700_000_000_000L, true)
        }
        override fun format(dueAt: Long) = "١٠:٣٠"
    }

    private fun run(r: Fake, args: Map<String, String>): Pair<Boolean, String> =
        NativeReminderSkills.build(true, r).single().execute(args)

    @Test
    fun theToolIsOffWithoutReminders() {
        assertEquals(0, NativeReminderSkills.build(true, null).size)
        assertEquals(0, NativeReminderSkills.build(false, Fake()).size)
        assertEquals(listOf("schedule_reminder"), NativeReminderSkills.build(true, Fake()).map { it.id })
    }

    @Test
    fun aReminderIsStoredAndTheReplySaysWhatWasStored() {
        val r = Fake()
        val (ok, text) = run(r, mapOf("title" to "اشرب مياه", "body" to "كوباية", "seconds" to "600"))
        assertTrue(ok)
        assertTrue(text.contains("اتسجّل تذكير رقم 7"))
        assertTrue(text.contains("١٠:٣٠"))
        assertTrue(text.contains("بالظبط"))
        assertTrue(text.contains("اتقرا من سجل الوعود"))
        assertEquals(listOf(("اشرب مياه — كوباية") to 600L), r.asked)
    }

    @Test
    fun anApproximateAlarmSaysSoInsteadOfPretendingItIsExact() {
        val r = Fake(NativeReminderSkills.Reminder(9, 1_700_000_000_000L, false))
        val (ok, text) = run(r, mapOf("title" to "حاجة", "seconds" to "60"))
        assertTrue(ok)
        assertTrue(text.contains("تقريبي"))
    }

    @Test
    fun aTitleOnlyReminderWorks() {
        val r = Fake()
        val (ok, text) = run(r, mapOf("title" to "اتصل بأمك", "seconds" to "30"))
        assertTrue(ok)
        assertTrue(text.contains("اتصل بأمك"))
        assertEquals(listOf("اتصل بأمك" to 30L), r.asked)
    }

    @Test
    fun emptyTextIsRefused() {
        val r = Fake()
        val (ok, _) = run(r, mapOf("seconds" to "60"))
        assertTrue(!ok)
        assertTrue(r.asked.isEmpty())
    }

    @Test
    fun badSecondsAreRefused() {
        val r = Fake()
        assertTrue(!run(r, mapOf("title" to "x", "seconds" to "0")).first)
        assertTrue(!run(r, mapOf("title" to "x", "seconds" to "-5")).first)
        assertTrue(!run(r, mapOf("title" to "x", "seconds" to "9999999999")).first)
        assertTrue(!run(r, mapOf("title" to "x", "seconds" to "كتير")).first)
        assertTrue(!run(r, mapOf("title" to "x")).first)
        assertTrue(r.asked.isEmpty())
    }

    @Test
    fun aStoreThatFailsIsNotReportedAsScheduled() {
        val r = object : NativeReminderSkills.Reminders {
            override fun schedule(text: String, seconds: Long): NativeReminderSkills.Reminder? = null
            override fun format(dueAt: Long) = "?"
        }
        val (ok, text) = NativeReminderSkills.build(true, r).single()
            .execute(mapOf("title" to "x", "seconds" to "60"))
        assertTrue(!ok)
        assertTrue(text.contains("مقدرتش"))
    }
}
