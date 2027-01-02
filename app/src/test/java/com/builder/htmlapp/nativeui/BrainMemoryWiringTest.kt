package com.builder.htmlapp.nativeui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * المخ والذاكرة في الشل: تابين، ومصدر واحد لكل واحد، ومسح بدوستين.
 *
 * العيوب اللي بيمنعها: تاب بيتبني ومش بيتحط في الشريط؛ شاشة بتقرا من جسر الجافاسكريبت اللي مش
 * موجود في مسار الشل فتفضل فاضية؛ وزر «امسح كل الذاكرة» بدوسة واحدة.
 */
class BrainMemoryWiringTest {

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
    private val brain = "app/src/main/java/com/builder/htmlapp/nativeui/BrainScreen.kt"
    private val memory = "app/src/main/java/com/builder/htmlapp/nativeui/MemoryScreen.kt"

    @Test
    fun bothTabsExistAndTheStripScrolls() {
        val src = read(shell)
        assertTrue(src.contains("brainBtn.text = \"المخ\""))
        assertTrue(src.contains("memoryBtn.text = \"الذاكرة\""))
        assertTrue(src.contains("brainBtn.setOnClickListener { showBrain() }"))
        assertTrue(src.contains("memoryBtn.setOnClickListener { showMemory() }"))
        assertTrue("الشريط بيتزحلق بدل ما التابات تتقص", src.contains("HorizontalScrollView"))
        assertTrue(src.contains("brainBtn.isEnabled = next !== brain"))
        assertTrue(src.contains("memoryBtn.isEnabled = next !== memory"))
    }

    @Test
    fun theBrainScreenReadsTheSameStoreTheSettingsRead() {
        val src = read(brain)
        assertTrue(src.contains("NativeModels.snapshot(act)"))
        assertTrue(src.contains("NativeModels.download(act, row.tier)"))
        assertTrue(src.contains("NativeModels.delete(act, row.tier)"))
        assertTrue(src.contains("NativeModels.choose(act, row.tier)"))
        assertFalse("مفيش جسر جافاسكريبت", src.contains("Android."))
    }

    @Test
    fun deletingAModelTakesTwoTaps() {
        val src = read(brain)
        assertTrue("القرار من BrainActions", src.contains("BrainActions.needsConfirm(a)"))
        assertTrue("والتأكيد من DeleteConfirm", src.contains("confirm.armed(row.tier, now())"))
    }

    @Test
    fun theMemoryScreenReadsTheEncryptedStoreDirectly() {
        val src = read(memory)
        assertTrue(src.contains("NovaMemory.entries(act)"))
        assertTrue(src.contains("NovaMemory.handle(act, command)"))
        assertTrue("الفرق بين «متوقفة» و«فاضية» مقروء من المخزن", src.contains("NovaMemory.available(act)"))
        assertFalse(src.contains("Android."))
    }

    @Test
    fun theRecallIndexIsReadFromItsOwnStore() {
        val src = read(memory)
        assertTrue(src.contains("SqliteMemoryStore(act.applicationContext).activeFacts(50)"))
        assertTrue("القسم معنون عشان مايتلخبطش مع ذاكرة البرومبت", src.contains("MemoryText.recallHeader()"))
    }

    @Test
    fun clearingAllMemoryTakesTwoTaps() {
        val src = read(memory)
        assertTrue(src.contains("clearConfirm.armed(\"all\", now())"))
        assertTrue(src.contains("MemoryText.clearArmedLabel()"))
    }
}
