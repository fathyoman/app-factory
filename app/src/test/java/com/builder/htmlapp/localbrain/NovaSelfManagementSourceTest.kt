package com.builder.htmlapp.localbrain

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileNotFoundException

class NovaSelfManagementSourceTest {
    /**
     * Gradle runs unit tests with the module directory (`app/`) as the working directory, so a
     * repo-relative path becomes `app/app/src/...` and never resolves. Read from the module root,
     * and still accept a repo-root working directory so an IDE run finds the same file.
     */
    private fun source(path: String): String {
        val file = listOf(File(path), File("app", path)).firstOrNull { it.isFile }
            ?: throw FileNotFoundException("مفيش $path من ${File(".").canonicalPath}")
        return file.readText()
    }

    @Test
    fun memory_report_uses_real_android_measurements_and_discloses_limits() {
        val s = source("src/main/java/com/builder/htmlapp/localbrain/NovaBrain.kt")
        assertTrue(s.contains("ActivityManager.MemoryInfo()"))
        assertTrue(s.contains("Debug.getMemoryInfo(own)"))
        assertTrue(s.contains("perAppRamAvailable\", false"))
        assertTrue(s.contains("لا يتيح للتطبيق العادي قياس رام كل التطبيقات"))
    }

    @Test
    fun memory_release_refuses_to_unload_during_native_work_and_only_unloads_nova() {
        val s = source("src/main/java/com/builder/htmlapp/localbrain/NovaBrain.kt")
        val start = s.indexOf("fun releaseIdleMemory()")
        val end = s.indexOf("@JavascriptInterface", start + 10)
        assertTrue(start >= 0 && end > start)
        val body = s.substring(start, end)
        assertTrue(body.contains("processNativeWorkSlot.isOccupied()"))
        assertTrue(body.contains("GgufBrain.unload()"))
        assertTrue(body.contains("LocalBrain.unload()"))
        assertTrue(!body.contains("killBackgroundProcesses"))
    }

    @Test
    fun custom_backgrounds_are_a_fixed_local_allow_list() {
        val store = source("src/main/java/com/builder/htmlapp/theme/NovaThemeStore.java")
        val bridge = source("src/main/java/com/builder/htmlapp/theme/NovaThemeBridge.java")
        for (preset in listOf("aurora", "ocean", "sunset", "forest", "nebula")) {
            assertTrue("missing preset $preset", store.contains("\"$preset\""))
        }
        assertTrue(store.contains("setBackground(Context ctx, String preset)"))
        assertTrue(store.contains("backgroundGlow(String preset)"))
        assertTrue(bridge.contains("setBackgroundPreset(String preset)"))
        assertTrue(bridge.contains("NovaThemeStore.backgroundGlow(preset)"))
        assertTrue(!store.contains("url("))
    }
}
