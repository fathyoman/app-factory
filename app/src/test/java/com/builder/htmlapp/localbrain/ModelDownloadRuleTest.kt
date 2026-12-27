package com.builder.htmlapp.localbrain

import org.junit.Assert.*
import org.junit.Test

/**
 * The download used to live in a thread inside the Activity, so it died with the screen. These are
 * the cases the foreground service decides on: keep going, resume from the bytes already on disk,
 * or wait for the network. Each one is a state a phone actually reaches.
 */
class ModelDownloadRuleTest {

    private val expected = 2_000_000_000L

    @Test fun aPartialFileOnDiskIsResumedNotRestarted() {
        assertTrue(ModelDownloadRule.shouldStart(700_000_000L, expected, false, true, BrainPins.RAM_FITS))
        assertEquals(700_000_000L, ModelDownloadRule.startFrom(700_000_000L))
    }

    @Test fun nothingToDoWhenTheFileIsAlreadyComplete() {
        assertFalse(ModelDownloadRule.shouldStart(expected, expected, false, true, BrainPins.RAM_FITS))
        assertFalse(ModelDownloadRule.shouldStart(expected + 1, expected, false, true, BrainPins.RAM_FITS))
    }

    @Test fun aFreshDownloadStartsFromZero() {
        assertTrue(ModelDownloadRule.shouldStart(0L, expected, false, true, BrainPins.RAM_FITS))
        assertEquals(0L, ModelDownloadRule.startFrom(0L))
    }

    @Test fun noSecondWorkerWhileOneIsRunning() {
        assertFalse(ModelDownloadRule.shouldStart(100L, expected, true, true, BrainPins.RAM_FITS))
    }

    @Test fun offlineWaitsInsteadOfFailing() {
        assertFalse(ModelDownloadRule.shouldStart(100L, expected, false, false, BrainPins.RAM_FITS))
    }

    @Test fun anUnknownExpectedSizeIsNotADownload() {
        assertFalse(ModelDownloadRule.shouldStart(0L, 0L, false, true, BrainPins.RAM_FITS))
    }

    /* المواصفة (٢٧ ديسمبر، سلمى): التأكيد مربوط بالتنزيل، مش فلاج عام. */
    private val a = RamConfirm.Request("model-A", "start", 2_000_000_000L, 0L)
    private val b = RamConfirm.Request("model-B", "start", 2_000_000_000L, 0L)

    @Test fun aConfirmationForOneModelNeverCoversAnother() {
        val stored = RamConfirm.remember(a)
        assertTrue(RamConfirm.decide(a, stored, userTap = true).allowed)
        assertFalse(RamConfirm.decide(b, stored, userTap = true).allowed)
    }

    /* البوابة (٢٧ ديسمبر): النظام بيرجّع الخدمة بـSTART_STICKY والـintent بيبقى null، فالدوسة
       false — وdecide كانت بترفض قبل ما توصل لفرع الاستكمال. تنزيل مؤكَّد وصحيح كان بيتقفل للأبد. */
    @Test fun aConfirmedDownloadSurvivesARestartWithNoIntent() {
        val call = ModelDownloadRule.serviceStart(
            intentTap = false,
            partBytes = 700_000_000L,
            expectedBytes = 2_000_000_000L,
            stored = RamConfirm.remember(a),
            modelId = "model-A",
            ramVerdict = BrainPins.RAM_SHORT
        )
        assertTrue("تنزيل مؤكَّد لازم يكمّل بعد إعادة التشغيل", call.go)
        assertEquals("والتأكيد يفضل مربوط بنفس التنزيل", "model-A|resume|2000000000|700000000", call.store)
    }

    @Test fun aConfirmedDownloadSurvivesTheNetworkComingBack() {
        val call = ModelDownloadRule.serviceStart(
            intentTap = false,
            partBytes = 500_000_000L,
            expectedBytes = 2_000_000_000L,
            stored = RamConfirm.remember(a),
            modelId = "model-A",
            ramVerdict = BrainPins.RAM_SHORT
        )
        assertTrue("رجوع الشبكة بيكمّل نفس التنزيل المؤكَّد", call.go)
    }

    @Test fun aRestartNeverAuthorisesANewRequestOrAnotherModel() {
        val stored = RamConfirm.remember(a)
        val fresh = ModelDownloadRule.serviceStart(false, 0L, 2_000_000_000L, "", "model-A", BrainPins.RAM_SHORT)
        assertFalse("من غير تأكيد مخزّن، إعادة التشغيل ما تأذنش لطلب جديد", fresh.go)
        assertNull("وما بتخزّنش حاجة", fresh.store)
        val other = ModelDownloadRule.serviceStart(false, 700_000_000L, 2_000_000_000L, stored, "model-B", BrainPins.RAM_SHORT)
        assertFalse("وموديل تاني ما بيعدّيش بتأكيد غيره", other.go)
        val bigger = ModelDownloadRule.serviceStart(false, 0L, 4_000_000_000L, stored, "model-A", BrainPins.RAM_SHORT)
        assertFalse("ونفس الموديل بحجم مختلف = طلب جديد", bigger.go)
    }

    /* البوابة: الخدمة كانت بتعلّم «المستخدم أكّد» وهي اللي وقفت نفسها — عدّاد محاولات مش موافقة. */
    @Test fun theServiceCannotConjureConsentOnItsOwn() {
        val auto = RamConfirm.decide(a, "", userTap = false)
        assertFalse("مسار تلقائي من غير تأكيد ما يبدأش", auto.allowed)
        assertNull("وما بيكتبش تأكيد", auto.store)
    }

    @Test fun aDirectServiceCallWithNoConfirmationDoesNotStart() {
        assertFalse("نداء مباشر للخدمة من غير تأكيد ما يبدأش", RamConfirm.decide(a, "", userTap = true).allowed)
    }

    @Test fun aResumeRevalidatesTheOriginalRequestInsteadOfAssumingIt() {
        val stored = RamConfirm.remember(a)
        val resume = RamConfirm.Request("model-A", "resume", 2_000_000_000L, 700_000_000L)
        val d = RamConfirm.decide(resume, stored, userTap = true)
        assertTrue(d.allowed)
        assertEquals("الاستكمال بيحمل تأكيده", resume.key(), d.store)
        val other = RamConfirm.Request("model-B", "resume", 2_000_000_000L, 700_000_000L)
        assertFalse("استكمال موديل تاني ممنوع", RamConfirm.decide(other, stored, userTap = true).allowed)
    }

    @Test fun theFirstUserTapExplainsAndTheSecondConfirms() {
        val first = RamConfirm.decide(a, "", userTap = true)
        assertFalse(first.allowed)
        assertEquals("الدوسة الأولى بتسجّل الطلب", a.key(), first.store)
        val second = RamConfirm.decide(a, first.store ?: "", userTap = true)
        assertTrue(second.allowed)
        assertEquals("والتأكيد بيفضل مربوط بالتنزيل عشان الاستكمال", a.key(), second.store)
    }

    @Test fun aStaleBooleanFromTheOldBuildIsNotAConfirmation() {
        assertFalse("«true» القديمة مش تأكيد", RamConfirm.decide(a, "true", userTap = false).allowed)
        assertFalse(RamConfirm.decide(a, "1", userTap = false).allowed)
    }

    /* الحكم في BrainPins، والقرار هنا: never بتمنع، short بتطلب تأكيد، unknown تحذير وسماح. */
    private fun allowsRam(v: String) = v != BrainPins.RAM_NEVER
    private fun needsRamConfirm(v: String) = v == BrainPins.RAM_SHORT
    private fun warnsRam(v: String) = v == BrainPins.RAM_SHORT || v == BrainPins.RAM_UNKNOWN
    private fun ramReason(v: String, need: Long, free: Long, total: Long): String {
        val mb = 1_048_576L
        return when (v) {
            BrainPins.RAM_NEVER -> "محتاج ${need / mb} ميجا والجهاز ${total / mb} ميجا — مش هينزّل. نزّل موديل أصغر"
            BrainPins.RAM_SHORT -> "المطلوبة ${need / mb} والمتاحة ${free / mb} — مش هيشتغل قبل ما الرام تفضى. نزّل تاني أو موديل أصغر"
            BrainPins.RAM_UNKNOWN -> "مش مقاس — جرّب وشوف"
            else -> ""
        }
    }
}
