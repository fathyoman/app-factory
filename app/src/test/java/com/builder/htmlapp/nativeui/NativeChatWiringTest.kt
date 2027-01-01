package com.builder.htmlapp.nativeui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * التركيب مش المنطق: الشاشة الأصلية لازم تفضل ورا مفتاح مقفول، ومتسجّلة في المانيفست، ومحدش
 * بيوصلها من غير المفتاح. لو حد شال الشرط ده في يوم، التست بيقع قبل ما يوصل لفتحي.
 */
class NativeChatWiringTest {

    private fun repoRoot(): File {
        var d = File(System.getProperty("nova.root") ?: System.getProperty("user.dir")).absoluteFile
        while (d != null) {
            if (File(d, "app/src/main/AndroidManifest.xml").isFile && File(d, "settings.gradle").isFile) return d
            d = d.parentFile
        }
        throw AssertionError("repository root not found")
    }

    private fun read(rel: String): String = File(repoRoot(), rel).readText()

    @Test
    fun theNativeScreenSitsBehindAClosedFlag() {
        val main = read("app/src/main/java/com/builder/htmlapp/MainActivity.java")
        assertTrue(
            "MainActivity must check NativeUiFlag before it creates the WebView",
            main.contains("NativeUiFlag.chatEnabled(this)")
        )
        assertTrue(
            "the flag must open the one native shell, not a screen of its own",
            main.contains("com.builder.htmlapp.nativeui.NativeShellActivity.class")
        )
        val flag = read("app/src/main/java/com/builder/htmlapp/nativeui/NativeUiFlag.kt")
        assertTrue("the flag must default to off", flag.contains("getBoolean(KEY_CHAT, false)"))
    }

    @Test
    fun theShellIsDeclaredAndHostsTheScreens() {
        val manifest = read("app/src/main/AndroidManifest.xml")
        assertTrue(
            "NativeShellActivity must be declared in the manifest",
            manifest.contains("android:name=\".nativeui.NativeShellActivity\"")
        )
        val shell = read("app/src/main/java/com/builder/htmlapp/nativeui/NativeShellActivity.kt")
        assertTrue("the shell must host the chat screen", shell.contains("ChatScreen("))
        assertTrue("the shell must host the settings screen", shell.contains("SettingsScreen("))
        assertTrue("the shell must host the status screen", shell.contains("StatusScreen("))
        assertTrue(
            "the shell needs a launcher entry of its own: Fa opens it with a finger, not adb",
            manifest.contains("android:name=\".nativeui.NewUiAlias\"")
        )
    }

    /**
     * الصفحة بتفضل المصدر الوحيد للواجهة لحد ما تتشال: الشاشات الأصلية مابتعدّلش عليها.
     */
    @Test
    fun theNativeScreensNeverWriteThePage() {
        val dir = File(repoRoot(), "app/src/main/java/com/builder/htmlapp/nativeui")
        val files = dir.listFiles() ?: throw AssertionError("nativeui package is missing")
        assertTrue("the nativeui package has no sources", files.isNotEmpty())
        for (f in files) {
            if (!f.isFile) continue
            val text = f.readText()
            assertTrue(
                f.name + " must not touch the web page",
                !text.contains("index.html") && !text.contains("app.html")
            )
        }
    }
}
