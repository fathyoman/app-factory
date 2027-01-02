package com.builder.htmlapp.nativeui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Guards the conservative Kotlin agent-loop budget and the safe approval default. */
class NativeAgentBudgetTest {

    private fun repoRoot(): File {
        var d: File? = File(System.getProperty("nova.root") ?: System.getProperty("user.dir")).absoluteFile
        while (d != null) {
            if (File(d, "app/src/main/AndroidManifest.xml").isFile && File(d, "settings.gradle").isFile) return d
            d = d.parentFile
        }
        throw AssertionError("repository root not found")
    }

    @Test
    fun chatAgentUsesThreeBoundedStepsAndNeverAutoApproves() {
        val src = File(
            repoRoot(),
            "app/src/main/java/com/builder/htmlapp/nativeui/NativeAgent.kt"
        ).readText()

        /* ٣ مش ٥: الزيادة لـ٥ مالهاش قياس وراها، والرقم اللي بيتقاس هو اللي في المصدر. */
        assertTrue("the Kotlin agent loop has a three-step ceiling", src.contains("const val MAX_STEPS = 3"))
        assertTrue("sensitive future tools remain denied until interactive approval is wired", src.contains("approve = { Approval.DENIED }"))
        assertTrue("the configured ceiling is passed to the loop", src.contains("maxSteps = MAX_STEPS"))
    }
}
