package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** الحلقة: الصيغة المغلقة، السقوف، إعادة المحاولة، وإشارات الوقوف. */
class ScreenTaskTest {

    private class FakeHost(
        var screen: String = "شاشة عادية\n1. زر",
        var ver: Long = 1L,
        var changes: Boolean = true,
        var clockStep: Long = 0L,
        /** شات نوفا قدام؟ وبيتغيّر امتى. */
        var own: Boolean = false,
        var ownForMs: Long = 0L
    ) : ScreenTask.Host {
        var paused = 0L
        override fun ownApp(): Boolean {
            if (!own) return false
            if (ownForMs <= 0L) return true
            /* بنحاكي فا بيفتح التطبيق التاني بعد ownForMs. */
            if (t >= ownForMs) { own = false; return false }
            return true
        }
        override fun pause(ms: Long) { paused += ms; t += ms }
        var t = 0L
        var taps = ArrayList<Int>()
        override fun read() = screen
        override fun version() = ver
        override fun tap(index: Int, version: Long): Boolean {
            taps.add(index)
            if (changes) ver++
            return true
        }
        override fun type(field: String, value: String): String? = if (changes) value else null
        override fun scroll(): Boolean { if (changes) ver++; return true }
        override fun back(): Boolean { if (changes) ver++; return true }
        override fun now(): Long { t += clockStep; return t }
    }

    private fun planner(vararg replies: String): (String, List<String>) -> String {
        var i = 0
        return { _, _ -> replies[minOf(i++, replies.size - 1)] }
    }

    @Test
    fun theClosedFormatIsParsedAndAnythingElseIsRejected() {
        assertEquals(ScreenTask.Step.Tap(3), ScreenTask.parse("TAP 3"))
        assertEquals(ScreenTask.Step.Type("com.x:id/a", "مرحبا"), ScreenTask.parse("TYPE com.x:id/a|مرحبا"))
        assertEquals(ScreenTask.Step.Scroll, ScreenTask.parse("scroll"))
        assertEquals(ScreenTask.Step.Back, ScreenTask.parse("BACK"))
        assertEquals(ScreenTask.Step.Done, ScreenTask.parse("DONE"))
        assertTrue(ScreenTask.parse("STOP الشاشة مش مفهومة") is ScreenTask.Step.Stop)
        assertEquals(null, ScreenTask.parse("أعتقد إننا ندوس على الزرار التاني"))
        assertEquals(null, ScreenTask.parse("TAP حاجة"))
        assertEquals(null, ScreenTask.parse("TYPE من-غير-فاصل"))
    }

    @Test
    fun dangerSignalsAreNamedExactly() {
        assertEquals("شاشة فيها طلب صلاحية", ScreenTask.dangerIn("السماح بالوصول إلى الملفات؟ Allow"))
        assertEquals("شاشة فيها طلب باسورد", ScreenTask.dangerIn("أدخل كلمة السر"))
        assertEquals("شاشة فيها دفع أو شراء", ScreenTask.dangerIn("Confirm payment 120 EGP"))
        assertEquals("تطبيق بنك أو دفع", ScreenTask.dangerIn("Visa ending 1234"))
        assertEquals("شاشة فيها حذف", ScreenTask.dangerIn("Delete all messages"))
        assertEquals("شاشة فيها إرسال لحد", ScreenTask.dangerIn("Send to Ahmed"))
        assertEquals(null, ScreenTask.dangerIn("قائمة الملاحظات\n1. اشتري لبن"))
    }

    @Test
    fun aCleanTaskRunsToDoneAndSaysTheFinishWasTheModelsCall() {
        val host = FakeHost()
        val o = ScreenTask.run("افتح الملاحظات", host, planner("TAP 1", "TAP 2", "DONE"))
        assertTrue(o.done)
        assertTrue(o.modelClaimedDone)
        assertEquals(2, o.lines.size)
        assertTrue(ScreenTask.report(o).contains("ده قرار الموديل"))
    }

    @Test
    fun aStepThatChangesNothingIsRetriedThenCountedAsFailure() {
        val host = FakeHost(changes = false)
        val o = ScreenTask.run("حاجة", host, planner("TAP 1"))
        assertEquals(6, host.taps.size)            // ٣ خطوات فاشلة × محاولتين
        assertEquals(3, o.lines.size)
        assertEquals("الشاشة ماغيّرتش", o.lines.first().verified)
        assertTrue(o.stoppedBy!!.contains("٣ إخفاقات"))
    }

    @Test
    fun aDangerousScreenStopsBeforeAnyActionWithTheReason() {
        val host = FakeHost(screen = "أدخل كلمة السر للدخول")
        val o = ScreenTask.run("افتح الحساب", host, planner("TAP 1"))
        assertEquals("شاشة فيها طلب باسورد", o.stoppedBy)
        assertTrue(host.taps.isEmpty())
        assertTrue(ScreenTask.report(o).contains("شاشة فيها طلب باسورد"))
    }

    @Test
    fun theUserStopLandsBetweenStepsNotInsideOne() {
        val host = FakeHost()
        var asked = 0
        val o = ScreenTask.run("لف", host, planner("TAP 1"), cancelled = { asked++ >= 1 })
        assertEquals(1, o.lines.size)                     // الخطوة اللي كانت شغالة خلصت
        assertEquals(1, host.taps.size)                   // ومفيش دوسة تانية بعدها
        assertEquals(ScreenTask.STOPPED_BY_USER, o.stoppedBy)
        assertTrue(ScreenTask.report(o).contains("وقفتها انت"))
    }

    @Test
    fun stoppingBeforeTheFirstStepDoesNothingAtAll() {
        val host = FakeHost()
        val o = ScreenTask.run("حاجة", host, planner("TAP 1"), cancelled = { true })
        assertTrue(o.lines.isEmpty())
        assertTrue(host.taps.isEmpty())
        assertEquals(ScreenTask.STOPPED_BY_USER, o.stoppedBy)
    }

    @Test
    fun theStepCapStopsTheLoop() {
        val host = FakeHost()
        val o = ScreenTask.run("لف", host, planner("TAP 1"))
        assertEquals(ScreenTask.MAX_STEPS, o.lines.size)
        assertTrue(o.stoppedBy!!.contains("12"))
    }

    @Test
    fun theTimeCapStopsTheLoop() {
        val host = FakeHost(clockStep = 30_000L)
        val o = ScreenTask.run("لف", host, planner("TAP 1"))
        assertTrue(o.stoppedBy!!.contains("الوقت"))
        assertTrue(o.lines.size < ScreenTask.MAX_STEPS)
    }

    @Test
    fun unparseableRepliesStopAfterThree() {
        val host = FakeHost()
        val o = ScreenTask.run("حاجة", host, planner("أنا مش متأكد إيه اللي بعد كده"))
        assertTrue(o.stoppedBy!!.contains("مش بالصيغة"))
        assertTrue(o.lines.isEmpty())
        assertTrue(host.taps.isEmpty())
    }

    @Test
    fun theModelSayingStopIsHonouredWithItsOwnReason() {
        val host = FakeHost()
        val o = ScreenTask.run("حاجة", host, planner("STOP الشاشة فيها حاجة غريبة"))
        assertEquals("الشاشة فيها حاجة غريبة", o.stoppedBy)
        assertTrue(!o.done)
    }

    /* العيب اللي اتصلح: الكارت بيقعد في شات نوفا، وشات نوفا فيه كلمات زي «باسورد» و«دفع».
       الحلقة كانت بتقراه كأنه الشاشة الهدف، فتقف فورًا بعد الموافقة. */
    @Test
    fun theLoopDoesNotReadNovasOwnChatAsTheTargetScreen() {
        val host = FakeHost(own = true, ownForMs = 1_000L)
        val o = ScreenTask.run("افتح الملاحظات", host, planner("TAP 1", "DONE"))
        assertTrue("مانفعش: وقف بـ" + o.stoppedBy, o.stoppedBy == null || !o.stoppedBy!!.contains("طلب"))
        assertTrue(o.modelClaimedDone)
    }

    @Test
    fun ifTheChatStaysOpenTheLoopSaysSoInsteadOfCallingItADangerScreen() {
        val host = FakeHost(own = true, ownForMs = 0L)
        val o = ScreenTask.run("حاجة", host, planner("TAP 1"))
        assertEquals(ScreenTask.OWN_APP_IN_FRONT, o.stoppedBy)
        assertTrue(host.taps.isEmpty())
        assertTrue(o.lines.isEmpty())
    }

    /* «pin» جوه «spinning» و«send» جوه «sender» مش إشارات خطر — الكلمة اللاتينية بحدودها. */
    @Test
    fun latinDangerWordsOnlyMatchWholeWords() {
        assertEquals(null, ScreenTask.dangerIn("Now spinning the wheel"))
        assertEquals(null, ScreenTask.dangerIn("Sender: Ahmed"))
        assertEquals(null, ScreenTask.dangerIn("Shopping cart is empty"))
        assertEquals("شاشة فيها طلب باسورد", ScreenTask.dangerIn("Enter your PIN"))
        assertEquals("شاشة فيها إرسال لحد", ScreenTask.dangerIn("Send"))
    }

    @Test
    fun arabicSignalsStillMatchInsideTheSentence() {
        assertEquals("شاشة فيها طلب باسورد", ScreenTask.dangerIn("من فضلك أدخل كلمة السر"))
        assertEquals("شاشة فيها دفع أو شراء", ScreenTask.dangerIn("اضغط ادفع دلوقتي"))
    }
}
