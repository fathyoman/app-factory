package com.builder.htmlapp.nativeui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * الجسر: الصفحة بتبعت، الكوتلن بيكتب، والعلامة بتتكتب بعد الكتابة.
 *
 * العيوب اللي بيمنعها: الصفحة تتغيّر وهي بتصدّر (فالمفاتيح بتضيع من عند فا)؛ والعلامة تتكتب
 * قبل النسخ فيبقى خلاص مش هيحاول تاني؛ والجسر يبقى مفتوح لأي حد.
 */
class SkillsImportWiringTest {

    private fun repoRoot(): File {
        var d: File? = File(System.getProperty("nova.root") ?: System.getProperty("user.dir")).absoluteFile
        while (d != null) {
            if (File(d, "app/src/main/AndroidManifest.xml").isFile && File(d, "settings.gradle").isFile) return d
            d = d.parentFile
        }
        throw AssertionError("repository root not found")
    }

    private fun read(rel: String): String = File(repoRoot(), rel).readText()

    private val page = "ai-agent/index.html"
    private val main = "app/src/main/java/com/builder/htmlapp/MainActivity.java"
    private val importer = "app/src/main/java/com/builder/htmlapp/nativeui/SkillsImport.kt"

    @Test
    fun thePageSendsItsKeysAndNeverWritesThem() {
        val src = read(page)
        val block = src.substringAfter("نسخ مفاتيح المهارات للكوتلن مرة واحدة").substringBefore("(function(){")
        assertTrue("بتبعت المفاتيح", block.contains("Android.skillsImport("))
        assertTrue("وبتقرا اللي مخزّن عندها", block.contains("localStorage.getItem('aiPacks')"))
        assertFalse("وما بتكتبش فيه", block.contains("localStorage.setItem('aiPacks'"))
        assertFalse("ولا بتمسح مهاراته", block.contains("localStorage.setItem('aiCustomSkills'"))
        assertTrue("والعلامة عندها بتتكتب بعد رد الكوتلن", block.contains("indexOf('ok:')===0"))
    }

    @Test
    fun theBridgeChecksTheCaller() {
        val src = read(main)
        assertTrue(src.contains("@JavascriptInterface public String skillsImport("))
        assertTrue("مش أي حد", src.contains("if (!isTrustedCaller()) { return \"nothing\"; }"))
    }

    @Test
    fun theCopyIsMarkedDoneOnlyAfterTheWrite() {
        val src = read(importer)
        val body = src.substringAfter("fun importFrom(").substringBefore("return result(Status.IMPORTED")
        assertTrue("المفاتيح بتتكتب", body.contains("store.setEnabled(payload.enabled)"))
        assertTrue("ومهاراته بتتكتب كسطور في الكتالوج", body.contains("store.addCustom(c.name, whenLine, c.text)"))
        val enabledAt = body.indexOf("setEnabled")
        val customAt = body.indexOf("addCustom")
        val markAt = body.indexOf("markImported")
        assertTrue("الترتيب: مفاتيح، مهارات، وبعدين علامة", enabledAt < customAt && customAt < markAt)
        assertTrue("وما بيعملش حاجة لو اتنقل قبل كده", src.contains("if (store.imported()) return result(Status.ALREADY, 0, 0)"))
    }
}
