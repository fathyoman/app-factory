package com.builder.htmlapp.engine

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * النماذج: الحجم والبصمة هما الدليل، واللوحة بتقول الحقيقة.
 *
 * العيب اللي الملف ده بيقفله: اللوحة كانت بتقول «الموديلات على الجهاز» والملفات مش موجودة أصلًا،
 * فمسار القراءة كان مستحيل يشتغل من غير ما حد ياخد باله.
 */
class OcrModelsTest {

    private val dir: File = File(System.getProperty("java.io.tmpdir"), "ocr-models-" + System.nanoTime())

    @After
    fun clean() {
        dir.deleteRecursively()
    }

    /** بيكتب ملف بالمحتوى ده في المكان اللي OcrEngine بيدوّر فيه. */
    private fun put(lang: String, bytes: ByteArray): File {
        val f = OcrModels.file(dir, lang)
        f.parentFile.mkdirs()
        f.writeBytes(bytes)
        return f
    }

    @Test
    fun aMissingModelIsReportedAsMissingAndNothingIsReady() {
        assertTrue(OcrModels.missing(dir).map { it.lang }.containsAll(listOf("ara", "eng")))
        assertTrue(!OcrModels.isReady(dir))
        val text = OcrModels.describe(dir)
        assertTrue(text, text.contains("مش جاهز"))
        assertTrue(text, text.contains("مش موجود"))
        assertTrue("مايقولش إنها على الجهاز: " + text, !text.contains("مثبتين"))
    }

    @Test
    fun aFileWithTheWrongSizeIsNotVerified() {
        val pin = OcrModels.PINS.first { it.lang == "ara" }
        put("ara", ByteArray(10) { 7 })
        val st = OcrModels.state(dir, pin)
        assertTrue("الملف موجود", st.present)
        assertTrue("بس مش متحقق منه", !st.verified)
        assertTrue(OcrModels.describe(dir).contains("تالف أو ناقص"))
    }

    @Test
    fun theRightSizeWithTheWrongBytesIsNotVerified() {
        val pin = OcrModels.PINS.first { it.lang == "eng" }
        put("eng", ByteArray(pin.size.toInt()) { 0 })
        val st = OcrModels.state(dir, pin)
        assertEquals(pin.size, st.bytes)
        assertTrue("الحجم لوحده مش دليل", !st.verified)
    }

    @Test
    fun aModelThatMatchesBothPinsIsTheOnlyThingThatCountsAsReady() {
        /* بنبني ملفات بحجم وبصمة مثبتين في التست، عشان التست يبقى حتمي ومن غير شبكة. */
        for (pin in OcrModels.PINS) {
            val bytes = ByteArray(pin.size.toInt()) { (it % 251).toByte() }
            val f = put(pin.lang, bytes)
            val real = OcrModels.sha256(f)
            val testPin = pin.copy(sha256 = real)
            val st = OcrModels.state(dir, testPin)
            assertTrue("لازم يتحقق: " + st, st.verified)
        }
    }

    @Test
    fun thePinsAreTheOnesTheRepoRecorded() {
        val ara = OcrModels.PINS.first { it.lang == "ara" }
        val eng = OcrModels.PINS.first { it.lang == "eng" }
        assertEquals(1_432_056L, ara.size)
        assertEquals("e3206d3dc87fd50c24a0fb9f01838615911d25168f4e64415244b67d2bb3e729", ara.sha256)
        assertEquals(4_113_088L, eng.size)
        assertEquals("7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2", eng.sha256)
        assertEquals(
            "https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/87416418657359cb625c412a48b6e1d6d41c29bd/ara.traineddata",
            ara.url
        )
    }

    @Test
    fun theFilesSitWhereTheEngineLooksForThem() {
        /* نفس المسار اللي OcrEngine.isReady() بيدوّر فيه: <dataDir>/tessdata/<lang>.traineddata. */
        assertEquals(File(dir, "tessdata/ara.traineddata"), OcrModels.file(dir, "ara"))
        assertEquals(File(dir, "tessdata/eng.traineddata"), OcrModels.file(dir, "eng"))
    }
}
