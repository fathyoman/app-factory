package com.builder.htmlapp.nativeui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * الكاميرا: إذنها لوحدها، بتكتب في ملف بتاعنا، والقراية على خيط تاني.
 *
 * العيوب اللي بيمنعها: الكاميرا بتكتب في مكتبة الصور فالصورة بتضيع علينا؛ القراية على خيط
 * الواجهة فالشاشة بتتجمّد؛ وإذن الكاميرا بيروح لنفس فرع إذن المايك.
 */
class ChatCameraWiringTest {

    private fun repoRoot(): File {
        var d: File? = File(System.getProperty("nova.root") ?: System.getProperty("user.dir")).absoluteFile
        while (d != null) {
            if (File(d, "app/src/main/AndroidManifest.xml").isFile && File(d, "settings.gradle").isFile) return d
            d = d.parentFile
        }
        throw AssertionError("repository root not found")
    }

    private fun read(rel: String): String = File(repoRoot(), rel).readText()

    private val chat = "app/src/main/java/com/builder/htmlapp/nativeui/ChatScreen.kt"

    @Test
    fun thePhotoComesBackToUsNotToTheGallery() {
        val src = read(chat)
        assertTrue(src.contains("FileProvider.getUriForFile(act, act.packageName + \".diag\", file)"))
        assertTrue(src.contains("putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri)"))
        assertTrue("وبترجع بالنتيجة", src.contains("act.startActivityForResult(i, REQ_CAMERA)"))
    }

    @Test
    fun theCameraPermissionHasItsOwnBranch() {
        val src = read(chat)
        assertTrue(src.contains("requestPermissions(arrayOf(android.Manifest.permission.CAMERA), REQ_CAM_PERM)"))
        assertTrue(src.contains("if (requestCode == REQ_CAM_PERM)"))
        assertTrue("وإذن المايك لسه لوحده", src.contains("if (requestCode == MIC_PERMISSION)"))
        assertTrue("فرع واحد للاتنين، مش اتنين", src.split("override fun onPermissionResult").size == 2)
    }

    @Test
    fun theReadingHappensOffTheUiThread() {
        val src = read(chat)
        val body = src.substringAfter("private fun readPhoto(").substringBefore("/* ---------- الزراير الزيادة")
        assertTrue("القراية في Thread", body.contains("Thread {"))
        assertTrue("والنتيجة بترجع للواجهة", body.contains("act.runOnUiThread"))
        assertTrue(body.contains("com.builder.htmlapp.ocr.NanoOcr(act.applicationContext)"))
    }

    @Test
    fun aReaderThatIsNotReadySaysWhy() {
        val src = read(chat)
        assertTrue(src.contains("why = ocr.why()"))
        assertTrue(src.contains("ChatExtras.cameraNoOcr(why)"))
        assertFalse("مفيش نص بيتحط لو ما اتقراش", src.contains("attachedText = why"))
    }

    @Test
    fun theButtonIsLiteralForTheRegistry() {
        /* ٣٠: الزرار بقى أيقونة، والاسم الحرفي مكانه في وسيط iconBtn. */
        assertTrue(read(chat).contains("camBtn = iconBtn(R.drawable.ic_nv_camera, \"كاميرا\")"))
    }
}
