package com.builder.htmlapp.nativeui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * أدوات المهمة: الموافقة على الهدف مرة واحدة، والحلقة مابتشتغلش قبلها،
 * والتقرير بيرجّع آخر حاجة حصلت بالحرف.
 */
class NativeTaskSkillsTest {

    private class Fake(
        var up: Boolean = true,
        var busy: Boolean = false,
        var last: String? = null
    ) : NativeTaskSkills.Tasks {
        val started = ArrayList<String>()
        override fun available() = up
        override fun busy() = busy
        override fun start(goal: String): String {
            started.add(goal)
            return "بدأت المهمة على الشاشة: " + goal
        }
        override fun stop(): String {
            stops++
            return "تمام، هوقف قبل الخطوة اللي بعدها."
        }
        var stops = 0
        override fun last() = last
    }

    private val now = 2_000_000L

    @Before
    fun clean() = PendingActions.clear()

    @After
    fun tidy() = PendingActions.clear()

    private fun run(t: Fake, id: String, args: Map<String, String>): Pair<Boolean, String> =
        NativeTaskSkills.build(true, t) { now }.first { it.id == id }.execute(args)

    @Test
    fun theToolsAreOffWithoutTheSwitch() {
        assertEquals(0, NativeTaskSkills.build(false, Fake()) { now }.size)
        assertEquals(0, NativeTaskSkills.build(true, null) { now }.size)
        assertEquals(
            listOf("screen_task", "phone_task", "task_stop", "task_report"),
            NativeTaskSkills.build(true, Fake()) { now }.map { it.id }
        )
    }

    @Test
    fun noTaskWithoutTheScreenServiceAndItSaysHowToTurnItOn() {
        val t = Fake(up = false)
        val (ok, text) = run(t, "screen_task", mapOf("goal" to "افتح الملاحظات"))
        assertTrue(!ok)
        assertTrue(text.contains("إمكانية الوصول"))
        assertTrue(t.started.isEmpty())
        assertTrue(PendingActions.pending(now).isEmpty())
    }

    @Test
    fun aMissingGoalIsRefused() {
        val t = Fake()
        val (ok, _) = run(t, "screen_task", emptyMap())
        assertTrue(!ok)
        assertTrue(PendingActions.pending(now).isEmpty())
    }

    @Test
    fun aSecondTaskIsRefusedWhileOneIsRunning() {
        val t = Fake(busy = true)
        val (ok, text) = run(t, "screen_task", mapOf("goal" to "حاجة"))
        assertTrue(!ok)
        assertTrue(text.contains("فيه مهمة شغالة"))
        assertTrue(t.started.isEmpty())
    }

    @Test
    fun theCardShowsTheGoalAndTheCapsAndNothingRunsBeforeApproval() {
        val t = Fake()
        val (ok, text) = run(t, "screen_task", mapOf("goal" to "افتح الملاحظات واعمل واحدة جديدة"))
        assertTrue(!ok)
        assertTrue(text.contains("افتح الملاحظات واعمل واحدة جديدة"))
        assertTrue(text.contains("12 خطوة"))
        assertTrue(text.contains("90 ثانية"))
        assertTrue(text.contains("طلب باسورد"))
        assertTrue(text.contains("دفع أو شراء"))
        assertTrue(t.started.isEmpty())

        val card = PendingActions.pending(now).single()
        assertEquals("مهمة على الشاشة", card.title)
        assertTrue(card.body.contains("افتح الملاحظات واعمل واحدة جديدة"))

        val (ran, said) = PendingActions.approve(card.id, now)!!
        assertTrue(ran)
        assertTrue(said.contains("بدأت المهمة"))
        assertEquals(listOf("افتح الملاحظات واعمل واحدة جديدة"), t.started)
    }

    @Test
    fun cancellingTheCardStartsNothing() {
        val t = Fake()
        run(t, "screen_task", mapOf("goal" to "حاجة"))
        val card = PendingActions.pending(now).single()
        PendingActions.cancel(card.id, now)
        assertTrue(t.started.isEmpty())
        assertTrue(PendingActions.pending(now).isEmpty())
    }

    @Test
    fun stoppingNeedsNoCardAndReachesTheLoop() {
        val t = Fake()
        val (ok, text) = run(t, "task_stop", emptyMap())
        assertTrue(ok)
        assertEquals(1, t.stops)
        assertTrue(text.contains("هوقف"))
        assertTrue(PendingActions.pending(now).isEmpty())
    }

    @Test
    fun theReportToolSaysThereIsNothingYetOrReturnsTheLastReport() {
        val t = Fake()
        val (ok, text) = run(t, "task_report", emptyMap())
        assertTrue(ok)
        assertTrue(text.contains("مافيش تقرير"))

        t.last = "مهمة: افتح الملاحظات\n1. دوس على 1 — الشاشة اتغيّرت\nوقفت: شاشة فيها طلب باسورد"
        val (ok2, text2) = run(t, "task_report", emptyMap())
        assertTrue(ok2)
        assertTrue(text2.contains("شاشة فيها طلب باسورد"))
    }
}
