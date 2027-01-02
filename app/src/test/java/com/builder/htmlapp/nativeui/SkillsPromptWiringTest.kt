package com.builder.htmlapp.nativeui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * المهارات في مسار الشات: الكتالوج بيتقرا بمفاتيحه، والمهارة بتوصل للموديل المحلي والحلقة.
 *
 * العيوب اللي بيمنعها: شاشة مهارات بتكتب في مخزن ما حدش بيقراه؛ ومهارة فا بتتخزن نص في
 * التخزين بدل ما تبقى سطر في الكتالوج.
 */
class SkillsPromptWiringTest {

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
    private val store = "app/src/main/java/com/builder/htmlapp/nativeui/SkillsStore.kt"
    private val screen = "app/src/main/java/com/builder/htmlapp/nativeui/SkillsScreen.kt"

    @Test
    fun theChatAsksTheCatalogWithHisKeys() {
        val src = read(chat)
        assertTrue(src.contains("SkillCatalog.forContext(act)"))
        assertTrue(src.contains("catalog.pick(question, SkillPick.allowed(enabled))"))
        assertTrue(src.contains("SkillsStore(act).enabled()"))
        assertTrue("البرومبت بيتحط في المسار المحلي", src.contains("systemPrompt(lastSaid)"))
        assertTrue("وفي الحلقة", src.contains("NativeAgent.reply(act.applicationContext, systemPrompt(said)"))
        assertTrue("وفي السحابة المباشرة", src.contains("client.decide(systemPrompt(question), question)"))
    }

    @Test
    fun aCustomSkillIsARealCatalogRow() {
        val src = read(store)
        assertTrue(src.contains("SkillWriter(File(app.filesDir, SKILLS_DIR))"))
        assertTrue(src.contains("writer().save(name, whenLine, text)"))
        assertFalse("مفيش تخزين تاني للمهارات", src.contains("KEY_CUSTOM"))
        assertTrue("وبيتشال من الفهرس", src.contains("writer().remove(id)"))
    }

    @Test
    fun theScreenListsThemFromTheCatalog() {
        val src = read(screen)
        assertTrue(src.contains("rows.filter { it.source == \"mine\" }"))
        assertTrue(src.contains("store.addCustom("))
        assertTrue("وبيعيد القراية بعد الإضافة", src.contains("reload()"))
    }
}
