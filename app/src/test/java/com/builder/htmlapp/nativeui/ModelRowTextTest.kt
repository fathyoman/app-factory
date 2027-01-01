package com.builder.htmlapp.nativeui

import com.builder.htmlapp.localbrain.BrainModelState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** كلام صف الموديل: الحالة اللي بتظهر لفتحي، من غير أندرويد. */
class ModelRowTextTest {

    @Test
    fun readySaysReady() {
        assertEquals("جاهز", ModelRowText.state(BrainModelState.READY, 100, ""))
    }

    @Test
    fun downloadingCarriesThePercent() {
        assertEquals("بينزل 42٪", ModelRowText.state(BrainModelState.DOWNLOADING, 42, ""))
    }

    @Test
    fun percentIsClamped() {
        assertEquals("بينزل 100٪", ModelRowText.state(BrainModelState.DOWNLOADING, 140, ""))
        assertEquals("بينزل 0٪", ModelRowText.state(BrainModelState.DOWNLOADING, -3, ""))
    }

    @Test
    fun aFailureWithoutAReasonStillSaysSomething() {
        assertEquals("فشل التنزيل", ModelRowText.state(BrainModelState.FAILED, 0, ""))
    }

    @Test
    fun aFailureWithAReasonCarriesIt() {
        assertEquals("فشل: الشبكة قطعت", ModelRowText.state(BrainModelState.FAILED, 0, "الشبكة قطعت"))
    }

    @Test
    fun fitSaysWhichOfTheThreeItIs() {
        assertEquals("جاهز للتشغيل", ModelRowText.fit(needsRam = false, ready = true))
        assertEquals("الرام تكفي", ModelRowText.fit(needsRam = true, ready = false))
        assertEquals("الرام مش مكفية", ModelRowText.fit(needsRam = false, ready = false))
        assertTrue(ModelRowText.fit(needsRam = true, ready = false).contains("الرام"))
    }
}
