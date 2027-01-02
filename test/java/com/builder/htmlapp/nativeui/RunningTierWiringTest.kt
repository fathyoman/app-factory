package com.builder.htmlapp.nativeui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** «شغال دلوقتي» كانت بتقرا الخطة (pick) بدل المحرك المحمّل (liveTier). */
class RunningTierWiringTest {

    private fun repoRoot(): File {
        var d: File? = File(System.getProperty("nova.root") ?: System.getProperty("user.dir")).absoluteFile
        while (d != null) {
            if (File(d, "app/src/main/AndroidManifest.xml").isFile && File(d, "settings.gradle").isFile) return d
            d = d.parentFile
        }
        throw AssertionError("repository root not found")
    }

    private fun read(rel: String): String = File(repoRoot(), rel).readText()

    @Test
    fun theStatusLineComesFromTheLoadedEngine() {
        val models = read("app/src/main/java/com/builder/htmlapp/nativeui/NativeModels.kt")
        assertTrue("التير الشغال من liveTier", models.contains("GgufBrain.liveTier()"))
        assertFalse("مش من خطة الرام", models.contains("val runningTier = choice?.pin?.tier"))
        val brain = read("app/src/main/java/com/builder/htmlapp/localbrain/GgufBrain.kt")
        assertTrue("liveTier موجودة", brain.contains("fun liveTier(): String"))
        assertTrue("ومن المدير نفسه", brain.contains("LiveTier.of(manager != null, managerTier)"))
    }
}
