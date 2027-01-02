package com.builder.htmlapp.nativeui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** phone_control: كل فعل بكارت لو بيغيّر حاجة، وقراءة Labs من غير كارت. */
class NativeControlSkillsTest {

    private class Fake(
        var opens: Boolean = true,
        var labsOut: String = "اتعمل",
        var labsOk: Boolean = true
    ) : NativeControlSkills.Control {
        var dev = 0
        var notif = 0
        val ran = ArrayList<Pair<String, String>>()
        val undone = ArrayList<Pair<String, String>>()
        override fun openDevOptions(): Boolean {
            dev++
            return opens
        }
        override fun openNotifAccess(): Boolean {
            notif++
            return opens
        }
        override fun labsList() = "labs: a, b"
        override fun labsRun(id: String, arg: String): LabResult {
            ran.add(id to arg)
            return LabResult(labsOk, labsOut)
        }
        override fun labsUndo(id: String, arg: String): LabResult {
            undone.add(id to arg)
            return LabResult(labsOk, labsOut)
        }
    }

    private val now = 9_000_000L

    @Before
    fun clean() = PendingActions.clear()

    @After
    fun tidy() = PendingActions.clear()

    private fun run(c: Fake, args: Map<String, String>): Pair<Boolean, String> =
        NativeControlSkills.build(true, c) { now }.single().execute(args)

    @Test
    fun theToolIsOffWithoutControl() {
        assertEquals(0, NativeControlSkills.build(true, null) { now }.size)
        assertEquals(0, NativeControlSkills.build(false, Fake()) { now }.size)
        assertEquals(listOf("phone_control"), NativeControlSkills.build(true, Fake()) { now }.map { it.id })
    }

    @Test
    fun anUnknownActionIsRefusedWithTheList() {
        val c = Fake()
        val (ok, text) = run(c, mapOf("action" to "format_phone"))
        assertTrue(!ok)
        assertTrue(text.contains("dev_options"))
        assertTrue(PendingActions.pending(now).isEmpty())
    }

    @Test
    fun aMissingActionIsRefused() {
        assertTrue(!run(Fake(), emptyMap()).first)
    }

    @Test
    fun openingDevOptionsWarnsThatItIsAPrivilegedScreenAndWaitsForTheCard() {
        val c = Fake()
        val (ok, text) = run(c, mapOf("action" to "dev_options"))
        assertTrue(!ok)
        assertTrue(text.contains("إعدادات تخريبية"))
        assertEquals(0, c.dev)

        val card = PendingActions.pending(now).single()
        val (ran, said) = PendingActions.approve(card.id, now)!!
        assertTrue(ran)
        assertTrue(said.contains("فتحت"))
        assertEquals(1, c.dev)
    }

    @Test
    fun notificationAccessSaysItIsABroadPermission() {
        val c = Fake()
        val (ok, text) = run(c, mapOf("action" to "notif_access"))
        assertTrue(!ok)
        assertTrue(text.contains("إذن واسع"))
        assertEquals(0, c.notif)
    }

    @Test
    fun aScreenThatDoesNotOpenIsNotReportedAsOpened() {
        val c = Fake(opens = false)
        run(c, mapOf("action" to "dev_options"))
        val (ran, said) = PendingActions.approve(PendingActions.pending(now).single().id, now)!!
        assertTrue(!ran)
        assertTrue(said.contains("مقدرتش"))
    }

    @Test
    fun listingLabsNeedsNoCard() {
        val c = Fake()
        val (ok, text) = run(c, mapOf("action" to "labs_list"))
        assertTrue(ok)
        assertTrue(text.contains("labs"))
        assertTrue(PendingActions.pending(now).isEmpty())
    }

    @Test
    fun runningALabsToolNeedsAnIdAndACard() {
        val c = Fake()
        val (bad, badText) = run(c, mapOf("action" to "labs_run"))
        assertTrue(!bad)
        assertTrue(badText.contains("id"))

        val (ok, text) = run(c, mapOf("action" to "labs_run", "id" to "tool_a", "arg" to "x"))
        /* الكارت معناه «مستني موافقة» — مش نجاح. */
        assertTrue(!ok)
        assertTrue(text.contains("مستني موافقتك"))
        assertTrue(c.ran.isEmpty())

        val card = PendingActions.pending(now).single()
        val (ran, said) = PendingActions.approve(card.id, now)!!
        assertTrue(ran)
        assertTrue(said.contains("اتعمل"))
        assertEquals(listOf("tool_a" to "x"), c.ran)
    }

    /**
     * العيب: الشات كان بيخمّن الفشل من كلمات في النص، فنص زي «الشيزوكو مش شغال» كان بيتقري نجاح.
     * دلوقتي النتيجة من LabResult نفسه.
     */
    @Test
    fun aFailedLabsRunIsReportedAsFailureEvenWhenTheWordsLookHarmless() {
        val c = Fake(labsOk = false, labsOut = "الشيزوكو متسطّب بس مش شغال دلوقتي")
        run(c, mapOf("action" to "labs_run", "id" to "theme", "arg" to "list"))
        val card = PendingActions.pending(now).single()
        val (ok, said) = PendingActions.approve(card.id, now)!!
        assertTrue("لازم تتقال فاشلة", !ok)
        assertTrue(said.contains("مش شغال"))
    }

    @Test
    fun undoGoesThroughTheCardToo() {
        val c = Fake()
        run(c, mapOf("action" to "labs_undo", "id" to "tool_a"))
        val (ran, _) = PendingActions.approve(PendingActions.pending(now).single().id, now)!!
        assertTrue(ran)
        assertEquals(listOf("tool_a" to ""), c.undone)
    }
}
