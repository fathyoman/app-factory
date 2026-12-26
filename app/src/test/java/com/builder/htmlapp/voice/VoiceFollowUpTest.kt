package com.builder.htmlapp.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * تصحيح الكلام: «لأ مش ده» مش أمر جديد، و«قصدي كذا» هو الأمر الصح.
 *
 * الوسيط التاني معناه «فيه أمر اتنفّذ في آخر [VoiceFollowUp.WINDOW_MS]»، مش «حصل قبل كده في أي
 * وقت» — عشان «لأ» بعد ربع ساعة ما تتفسّرش على إنها تصحيح لأمر قديم.
 */
class VoiceFollowUpTest {

    @Test
    fun aFreshSentenceStaysFresh() {
        val a = VoiceFollowUp.read("اتصل بماما", recentAction = true)
        assertTrue(a is VoiceFollowUp.Action.Fresh)
    }

    @Test
    fun withoutARecentActionNothingIsACorrection() {
        val a = VoiceFollowUp.read("قصدي النور", recentAction = false)
        assertTrue("a correction needs a recent action to correct", a is VoiceFollowUp.Action.Fresh)
    }

    @Test
    fun wrongIsAQuestionNotAnAction() {
        for (t in listOf("لأ مش ده", "مش كده", "غلط", "لأ مش دا")) {
            assertTrue("$t has to ask what was meant", VoiceFollowUp.read(t, true) is VoiceFollowUp.Action.AskWhat)
        }
    }

    @Test
    fun meantCarriesTheRealCommand() {
        val a = VoiceFollowUp.read("لأ قصدي اتصل ببابا", recentAction = true)
        assertTrue(a is VoiceFollowUp.Action.Corrected)
        assertEquals("اتصل ببابا", (a as VoiceFollowUp.Action.Corrected).text)
    }

    @Test
    fun meantWithNothingAfterItAsks() {
        assertTrue(VoiceFollowUp.read("قصدي", true) is VoiceFollowUp.Action.AskWhat)
    }

    @Test
    fun aLongSentenceThatHappensToSayWrongIsNotACorrection() {
        val long = "الكلام اللي فات ده كان غلط عشان الشبكة كانت واقعة وأنا كنت بره البيت"
        assertTrue(VoiceFollowUp.read(long, true) is VoiceFollowUp.Action.Fresh)
    }

    /* ٢٦ ديسمبر (مراجعة): «يعني» كلمة حشو في كل جملة مصرية، وكانت بتخلي أي جملة فيها تصحيح. */

    @Test
    fun theFillerWordMeansIsNotACorrection() {
        val a = VoiceFollowUp.read("يعني هنروح إمتى", recentAction = true)
        assertTrue("«يعني» is filler, not a correction", a is VoiceFollowUp.Action.Fresh)
    }

    @Test
    fun meantInTheMiddleIsStillACorrection() {
        val a = VoiceFollowUp.read("لأ اقصد نور الصالة", recentAction = true)
        assertTrue(a is VoiceFollowUp.Action.Corrected)
        assertEquals("نور الصالة", (a as VoiceFollowUp.Action.Corrected).text)
    }

    @Test
    fun theWindowIsShortEnoughToMeanJustNow() {
        assertTrue("a correction window of minutes would turn «لأ» into a stale correction",
            VoiceFollowUp.WINDOW_MS in 1..30_000)
    }
}
