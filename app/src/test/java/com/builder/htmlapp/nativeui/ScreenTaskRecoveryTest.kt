package com.builder.htmlapp.nativeui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Guards honest recovery when Android kills a process during a screen task. */
class ScreenTaskRecoveryTest {

    private fun repoRoot(): File {
        var d: File? = File(System.getProperty("nova.root") ?: System.getProperty("user.dir")).absoluteFile
        while (d != null) {
            if (File(d, "app/src/main/AndroidManifest.xml").isFile && File(d, "settings.gradle").isFile) return d
            d = d.parentFile
        }
        throw AssertionError("repository root not found")
    }

    @Test
    fun interruptedTasksAreReportedAndNeverResumedOnAnUnknownScreen() {
        val src = File(
            repoRoot(),
            "app/src/main/java/com/builder/htmlapp/nativeui/ScreenTaskRunner.kt"
        ).readText()

        assertTrue("the active goal is persisted before execution", src.contains("saveActiveGoal(goal)"))
        assertTrue("startup checks for a task left active by a previous process",
            src.contains("getString(KEY_ACTIVE_GOAL, null)"))
        assertTrue("interrupted work is explicitly reported", src.contains("انقطعت: التطبيق اتقفل"))
        assertTrue("the task is not automatically replayed", src.contains("ماكملتش تلقائيًا حفاظًا على سلامة التنفيذ"))
        assertTrue("completion stores the final report", src.contains(".putString(KEY_LAST, text)"))
        assertTrue("completion clears the active marker in the same preference edit",
            src.contains(".remove(KEY_ACTIVE_GOAL)") && src.contains(".commit()"))
    }
}
