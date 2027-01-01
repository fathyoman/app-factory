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
        var items = ArrayList<NativeReminderSkills.Item>()
        var cancelOk = true
        val cancelled = ArrayList<Int>()
        override fun pending(): List<NativeReminderSkills.Item> = items.toList()
        override fun cancel(id: Int): Boolean {
            cancelled.add(id)
            if (cancelOk) items.removeAll { it.id == id }
            return cancelOk
        }
        override fun schedule(text: String, seconds: Long): NativeReminderSkills.Reminder? {
            asked.add(text to seconds)
            return result ?: NativeReminderSkills.Reminder(7, 1_700_000_000_000L, true)
        }
        override fun format(dueAt: Long) = "١٠:٣٠"
    }

    private val now = 3_000_000L

    private fun run(r: Fake, args: Map<String, String>): Pair<Boolean, String> =
        NativeReminderSkills.build(true, r).first { it.id == "schedule_reminder" }.execute(args)

    private fun runTool(r: Fake, id: String, args: Map<String, String>): Pair<Boolean, String> =
        NativeReminderSkills.build(true, r).first { it.id == id }.execute(args)

    @Test
    fun theToolIsOffWithoutReminders() {
        assertEquals(0, NativeReminderSkills.build(true, null).size)
        assertEquals(0, NativeReminderSkills.build(false, Fake()).size)
        assertEquals(
            listOf("schedule_reminder", "list_reminders", "cancel_reminder"),
            NativeReminderSkills.build(true, Fake()).map { it.id }
        )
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
            override fun pending(): List<NativeReminderSkills.Item> = emptyList()
            override fun cancel(id: Int) = false
            override fun format(dueAt: Long) = "?"
        }
        val (ok, text) = NativeReminderSkills.build(true, r).first { it.id == "schedule_reminder" }
            .execute(mapOf("title" to "x", "seconds" to "60"))
        assertTrue(!ok)
        assertTrue(text.contains("مقدرتش"))
    }

    @Test
    fun listingSaysWhenNothingIsWaiting() {
        val (ok, text) = runTool(Fake(), "list_reminders", emptyMap())
        assertTrue(ok)
        assertTrue(text.contains("مفيش تذكيرات"))
    }

    @Test
    fun listingShowsIdTimeAndText() {
        val f = Fake()
        f.items = arrayListOf(
            NativeReminderSkills.Item(3, "اشرب مياه", 1_700_000_100_000L),
            NativeReminderSkills.Item(4, "اتصل بالبنك", 1_700_000_050_000L)
        )
        val (ok, text) = runTool(f, "list_reminders", emptyMap())
        assertTrue(ok)
        assertTrue(text.contains("2 تذكير"))
        assertTrue(text.contains("اشرب مياه"))
        assertTrue(text.contains("اتصل بالبنك"))
        /* الأقرب الأول */
        assertTrue(text.indexOf("اتصل بالبنك") < text.indexOf("اشرب مياه"))
    }

    @Test
    fun cancellingGoesThroughTheCardAndIsVerified() {
        val f = Fake()
        f.items = arrayListOf(NativeReminderSkills.Item(5, "حاجة", 1_700_000_000_000L))
        val (ok, text) = runTool(f, "cancel_reminder", mapOf("id" to "5"))
        /* الكارت معناه «مستني موافقة» — مش نجاح. */
        assertTrue(!ok)
        assertTrue(text.contains("مستني موافقتك"))
        assertTrue(f.cancelled.isEmpty())

        val card = PendingActions.pending(now).single()
        val (ran, said) = PendingActions.approve(card.id, now)!!
        assertTrue(ran)
        assertTrue(said.contains("اتلغى"))
        assertEquals(listOf(5), f.cancelled)
    }

    @Test
    fun cancellingSomethingThatIsNotWaitingIsRefused() {
        val (ok, text) = runTool(Fake(), "cancel_reminder", mapOf("id" to "9"))
        assertTrue(!ok)
        assertTrue(text.contains("مفيش تذكير مستني"))
        assertTrue(PendingActions.pending(now).isEmpty())
    }

    @Test
    fun aCancelThatDoesNotTakeEffectIsAFailure() {
        val f = Fake()
        f.cancelOk = false
        f.items = arrayListOf(NativeReminderSkills.Item(6, "حاجة", 1_700_000_000_000L))
        runTool(f, "cancel_reminder", mapOf("id" to "6"))
        val (ran, said) = PendingActions.approve(PendingActions.pending(now).single().id, now)!!
        assertTrue(!ran)
        assertTrue(said.contains("لسه مستني"))
    }
}
