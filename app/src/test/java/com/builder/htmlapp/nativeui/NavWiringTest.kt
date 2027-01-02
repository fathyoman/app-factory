package com.builder.htmlapp.nativeui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * الشل: زر التاب مايقفلش، واسم المحرك في هيدر الشات يتبع الاختيار.
 *
 * العيب اللي كان: الدوسة التانية على نفس التاب بتعمل `active.isEnabled = false` وتخرج، والفرع
 * التاني مكانش بيلمس `packsBtn` — فزر «الحزم» بيفضل مقفول بعد أول دوسة. واسم المحرك في هيدر الشات
 * كان بيتكتب مرة واحدة وقت البناء، فتبديل المحرك من الإعدادات مكانش بيوصل للشات.
 */
class NavWiringTest {

    private fun repoRoot(): File {
        var d: File? = File(System.getProperty("nova.root") ?: System.getProperty("user.dir")).absoluteFile
        while (d != null) {
            if (File(d, "app/src/main/AndroidManifest.xml").isFile && File(d, "settings.gradle").isFile) return d
            d = d.parentFile
        }
        throw AssertionError("repository root not found")
    }

    private fun read(rel: String): String = File(repoRoot(), rel).readText()

    private val shell = "app/src/main/java/com/builder/htmlapp/nativeui/NativeShellActivity.kt"
    private val chat = "app/src/main/java/com/builder/htmlapp/nativeui/ChatScreen.kt"

    @Test
    fun everyTabButtonIsRestoredByTheSamePlace() {
        val src = read(shell)
        val show = src.substringAfter("private fun show(next: Screen)").substringBefore("private fun dp(")
        assertTrue("زر الحزم لازم يتظبط زي الباقي", show.contains("packsBtn.isEnabled = next !== packs"))
        assertFalse("مفيش زر بيتقفل لما تدوس عليه تاني", show.contains("isEnabled = false"))
    }

    @Test
    fun theChatHeaderFollowsTheEngineSwitch() {
        val src = read(chat)
        val resume = src.substringAfter("override fun resume()").substringBefore("override fun pause()")
        assertTrue("الرجوع للشات لازم يقرا المحرك من جديد", resume.contains("refreshStatus()"))
        val refresh = src.substringAfter("private fun refreshStatus()")
        assertTrue("والقراية من الاختيار المحفوظ مش من رقم ثابت", refresh.contains("EngineChoice.get("))
    }
}
