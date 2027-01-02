package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الخيط اللي علّق: بيتوقّف وبيتفتح مكانه واحد جديد، والقفل ما بيتفكّش ويسيب الطابور.
 *
 * العيوب اللي بيمنعها: مهلة بتتكلم بس والمحرك بيكمّل؛ قفل بيتفكّ بعد ٥ ثواني فالسؤال الجديد
 * يصطف ورا التوليد المعلّق ويستنى مهلة تانية؛ ونتيجة جيل قديم بتمسح حالة جيل جديد.
 */
class BrainRunnerTest {

    private class Fake {
        val timers = ArrayList<Pair<Long, () -> Unit>>()
        var cancels = 0
        var retires = 0

        fun runner() = BrainRunner(
            schedule = { ms, action -> timers.add(ms to action); Unit },
            cancelEngine = { cancels++ },
            retireWorker = { retires++ },
            watchdogMs = 95_000L,
            graceMs = 5_000L,
        )

        /** بينفّذ المؤقّت اللي اتجدول لآخر مرة (بترتيب الإضافة). */
        fun runNext(): Boolean {
            val t = timers.firstOrNull() ?: return false
            timers.removeAt(0)
            t.second()
            return true
        }
    }

    @Test
    fun oneAnswerAtATime() {
        val f = Fake()
        val r = f.runner()
        assertTrue(r.begin {})
        assertFalse("التاني بيترفض مش يصطف", r.begin {})
    }

    @Test
    fun theWatchdogCancelsThenReports() {
        val f = Fake()
        val r = f.runner()
        var reported = 0
        r.begin { reported++ }
        f.runNext() // watchdog
        assertEquals("الإلغاء بيحصل", 1, f.cancels)
        assertEquals("وبعدين بيتبلّغ", 1, reported)
    }

    @Test
    fun aStuckWorkerIsRetiredInsteadOfTheFlagBeingReleased() {
        val f = Fake()
        val r = f.runner()
        r.begin {}
        f.runNext() // watchdog: cancel + report
        assertEquals("لسه مشغول لحد المهلة القصيرة", true, r.inFlight)
        f.runNext() // grace
        assertEquals("الخيط اتوقّف", 1, f.retires)
        assertFalse("والقفل اتفكّ بعد ما بقى فيه خيط جديد", r.inFlight)
        assertTrue("والجيل اتغيّر", r.generation >= 2)
    }

    @Test
    fun aWorkerThatReturnsInTimeIsNotRetired() {
        val f = Fake()
        val r = f.runner()
        r.begin {}
        val gen = r.generation
        r.finish(gen)
        assertFalse(r.inFlight)
        f.runNext() // watchdog fires anyway
        f.runNext() // grace
        assertEquals("مفيش خيط اتوقّف", 0, f.retires)
    }

    @Test
    fun anOldGenerationCannotClearTheNewOne() {
        val f = Fake()
        val r = f.runner()
        r.begin {}
        val old = r.generation
        f.runNext() // watchdog
        f.runNext() // grace: retire, generation++
        assertTrue(r.begin {})
        r.finish(old)
        assertTrue("نتيجة الجيل القديم مالهاش أثر", r.inFlight)
    }
}
