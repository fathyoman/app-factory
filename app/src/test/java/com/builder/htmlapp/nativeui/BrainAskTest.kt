package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * طلب واحد في المرة، والمهلة بتلغي فعلًا.
 *
 * العيوب اللي بيمنعها: سؤال تاني يصطف بصمت ورا توليد علّق؛ ومهلة بتقول «اتأخر» والمحرك بيكمّل
 * شغل مفيش حد عايزه، فالسؤال اللي بعده بيصطدم بنفس الحالة.
 */
class BrainAskTest {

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
    fun oneAnswerAtATime() {
        assertTrue(BrainAsk.canStart(false))
        assertFalse(BrainAsk.canStart(true))
    }

    @Test
    fun busyAndTimeoutSayDifferentThings() {
        assertNotEquals(BrainAsk.busyText(), BrainAsk.timeoutText())
        assertTrue(BrainAsk.busyText().contains("وقّف"))
        assertTrue(BrainAsk.timeoutText().contains("وقفت"))
        assertNotEquals(BrainAsk.KIND_BUSY, BrainAsk.KIND_TIMEOUT)
    }

    @Test
    fun theWatchdogCancelsBeforeItReports() {
        val src = read("app/src/main/java/com/builder/htmlapp/nativeui/NativeBrain.kt")
        val block = src.substringAfter("watchdog.schedule({").substringBefore("}, WATCHDOG_MS, TimeUnit.MILLISECONDS)")
        val cancelAt = block.indexOf("stop(app)")
        val reportAt = block.indexOf("BrainAsk.timeoutText()")
        assertTrue("لازم يلغي", cancelAt >= 0)
        assertTrue("وبعدين يقول", reportAt > cancelAt)
    }

    @Test
    fun aSecondAskIsRefusedInsteadOfQueued() {
        val src = read("app/src/main/java/com/builder/htmlapp/nativeui/NativeBrain.kt")
        assertTrue(src.contains("if (!BrainAsk.canStart(inFlight))"))
        assertTrue(src.contains("done(Answer.Failed(BrainAsk.busyText(), BrainAsk.KIND_BUSY))"))
        assertTrue("والقفل بيتفك لما الرد يخلص", src.contains("            inFlight = false\n            deliver(answer)"))
        assertTrue("وله مهلة تفكيك بعد الإلغاء", src.contains("RELEASE_GRACE_MS = 5_000L"))
    }
}
