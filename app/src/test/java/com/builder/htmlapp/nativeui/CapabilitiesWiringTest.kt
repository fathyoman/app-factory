package com.builder.htmlapp.nativeui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * `capabilities` كانت بتكدب: بتسرد أدوات القراءة بس، وبتقول إن التحكم في التطبيقات والشاشة
 * والملفات «في الواجهة القديمة» — وهم متسجلين في الشات الأصلي فعلًا.
 */
class CapabilitiesWiringTest {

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
    fun theListComesFromTheRealRegistration() {
        val runner = read(dir + "NativeToolRunner.kt")
        assertTrue("القايمة من التركيب المسجّل", runner.contains("NativeAgent.registeredIds(app)"))
        val agent = read(dir + "NativeAgent.kt")
        assertTrue("والتركيب نفسه هو storeSkills", agent.contains("fun registeredIds(app: android.content.Context): List<String>"))
        assertTrue("ومن نفس القايمة اللي الحلقة بتاخدها", agent.contains("storeSkills(app).map { it.id }"))
    }

    @Test
    fun theFalseSentenceIsGone() {
        val runner = read(dir + "NativeToolRunner.kt")
        assertFalse("مفيش «دي في الواجهة القديمة»", runner.contains("دي في الواجهة القديمة"))
        assertTrue("ومفتاح المخزن بيتقال عليه الحقيقة", runner.contains("NativeUiFlag.storeEnabled(app)"))
    }
}
