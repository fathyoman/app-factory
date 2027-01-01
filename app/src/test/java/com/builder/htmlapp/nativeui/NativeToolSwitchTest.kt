package com.builder.htmlapp.nativeui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * السويتشين اللي بيفتحوا الأدوات لازم يكونوا في الشاشة نفسها.
 *
 * قبل كده المفتاحين (`store`, `tool_loop`) كانوا مقفولين ومالهمش طريق يتفتحوا من غير ADB،
 * يعني الأدوات كانت مكتوبة ومستحيل تشتغل. التست ده بيمنع رجوع الحالة دي.
 */
class NativeToolSwitchTest {

    private fun repoRoot(): File {
        var d: File? = File(System.getProperty("nova.root") ?: System.getProperty("user.dir")).absoluteFile
        while (d != null) {
            if (File(d, "app/src/main/AndroidManifest.xml").isFile && File(d, "settings.gradle").isFile) return d
            d = d.parentFile
        }
        throw AssertionError("repository root not found")
    }

    private val settings = "app/src/main/java/com/builder/htmlapp/nativeui/SettingsScreen.kt"

    private fun src(): String = File(repoRoot(), settings).readText()

    @Test
    fun theStoreSwitchExistsAndWritesTheFlag() {
        val s = src()
        assertTrue("مفيش سويتش للمخزن", s.contains("NativeUiFlag.setStoreEnabled(act,"))
        assertTrue("مفيش قراءة لحالة مفتاح المخزن", s.contains("NativeUiFlag.storeEnabled(act)"))
    }

    @Test
    fun theToolLoopSwitchExistsAndWritesTheFlag() {
        val s = src()
        assertTrue("مفيش سويتش لحلقة الأدوات", s.contains("NativeUiFlag.setToolLoopEnabled(act,"))
        assertTrue("مفيش قراءة لحالة حلقة الأدوات", s.contains("NativeUiFlag.toolLoopEnabled(act)"))
    }

    @Test
    fun eachSwitchSaysWhatItDoesInPlainWords() {
        val s = src()
        assertTrue(s.contains("الموديل يختار أدواته بنفسه"))
        assertTrue(s.contains("أدوات المخزن (ملاحظات ومهام وروتين)"))
    }
}
