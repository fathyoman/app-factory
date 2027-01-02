package com.builder.htmlapp.nativeui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * المهارات في الشل: تاب، كتالوج الجهاز، مخزن أصلي، وقفل بدوستين.
 *
 * العيوب اللي بيمنعها: شاشة بتقرا قايمة مكتوبة جواها بدل كتالوج الجهاز (فالمهارة اللي بتتقفل
 * فيها مش اللي الاختيار بيقراها)؛ وشاشة بتقول «مفاتيحك» وهي لسه ما نقلتش حاجة من الصفحة.
 */
class SkillsWiringTest {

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
    private val screen = "app/src/main/java/com/builder/htmlapp/nativeui/SkillsScreen.kt"
    private val store = "app/src/main/java/com/builder/htmlapp/nativeui/SkillsStore.kt"

    @Test
    fun theShellHasASkillsTab() {
        val src = read(shell)
        assertTrue(src.contains("skillsBtn.text = \"المهارات\""))
        assertTrue(src.contains("skillsBtn.setOnClickListener { showSkills() }"))
        assertTrue(src.contains("skillsBtn.isEnabled = next !== skills"))
        assertTrue(src.contains("skills?.destroy()"))
    }

    @Test
    fun theScreenReadsTheDeviceCatalogNotItsOwnList() {
        val src = read(screen)
        assertTrue(src.contains("SkillCatalog.forContext(act).rows()"))
        assertFalse("مفيش قايمة مهارات مكتوبة جوه الشاشة", src.contains("listOf(\"masry\""))
        assertFalse(src.contains("Android."))
    }

    @Test
    fun theKeysLiveInTheNativeStore() {
        val src = read(screen)
        assertTrue(src.contains("SkillsStore(act)"))
        assertTrue(src.contains("store.toggle(r.id)"))
        val st = read(store)
        assertTrue(st.contains("getSharedPreferences(PREFS"))
        assertTrue("علامة النقل موجودة عشان الشاشة ماتدّعيش", st.contains("KEY_IMPORTED"))
    }

    @Test
    fun theDefaultIsNeverPresentedAsHisChoice() {
        val src = read(screen)
        assertTrue(src.contains("if (store.imported()) SkillsText.importedNote() else SkillsText.defaultNote()"))
    }

    @Test
    fun deletingACustomSkillTakesTwoTaps() {
        val src = read(screen)
        assertTrue(src.contains("confirm.armed(c.id, now())"))
        assertTrue(src.contains("SkillsText.armedLabel()"))
    }
}
