package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** innovator: failures, provider errors, cancellation and step limits of AgentLoop (JVM, fake model and UI, no sleeping). */
class AgentLoopRobustnessTest {

    private class Model(private val f: (Int) -> String) : ModelClient {
        var calls = 0
        override fun decide(system: String, user: String): String { calls++; return f(calls) }
    }

    private open class Ui(private val changing: Boolean = true) : AgentLoop.UiController {
        var screens = 0
        var taps = 0
        var scrolls = 0
        override fun screenText(): String { screens++; return if (changing) "[0] Button \"s$screens\"" else "[0] Button \"same\"" }
        override fun tap(index: Int): Boolean { taps++; return true }
        override fun type(text: String) = true
        override fun scroll(): Boolean { scrolls++; return true }
        override fun back() = true
        override fun home() = true
        override fun openApp(name: String) = true
    }

    private val tap = "{\"action\":\"tap\",\"index\":0,\"text\":null,\"why\":\"x\"}"
    private val scroll = "{\"action\":\"scroll\",\"index\":null,\"text\":null,\"why\":\"x\"}"

    private fun loop(m: ModelClient, ui: AgentLoop.UiController, steps: Int = 12) = AgentLoop(m, ui, steps, 0L)

    @Test fun modelThatThrowsGivesAClearStopNotACrash() {
        val ui = Ui()
        val r = loop(Model { throw IllegalStateException("boom") }, ui).run("افتح الكاميرا") { }
        assertTrue(r, r.startsWith("وقفت: حصل خطأ غير متوقع"))
        assertTrue(r.contains("IllegalStateException"))
        assertEquals(0, ui.taps)
    }

    @Test fun uiThatThrowsOnScreenReadGivesAClearStop() {
        val ui = object : Ui() { override fun screenText(): String = throw RuntimeException("no service") }
        val m = Model { tap }
        val r = loop(m, ui).run("افتح الكاميرا") { }
        assertTrue(r, r.startsWith("وقفت: حصل خطأ غير متوقع"))
        assertEquals(0, m.calls)
    }

    @Test fun uiThatThrowsOnTapGivesAClearStop() {
        val ui = object : Ui() { override fun tap(index: Int): Boolean = throw RuntimeException("gone") }
        val r = loop(Model { tap }, ui).run("افتح الكاميرا") { }
        assertTrue(r, r.startsWith("وقفت: حصل خطأ غير متوقع"))
    }

    @Test fun providerHttpErrorIsReportedNotCalledUnclear() {
        val m = Model { "خطأ من مزوّد النموذج (429): rate limit" }
        val ui = Ui()
        val r = loop(m, ui).run("افتح الكاميرا") { }
        assertTrue(r, r.startsWith("وقفت: خطأ من مزوّد النموذج (429)"))
        assertEquals(1, m.calls)
        assertEquals(0, ui.taps)
    }

    @Test fun connectionFailureIsReported() {
        val m = Model { "فشل الاتصال بمزوّد النموذج: UnknownHostException: x" }
        val r = loop(m, Ui()).run("افتح الكاميرا") { }
        assertTrue(r, r.startsWith("وقفت: فشل الاتصال بمزوّد النموذج"))
        assertEquals(1, m.calls)
    }

    @Test fun unparseableReplyStopsAfterOneCall() {
        val m = Model { "مش JSON خالص" }
        val r = loop(m, Ui()).run("افتح الكاميرا") { }
        assertEquals("وقفت: النموذج ما رجّعش فعل مفهوم.", r)
        assertEquals(1, m.calls)
    }

    @Test fun cancelBeforeRunDoesNothing() {
        val m = Model { tap }
        val ui = Ui()
        val l = loop(m, ui)
        l.cancel()
        assertEquals(AgentLoop.CANCELLED, l.run("افتح الكاميرا") { })
        assertEquals(0, m.calls)
        assertEquals(0, ui.taps)
    }

    @Test fun cancelDuringAModelCallStopsBeforeTheActionRuns() {
        lateinit var l: AgentLoop
        val ui = Ui()
        val m = Model { l.cancel(); tap }
        l = loop(m, ui)
        assertEquals(AgentLoop.CANCELLED, l.run("افتح الكاميرا") { })
        assertEquals(1, m.calls)
        assertEquals(0, ui.taps)
    }

    @Test fun cancelBetweenStepsStopsTheRun() {
        lateinit var l: AgentLoop
        val ui = object : Ui() { override fun tap(index: Int): Boolean { l.cancel(); return super.tap(index) } }
        val m = Model { tap }
        l = loop(m, ui)
        assertEquals(AgentLoop.CANCELLED, l.run("افتح الكاميرا") { })
        assertEquals(1, ui.taps)
        assertEquals(1, m.calls)
    }

    @Test fun stepLimitStopsALoopThatNeverFinishes() {
        val ui = Ui()
        val m = Model { scroll }
        val r = loop(m, ui, 3).run("افتح الكاميرا") { }
        assertEquals("وقفت بعد 3 خطوة من غير ما أخلص.", r)
        assertEquals(3, m.calls)
        assertEquals(3, ui.scrolls)
    }

    @Test fun unchangedScreenGivesUpAfterTwoAttempts() {
        val ui = Ui(changing = false)
        val m = Model { tap }
        val r = loop(m, ui).run("افتح الكاميرا") { }
        assertEquals("وقفت: الشاشة ما اتغيرتش بعد محاولتين.", r)
        assertEquals(2, ui.taps)
        assertEquals(2, m.calls)
    }

    @Test fun finishedTaskStillReturnsTheSummary() {
        val m = Model { "{\"action\":\"done\",\"why\":\"فتحت الكاميرا\"}" }
        /* كلام الموديل لوحده مابقاش نجاح: الرد بيرجع زي ما هو، ومعاه سطر إن التحقق مالوش دليل. */
        val r = loop(m, Ui()).run("افتح الكاميرا") { }
        assertTrue(r, r.startsWith("خلصت: فتحت الكاميرا"))
        assertTrue(r, r.contains("التحقق البرمجي"))
    }

    @Test fun aTapThatChangedTheScreenIsAVerifiedFinish() {
        var tapped = false
        val m = Model {
            if (tapped) "{\"action\":\"done\",\"why\":\"فتحت الكاميرا\"}"
            else { tapped = true; "{\"action\":\"tap\",\"index\":0}" }
        }
        /* دليل الإنجاز بقى: الشاشة اتغيرت *و* كلمة الهدف ظهرت بعد الفعل.
           الشاشة اللي اتغيرت لوحدها مش دليل — الحالة دي متغطية في AgentLoopGoalProofTest. */
        val ui = object : Ui() {
            override fun screenText(): String =
                if (tapped) "[0] Text \"الكاميرا\"" else "[0] Button \"الرئيسية\""
        }
        val r = loop(m, ui).run("افتح الكاميرا") { }
        assertEquals("خلصت: فتحت الكاميرا", r)
    }
}
