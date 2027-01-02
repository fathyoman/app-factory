package com.builder.htmlapp.nativeui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * الشل هو الافتراضي، والصفحة لسه وراه.
 *
 * العيوب اللي بيمنعها: المفتاح يرجع مقفول فيبقى فا بيفتح الصفحة وهو فاكر إن الشاشات بقت كوتلن؛
 * أو يتفتح وبيروح للصفحة بالغلط فيبقى السويتش بيكدب.
 */
class NativeUiDefaultTest {

    private fun repoRoot(): File {
        var d: File? = File(System.getProperty("nova.root") ?: System.getProperty("user.dir")).absoluteFile
        while (d != null) {
            if (File(d, "app/src/main/AndroidManifest.xml").isFile && File(d, "settings.gradle").isFile) return d
            d = d.parentFile
        }
        throw AssertionError("repository root not found")
    }

    private fun read(rel: String): String = File(repoRoot(), rel).readText()

    private val flag = "app/src/main/java/com/builder/htmlapp/nativeui/NativeUiFlag.kt"
    private val main = "app/src/main/java/com/builder/htmlapp/MainActivity.java"
    private val shell = "app/src/main/java/com/builder/htmlapp/nativeui/NativeShellActivity.kt"

    @Test
    fun theShellIsWhatOpensByDefault() {
        val src = read(flag)
        assertTrue(
            "الافتراضي لازم يكون مفتوح",
            src.contains("getBoolean(KEY_CHAT, true)")
        )
    }

    @Test
    fun turningItOffStillGivesHimTheOldPage() {
        val src = read(main)
        assertTrue("المسار بيقرا المفتاح", src.contains("com.builder.htmlapp.nativeui.NativeUiFlag.chatEnabled(this)"))
        assertTrue("force_web بيرجّع للصفحة من غير ما يغيّر المفتاح", src.contains("getBooleanExtra(\"force_web\", false)"))
        val sh = read(shell)
        assertTrue("وزرار الواجهة القديمة في الشل بيستخدمه", sh.contains("putExtra(\"force_web\", true)"))
    }

    @Test
    fun theSwitchStillExistsInSettings() {
        val src = read("app/src/main/java/com/builder/htmlapp/nativeui/SettingsScreen.kt")
        assertTrue(src.contains("NativeUiFlag.setChatEnabled(act, !asDefault)"))
    }
}
