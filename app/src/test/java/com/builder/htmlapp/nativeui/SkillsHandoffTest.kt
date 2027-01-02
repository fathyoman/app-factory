package com.builder.htmlapp.nativeui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * النسخ من غير أي خطوة على فا: WebView مخفي، بيتقفل لوحده، ومفيش حاجة بتظهر.
 *
 * العيوب اللي بيمنعها: نسخ بيحصل كل تشغيل (الصفحة تتفتح من غير داعي)؛ WebView بيفضل عايش بعد
 * النسخ؛ أو نسخ بيحصل والخزن أصلاً متنقل فالمفاتيح الجديدة اللي في الصفحة بتضيع.
 */
class SkillsHandoffTest {

    private fun repoRoot(): File {
        var d: File? = File(System.getProperty("nova.root") ?: System.getProperty("user.dir")).absoluteFile
        while (d != null) {
            if (File(d, "app/src/main/AndroidManifest.xml").isFile && File(d, "settings.gradle").isFile) return d
            d = d.parentFile
        }
        throw AssertionError("repository root not found")
    }

    private fun read(rel: String): String = File(repoRoot(), rel).readText()

    private val handoff = "app/src/main/java/com/builder/htmlapp/nativeui/SkillsHandoff.kt"
    private val shell = "app/src/main/java/com/builder/htmlapp/nativeui/NativeShellActivity.kt"
    private val chat = "app/src/main/java/com/builder/htmlapp/nativeui/ChatScreen.kt"

    @Test
    fun theShellRunsTheHandoffOnceItIsUp() {
        val src = read(shell)
        assertTrue(src.contains("SkillsHandoff(this).runIfNeeded()"))
        val h = read(handoff)
        /* ٣٠: الفرع بقى متعدد السطور — بيسجّل النتيجة (DONE) قبل ما يرجع. نفس المعنى. */
        assertTrue("ما بيحاولش لو الخزن متنقل", h.contains("if (SkillsStore(act).imported()) {"))
        assertTrue(h.contains("last = HandoffWait.Verdict.DONE"))
    }

    @Test
    fun thePageIsInvisibleAndNeverInFront() {
        val h = read(handoff)
        assertTrue(h.contains("w.visibility = View.INVISIBLE"))
        assertTrue(h.contains("FrameLayout.LayoutParams(1, 1)"))
        assertTrue(h.contains("w.isFocusable = false"))
        assertFalse("مفيش أي نافذة بتظهر", h.contains("AlertDialog"))
        assertFalse(h.contains("Toast"))
    }

    @Test
    fun itExposesOnlyTheImportBridge() {
        val h = read(handoff)
        assertTrue(h.contains("addJavascriptInterface(Bridge(), \"Android\")"))
        assertTrue(h.contains("fun skillsImport(packsJson: String?, customJson: String?): String"))
    }

    @Test
    fun itClosesItselfAndNeverHangsAround() {
        val h = read(handoff)
        assertTrue(
            "بيتقفل لما النسخ ينجح",
            h.contains("if (out.startsWith(\"ok:\") || out == \"already\") {") && h.contains("finish(soon = true)")
        )
        assertTrue("وبيتقفل بالمهلة لو ما وصلش", h.contains("TIMEOUT_MS = 20000L"))
        assertTrue(h.contains("w.destroy()"))
    }

    @Test
    fun theChatOnlyMentionsTheFallbackIfTheCopyDidNotHappen() {
        /* ٣٠: الشات مابقاش يستنى ٨ ثواني ويخمّن — بقى يسأل النقل نفسه كل [HandoffWait.POLL_MS]
           والوقت حد أقصى، والسطر الاحتياطي بيتقال بس لو النقل قال إنه فشل. */
        val c = read(chat)
        assertTrue(c.contains("HandoffWait.step(imported, SkillsHandoff.last, elapsed)"))
        assertTrue("السطر بيتقال في فرع الفشل بس", c.contains("HandoffWait.Step.SHOW"))
        assertTrue(c.contains("addBubble(ChatExtras.handoffNote()"))
        assertFalse("مفيش تخمين بمهلة ثابتة", c.contains("HANDOFF_GRACE_MS"))
    }
}
