package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BrainInstallTest {

    @Test
    fun thePinIsTheFileTheBrainActuallyLoads() {
        assertEquals(LocalBrain.MODEL_NAME, BrainModelPin.FILE)
        assertEquals(ModelFileCheck.KNOWN_MODEL_BYTES, BrainModelPin.BYTES)
        assertTrue(BrainModelPin.url().contains(BrainModelPin.REVISION))
        assertTrue(BrainModelPin.url().startsWith("https://huggingface.co/"))
    }

    @Test
    fun readyNeedsBothTheCheckAndTheExactSize() {
        val ok = ModelFileCheck.Result(true, "", BrainModelPin.BYTES)
        assertTrue(BrainInstaller.inspect(true, BrainModelPin.BYTES, 0, ok, false).ready)
        // right header, wrong size: still not ready
        val short = BrainInstaller.inspect(true, BrainModelPin.BYTES - 1, 0, ok, false)
        assertFalse(short.ready)
        assertEquals(BrainModelState.FAILED, short.state)
        // right size, failed check: not ready either
        val bad = BrainInstaller.inspect(true, BrainModelPin.BYTES, 0, ModelFileCheck.Result(false, "bad header"), false)
        assertEquals(BrainModelState.FAILED, bad.state)
        assertTrue(bad.reason.contains("bad header"))
    }

    @Test
    fun statesCoverTheWholeStory() {
        assertEquals(BrainModelState.NOT_CONFIGURED, BrainInstaller.inspect(false, 0, 0, null, false).state)
        assertEquals(BrainModelState.ABSENT, BrainInstaller.inspect(true, 0, 0, null, false).state)
        assertEquals(BrainModelState.DOWNLOADING, BrainInstaller.inspect(true, 0, 1000, null, true).state)
        assertEquals(BrainModelState.PARTIAL, BrainInstaller.inspect(true, 0, 1000, null, false).state)
        val failed = BrainInstaller.inspect(true, 0, 0, null, false, "التوكن مرفوض")
        assertEquals(BrainModelState.FAILED, failed.state)
        assertTrue(failed.label.contains("التوكن مرفوض"))
    }

    @Test
    fun percentAndResumeFollowTheBytes() {
        val half = BrainInstaller.inspect(true, 0, BrainModelPin.BYTES / 2, null, false)
        assertEquals(50, half.percent)
        assertTrue(half.canResume)
        assertFalse(BrainInstaller.inspect(true, 0, 10, null, false).canResume)
        assertEquals(100, BrainInstaller.inspect(true, BrainModelPin.BYTES, 0, ModelFileCheck.Result(true, "", 0L), false).percent)
    }

    @Test
    fun aTruncatedFileFailsTheRealCheck() {
        val f = File.createTempFile("brain", ".litertlm")
        try {
            f.writeBytes(ByteArray(1024))
            val r = ModelFileCheck.check(f)
            assertFalse(r.ok)
            assertTrue(r.reason.contains("too small"))
        } finally {
            f.delete()
        }
    }

    @Test
    fun aWrongHeaderFailsAtTheRightSize() {
        val f = File.createTempFile("brain", ".litertlm")
        try {
            val bytes = ByteArray((50L * 1024 * 1024).toInt())
            "NOTLITERTLM".toByteArray().copyInto(bytes)
            f.writeBytes(bytes)
            val r = ModelFileCheck.check(f)
            assertFalse(r.ok)
            assertTrue(r.reason.contains("bad header"))
        } finally {
            f.delete()
        }
    }

    /* العيب (٢٧ ديسمبر): isLegacy كان مستدعى من التست بس. صاحب موديل قديم صالح كان بيتقال له
       «الملف مش موجود» ويتطلب منه ٢.٣٩ جيجا تاني والـ٩٣١ ميجا بتاعته قاعدة على الجهاز. */
    @Test fun aValidOldModelIsRecognisedNotReportedMissing() {
        val st = BrainInstaller.inspect(
            configured = true, finalBytes = 0L, partialBytes = 0L, check = null,
            downloading = false, legacyBytes = BrainModelPin.LEGACY_BYTES, legacyVerified = true, legacyIdentity = LegacyIdentity.KNOWN
        )
        assertEquals(BrainModelState.LEGACY, st.state)
        assertFalse(st.ready)
        assertTrue("الرد لازم يقول القديم: ${st.label}", st.label.contains("القديم"))
        assertTrue("ولازم رقم القديم: ${st.label}", st.label.contains("931"))
        assertTrue("ولازم اللي الجديد محتاجه: ${st.label}", st.label.contains("2276"))
    }

    @Test fun thePinnedModelReadyStillWinsOverTheOldOne() {
        val st = BrainInstaller.inspect(
            configured = true, finalBytes = BrainModelPin.BYTES, partialBytes = 0L,
            check = ModelFileCheck.Result(true, ""), downloading = false,
            legacyBytes = BrainModelPin.LEGACY_BYTES, legacyVerified = true, legacyIdentity = LegacyIdentity.KNOWN
        )
        assertEquals(BrainModelState.READY, st.state)
    }

    @Test fun aDownloadInProgressIsShownAsProgressNotAsTheOldModel() {
        val st = BrainInstaller.inspect(
            configured = true, finalBytes = 0L, partialBytes = 500_000_000L, check = null,
            downloading = false, legacyBytes = BrainModelPin.LEGACY_BYTES, legacyVerified = true, legacyIdentity = LegacyIdentity.KNOWN
        )
        assertEquals(BrainModelState.PARTIAL, st.state)
    }

    @Test fun nothingOnDiskIsStillAbsent() {
        val st = BrainInstaller.inspect(true, 0L, 0L, null, false, legacyBytes = 0L)
        assertEquals(BrainModelState.ABSENT, st.state)
    }

    @Test fun theOldModelIsIdentifiedByBothNameAndSize() {
        assertTrue(BrainModelPin.isLegacy(BrainModelPin.LEGACY_BYTES, BrainModelPin.LEGACY_FILE))
        assertFalse(BrainModelPin.isLegacy(BrainModelPin.LEGACY_BYTES, "other.litertlm"))
        assertFalse(BrainModelPin.isLegacy(123L, BrainModelPin.LEGACY_FILE))
    }

    /* سلمى: الاسم والحجم ممكن يطابقوا ملف غلط. الفحص الحقيقي صيغة + بصمة، والدليل على كده إن
       ملف بنفس الاسم والحجم بس فحصه فشل ما بيبقاش «عندك القديم». */
    @Test fun aFileWithTheRightNameAndSizeButAFailedCheckIsNotTheOldModel() {
        val st = BrainInstaller.inspect(
            configured = true, finalBytes = 0L, partialBytes = 0L, check = null,
            downloading = false, legacyBytes = BrainModelPin.LEGACY_BYTES, legacyVerified = false, legacyIdentity = LegacyIdentity.NONE
        )
        assertNotEquals(BrainModelState.LEGACY, st.state)
        assertFalse("ما يتقالش «عندك القديم» على ملف مش متحقق: ${st.label}", st.label.contains("القديم"))
    }

    /* والفرق بين «موجود» و«بيشتغل» مكتوب في الكلام نفسه، ومحدش بيوعد بتشغيل مش مقاس. */
    @Test fun theOldModelLineSaysWhatIsProvenAndWhatIsNot() {
        val st = BrainInstaller.inspect(
            configured = true, finalBytes = 0L, partialBytes = 0L, check = null,
            downloading = false, legacyBytes = BrainModelPin.LEGACY_BYTES, legacyVerified = true, legacyIdentity = LegacyIdentity.KNOWN
        )
        /* المقاس إيه بالظبط: بصمة كاملة مطابقة — مش «صيغة سليمة». اللي بيتقال هو اللي اتحقق. */
        assertTrue("الكلام لازم يقول إن اللي اتحقق بصمة: ${st.label}", st.label.contains("بصمة"))
        assertTrue("ولازم يقول إنها مطابقة: ${st.label}", st.label.contains("مطابقة"))
        assertTrue("الكلام لازم يقول إنه مش ضمان: ${st.label}", st.label.contains("مش ضمان إنه بيشتغل"))
        assertTrue("القديم ما بيتمسحش: ${st.label}", st.label.contains("مش بيتمسح"))
    }

    /* تلات حالات مش اتنين (سلمى): معروف / مش معروف / فشل متحقق — والملف بيفضل في التلاتة. */
    private fun legacyState(id: LegacyIdentity) = BrainInstaller.inspect(
        configured = true, finalBytes = 0L, partialBytes = 0L, check = null, downloading = false,
        legacyBytes = BrainModelPin.LEGACY_BYTES, legacyVerified = id == LegacyIdentity.KNOWN, legacyIdentity = id
    )

    @Test fun aKnownLegacyFileIsSaidToBeKnownNotToWork() {
        val st = legacyState(LegacyIdentity.KNOWN)
        assertEquals(BrainModelState.LEGACY, st.state)
        assertTrue(st.label.contains("معروف"))
        assertTrue("مش ضمان إنه بيشتغل: ${st.label}", st.label.contains("مش ضمان إنه بيشتغل"))
    }

    @Test fun anUnrecognisedHashIsUnknownNotCorrupt() {
        val st = legacyState(LegacyIdentity.UNKNOWN)
        assertEquals(BrainModelState.LEGACY, st.state)
        assertTrue(st.label.contains("مش معروف"))
        assertTrue("لازم يقول مش تالف: ${st.label}", st.label.contains("مش تالف"))
    }

    @Test fun aFailedCheckIsAVerifiedFailureAndNothingDownloadsItself() {
        val st = legacyState(LegacyIdentity.FAILED)
        assertEquals(BrainModelState.LEGACY, st.state)
        assertTrue(st.label.contains("فشل فحصه"))
        assertTrue(st.label.contains("مفيش تنزيل تلقائي"))
    }

    @Test fun theFileIsKeptInAllThreeStates() {
        for (id in listOf(LegacyIdentity.KNOWN, LegacyIdentity.UNKNOWN, LegacyIdentity.FAILED)) {
            assertTrue("$id: الملف لازم يفضل", legacyState(id).label.contains("مش بيتمسح"))
        }
    }
    @Test
    fun anOldOfflineRefusalDoesNotKeepAnOnlineMissingModelInFailedState() {
        val refusal = "«تنزيل الموديل» محتاج نت. الوضع بدون نت شغال."
        assertEquals("", BrainInstallError.current(refusal, offline = false, offlineRefusal = refusal))
        assertEquals(refusal, BrainInstallError.current(refusal, offline = true, offlineRefusal = refusal))
        assertEquals("فشل التحقق من البصمة", BrainInstallError.current("فشل التحقق من البصمة", offline = false, offlineRefusal = refusal))
    }

}
