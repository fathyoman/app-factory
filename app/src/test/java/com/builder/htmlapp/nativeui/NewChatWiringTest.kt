package com.builder.htmlapp.nativeui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * «محادثة جديدة» كانت بتقول اتمسحت ومامسحتش.
 *
 * العيب: `reset()` مكانش بيرجّع نتيجة، وإعدادات الشات كانت بتكتب «المحادثة القديمة اتمسحت» بمجرد
 * ما تنادي — حتى لو الدور شغال (والمسح بيستنى) أو الذاكرة مش متاحة. التست ده بيثبّت إن الكلام
 * ماشي ورا نتيجة المسح.
 */
class NewChatWiringTest {

    private fun repoRoot(): File {
        var d: File? = File(System.getProperty("nova.root") ?: System.getProperty("user.dir")).absoluteFile
        while (d != null) {
            if (File(d, "app/src/main/AndroidManifest.xml").isFile && File(d, "settings.gradle").isFile) return d
            d = d.parentFile
        }
        throw AssertionError("repository root not found")
    }

    private fun read(rel: String): String = File(repoRoot(), rel).readText()

    private val dir = "app/src/main/java/com/builder/htmlapp/nativeui/"

    @Test
    fun resetReportsWhetherTheMemoryWasActuallyCleared() {
        val chat = read(dir + "ChatScreen.kt")
        assertTrue("reset لازم ترجّع نتيجة", chat.contains("fun reset(): Boolean"))
        val body = chat.substringAfter("fun reset(): Boolean").substringBefore("/* ---------- الشكل")
        assertTrue("المسح لازم يكون جوه try مع نتيجة", body.contains("store1.clear(CONV); true"))
        assertFalse("مفيش «اتمسحت» من غير نتيجة", body.contains("try { store?.clear(CONV) } catch (_: Throwable) {}"))
    }

    @Test
    fun theSettingsButtonSaysWhatHappenedNotWhatItMeant() {
        val settings = read(dir + "SettingsScreen.kt")
        assertTrue("الإعدادات بتقرا نتيجة المسح", settings.contains("val cleared = host.newChat()"))
        assertFalse("ومابتقولش اتمسحت لوحدها", settings.contains("note(\"المحادثة القديمة اتمسحت.\")"))
        val shell = read(dir + "NativeShellActivity.kt")
        assertTrue("والشل بيرجّع النتيجة", shell.contains("override fun newChat(): Boolean"))
    }
}
