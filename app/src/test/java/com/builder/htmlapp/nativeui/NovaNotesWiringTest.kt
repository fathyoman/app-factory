package com.builder.htmlapp.nativeui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * عيب ١ يناير: نوفا قالت «النسخة اللي شغالة عندك (1469) مش مسجلة في قايمة الملاحظات» وبنود ١٤٦٩
 * كانت **موجودة فعلًا** في الـAPK.
 *
 * السبب: الصفحة الشغالة كانت حزمة OTA محفوظة، والحزمة بتضم `nova-notes.js` الفاضي اللي في الريبو،
 * فجدول البنود جوّاها فاضي. التست ده بيمنع رجوع الحالتين: حزمة بلا بنود، وصفحة مابتدوّرش على
 * ملف الـAPK.
 */
class NovaNotesWiringTest {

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
    fun thePageLoadsTheApksOwnNotesWhenTheInlinedTableIsEmpty() {
        val s = read("ai-agent/index.html")
        assertTrue("مفيش تحميل لملف البنود", s.contains("nova-notes.js?vc="))
        assertTrue("التحميل لازم يكون مشروط", s.contains("var have=!!((window.NOVA_NOTES_AUTO||{})[vc])"))
    }

    @Test
    fun theMessageTellsAStoredBundleApartFromAMissingVersion() {
        val s = read("ai-agent/index.html")
        assertTrue(s.contains("حزمة محفوظة"))
    }

    @Test
    fun theWebBundleGeneratesItsOwnNotesBeforeInlining() {
        val s = read(".github/workflows/build-nova-web.yml")
        val gen = s.indexOf("nova-notes.gen.mjs")
        val inline = s.indexOf("inline-js.mjs")
        assertTrue("المولّد مش موجود", gen > 0)
        assertTrue("المولّد لازم يشتغل قبل الضم", gen < inline)
    }

    @Test
    fun aBundleWithoutGeneratedNotesIsRefused() {
        val s = read(".github/workflows/build-nova-web.yml")
        assertTrue(s.contains("NOVA_NOTES_AUTO"))
        assertTrue(s.contains("الحزمة مفيهاش بنود مولّدة"))
    }
}
