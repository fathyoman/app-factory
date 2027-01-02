package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * الشات بيستنى نتيجة نقل المهارات، مش بيعدّ ثواني ويخمّن.
 *
 * العيب اللي بيمنعه: ١٤٨٣ قال لفا «افتح الواجهة القديمة» بعد ٨ ثواني بالظبط — قبل ما النقل
 * يبقى له فرصة يخلص، وقبل ما حد يعرف إنه فشل أصلًا.
 */
class HandoffWaitTest {

    @Test
    fun whileTheImportIsRunningTheChatSaysNothing() {
        assertEquals(HandoffWait.Step.WAIT, HandoffWait.step(false, HandoffWait.Verdict.PENDING, 0))
        assertEquals(HandoffWait.Step.WAIT, HandoffWait.step(false, HandoffWait.Verdict.PENDING, 7_000))
    }

    @Test
    fun aLandedImportNeverShowsTheFallbackLine() {
        assertEquals(HandoffWait.Step.QUIET, HandoffWait.step(true, HandoffWait.Verdict.PENDING, 1_000))
        assertEquals(HandoffWait.Step.QUIET, HandoffWait.step(true, HandoffWait.Verdict.DONE, 30_000))
        assertEquals(HandoffWait.Step.QUIET, HandoffWait.step(false, HandoffWait.Verdict.DONE, 1_000))
    }

    @Test
    fun aFailedImportSaysSoRightAway() {
        assertEquals(HandoffWait.Step.SHOW, HandoffWait.step(false, HandoffWait.Verdict.FAILED, 500))
    }

    @Test
    fun aStuckImportGetsOneLastChanceThenTheLine() {
        assertEquals(HandoffWait.Step.WAIT, HandoffWait.step(false, HandoffWait.Verdict.PENDING, HandoffWait.MAX_MS - 1))
        assertEquals(HandoffWait.Step.SHOW, HandoffWait.step(false, HandoffWait.Verdict.PENDING, HandoffWait.MAX_MS))
    }
}
