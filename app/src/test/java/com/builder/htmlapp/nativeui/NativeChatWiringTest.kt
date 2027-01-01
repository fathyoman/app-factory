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

    @Test
    fun theNativeScreenSitsBehindAClosedFlag() {
        val main = File(repoRoot(), "app/src/main/java/com/builder/htmlapp/MainActivity.java").readText()
        assertTrue(
            "MainActivity must check NativeUiFlag before it creates the WebView",
            main.contains("NativeUiFlag.chatEnabled(this)")
        )
        val flag = File(
            repoRoot(),
            "app/src/main/java/com/builder/htmlapp/nativeui/NativeUiFlag.kt"
        ).readText()
        assertTrue("the flag must default to off", flag.contains("getBoolean(KEY_CHAT, false)"))
    }

    @Test
    fun theActivityIsDeclared() {
        val manifest = File(repoRoot(), "app/src/main/AndroidManifest.xml").readText()
        assertTrue(
            "NativeChatActivity must be declared in the manifest",
            manifest.contains("android:name=\".nativeui.NativeChatActivity\"")
        )
    }
}
