package com.builder.htmlapp.nativeui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * المرفق والمذاكرة: الملف بيدخل الرسالة، والنتيجة بترجع للشاشة، والمش نص بيتقال.
 *
 * العيوب اللي بيمنعها: ملف بيتقرا وبيتنسى (فالنموذج مايشوفهوش)؛ نتيجة النشاط بتروح للActivity
 * ومحدش بياخدها؛ وملف مش نص بيتبعت فاضي فيبان كأن النموذج مردّش.
 */
class ChatAttachWiringTest {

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
    private val shell = "app/src/main/java/com/builder/htmlapp/nativeui/NativeShellActivity.kt"

    @Test
    fun theShellHandsActivityResultsToTheShownScreen() {
        val src = read(shell)
        assertTrue(src.contains("override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?)"))
        assertTrue(src.contains("current?.onActivityResult(requestCode, resultCode, data)"))
        assertTrue("والواجهة بتعرف تستقبلها", src.contains("fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?): Boolean = false"))
    }

    @Test
    fun theAttachmentIsPartOfTheMessageThatIsSent() {
        val src = read(chat)
        assertTrue("بتتقرا من الجهاز", src.contains("android.content.Intent.ACTION_OPEN_DOCUMENT"))
        assertTrue("وبتتحط في الرسالة", src.contains("val raw = withAttachment(typed)"))
        assertTrue("والرسالة هي اللي بتتحفظ في الجلسة", src.contains("session.addUser(raw)"))
        assertTrue("وبسقف", src.contains("const val ATTACH_MAX = 20000"))
    }

    @Test
    fun aFileThatIsNotTextIsNotSentAsAnEmptyMessage() {
        val src = read(chat)
        assertTrue(src.contains("if (text.isBlank())"))
        assertTrue(src.contains("ChatExtras.attachNotText(name)"))
        assertFalse("مفيش مرفق فاضي بيتحفظ", src.contains("attachedText = text\n        refreshExtras()\n        return true"))
    }

    @Test
    fun studyModeKeepsTheReferenceUntilItIsTurnedOff() {
        val src = read(chat)
        assertTrue(src.contains("if (!studyMode) clearAttachment()"))
        assertTrue(src.contains("ChatExtras.attachRef(studyMode)"))
    }

    @Test
    fun theNewButtonsAreLiteralForTheRegistry() {
        /* ٣٠: الزراير بقت أيقونات مش نص، والاسم بيتقال في contentDescription — والمانيفست
           والسجل بيلاقوا الاسم من الوسيط الحرفي، فالشرط هو نفسه: نص مكتوب مش محسوب. */
        val src = read(chat)
        assertTrue(src.contains("attachBtn = iconBtn(R.drawable.ic_nv_attach, \"إرفاق ملف\")"))
        assertTrue(src.contains("studyBtn = iconBtn(R.drawable.ic_nv_study, \"وضع المذاكرة\")"))
    }
}
