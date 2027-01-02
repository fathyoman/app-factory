package com.builder.htmlapp.nativeui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** زرار «نزّل» في صف الموديل لازم ينزّل تير الصف، مش تير الخطة. */
class DownloadRowWiringTest {

    private fun repoRoot(): File {
        var d: File? = File(System.getProperty("nova.root") ?: System.getProperty("user.dir")).absoluteFile
        while (d != null) {
            if (File(d, "app/src/main/AndroidManifest.xml").isFile && File(d, "settings.gradle").isFile) return d
            d = d.parentFile
        }
        throw AssertionError("repository root not found")
    }

    private fun read(rel: String): String = File(repoRoot(), rel).readText()

    private val dir = "app/src/main/java/com/builder/htmlapp/"

    @Test
    fun theRowButtonPassesItsOwnTier() {
        val settings = read(dir + "nativeui/SettingsScreen.kt")
        assertTrue("الزرار بيمرّر تير الصف", settings.contains("NativeModels.download(act, row.tier)"))
        val models = read(dir + "nativeui/NativeModels.kt")
        assertTrue("وdownload بتاخد تير", models.contains("fun download(ctx: Context, tier: String): String"))
        assertTrue("وبتمرّره للخدمة", models.contains("tier = tier"))
    }

    @Test
    fun theServiceHonoursItAndKeepsTheOldPathWhenNobodyAsks() {
        val svc = read(dir + "localbrain/ModelDownloadService.kt")
        assertTrue("الخدمة بتقرا التير من الـIntent", svc.contains("intent?.getStringExtra(EXTRA_TIER)"))
        assertTrue("والقاعدة في مكان خالص", svc.contains("DownloadTier.pick("))
        assertFalse("مفيش تنزيل على الخطة لو فيه طلب", svc.contains("GgufBrainInstall(this, GgufBrain.pinForJob(this))"))
    }
}
