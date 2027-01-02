package com.builder.htmlapp.nativeui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * الزراير الزيادة في الشات: بتشتغل على المفاتيح الأصلية، ومفيش زرار بيكدب.
 *
 * العيوب اللي بيمنعها: «بدون نت» بمفتاح محلي في الشاشة فالسحابة بتفضل تنادي؛ «الموديل» بيكتب
 * اسم بس مش بيغيّر المحرك؛ «شوف معايا» بيقفز لإعدادات أندرويد من غير ما فا يدوس.
 */
class ChatExtrasWiringTest {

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
    fun offlineFlipsTheSameSwitchTheCloudPathReads() {
        val src = read(chat)
        assertTrue(src.contains("NovaNet.setOffline(act, on)"))
        assertTrue(src.contains("NovaNet.isOffline(act)"))
        assertFalse("مفيش مفتاح محلي في الشاشة", src.contains("KEY_OFFLINE"))
    }

    @Test
    fun theEngineButtonReallySwitchesTheEngine() {
        val src = read(chat)
        assertTrue(src.contains("EngineChoice.set(act.applicationContext, next)"))
        assertTrue(src.contains("ChatExtras.nextEngine(now)"))
        assertTrue("والسطر بيعيد القراية بعدها", src.contains("refreshStatus()"))
    }

    @Test
    fun seeWithMeChecksTheServiceBeforeItStarts() {
        val src = read(chat)
        assertTrue(src.contains("SeeWithMeService.isOn(act)"))
        assertTrue(src.contains("NovaAccessibilityService.instance == null"))
        assertTrue(src.contains("ChatExtras.seeNeedsAccessibility()"))
        assertTrue(src.contains("startForegroundService(intent)"))
    }

    @Test
    fun theLabelsAreLiteralSoTheRegistryCarriesThem() {
        /* ٣٠: الحالة بقت لون على أيقونة، والاسم بيتقال في contentDescription. الاسم لسه حرفي
           في وسيط iconBtn، والسجل بيلاقيه من هناك. */
        val src = read(chat)
        assertTrue(src.contains("offlineBtn = iconBtn(R.drawable.ic_nv_offline, \"الوضع بدون نت\")"))
        assertTrue(src.contains("engineBtn = iconBtn(R.drawable.ic_nv_model, \"الموديل\")"))
        assertTrue(src.contains("seeBtn = iconBtn(R.drawable.ic_nv_see, \"شوف معايا\")"))
    }
}
