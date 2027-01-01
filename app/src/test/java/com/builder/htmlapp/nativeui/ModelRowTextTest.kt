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
    fun fitSaysWhichOfTheFourItIs() {
        assertEquals("جاهز للتشغيل", ModelRowText.fit(ramFits = true, ready = true))
        assertEquals("نازل بس الرام مش مكفية", ModelRowText.fit(ramFits = false, ready = true))
        assertEquals("الرام تكفي", ModelRowText.fit(ramFits = true, ready = false))
        assertEquals("الرام مش مكفية", ModelRowText.fit(ramFits = false, ready = false))
    }

    @Test
    fun theHeadlineCarriesEverythingTheRowShows() {
        val h = ModelRowText.headline("خفيف", "397 ميجا", "1.2 جيجا", running = true, chosen = true, fitsRam = true, ready = true)
        assertTrue(h.contains("خفيف"))
        assertTrue(h.contains("397 ميجا"))
        assertTrue(h.contains("محتاج رام 1.2 جيجا"))
        assertTrue(h.contains("جاهز للتشغيل"))
        assertTrue(h.contains("شغال"))
        assertTrue(h.contains("مختار"))
    }

    @Test
    fun aReadyModelThatDoesNotFitIsNotCalledReady() {
        val h = ModelRowText.headline("قوي", "2.5 جيجا", "4 جيجا", running = false, chosen = false, fitsRam = false, ready = true)
        assertTrue(h.contains("نازل بس الرام مش مكفية"))
        assertTrue(!h.contains("جاهز للتشغيل"))
    }
}
