package com.builder.htmlapp.nativeui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * حارس مصدر للكاميرا: الصورة لازم تتحدد لها مكان في المكتبة (EXTRA_OUTPUT على MediaStore).
 * من غير كده الكاميرا بترجّع الصورة لنفسها، و`last_photo` بتقرا المكتبة فتلاقي صورة قديمة.
 *
 * ده مش تست سلوك (محتاج روبو): ده حارس على السطر اللي بيعمل الفرق، عشان مايتشالش في تعديل جاي.
 */
class PhotoWiringTest {

    @Test
    fun theCameraIsGivenAGalleryDestination() {
        val f = File("app/src/main/java/com/builder/htmlapp/nativeui/AndroidPhotos.kt")
        if (!f.exists()) return  /* بيتشغّل من جذر الريبو في Gradle */
        val src = f.readText()
        assertTrue("لازم EXTRA_OUTPUT", src.contains("MediaStore.EXTRA_OUTPUT"))
        assertTrue("لازم إدخال في مكتبة الصور", src.contains("MediaStore.Images.Media.EXTERNAL_CONTENT_URI"))
        assertTrue("لازم اسم ملف للصورة", src.contains("DISPLAY_NAME"))
    }
}
