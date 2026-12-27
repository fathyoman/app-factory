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
            downloading = false, legacyBytes = BrainModelPin.LEGACY_BYTES, legacyVerified = true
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
            legacyBytes = BrainModelPin.LEGACY_BYTES, legacyVerified = true
        )
        assertEquals(BrainModelState.READY, st.state)
    }

    @Test fun aDownloadInProgressIsShownAsProgressNotAsTheOldModel() {
        val st = BrainInstaller.inspect(
            configured = true, finalBytes = 0L, partialBytes = 500_000_000L, check = null,
            downloading = false, legacyBytes = BrainModelPin.LEGACY_BYTES, legacyVerified = true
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
            downloading = false, legacyBytes = BrainModelPin.LEGACY_BYTES, legacyVerified = false
        )
        assertNotEquals(BrainModelState.LEGACY, st.state)
        assertFalse("ما يتقالش «عندك القديم» على ملف مش متحقق: ${st.label}", st.label.contains("القديم"))
    }

    /* والفرق بين «موجود» و«بيشتغل» مكتوب في الكلام نفسه، ومحدش بيوعد بتشغيل مش مقاس. */
    @Test fun theOldModelLineSaysWhatIsProvenAndWhatIsNot() {
        val st = BrainInstaller.inspect(
            configured = true, finalBytes = 0L, partialBytes = 0L, check = null,
            downloading = false, legacyBytes = BrainModelPin.LEGACY_BYTES, legacyVerified = true
        )
        assertTrue(st.label.contains("صيغة"))
        assertTrue(st.label.contains("بصمة"))
        assertTrue(st.label.contains("مش متأكد إنه بيشتغل"))
        assertTrue("القديم ما بيتمسحش: ${st.label}", st.label.contains("مش بيتمسح"))
    }
}
