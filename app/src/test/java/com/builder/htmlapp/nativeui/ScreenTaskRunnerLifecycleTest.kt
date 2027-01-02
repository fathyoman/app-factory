package com.builder.htmlapp.nativeui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Guards atomic task lifecycle transitions in the Android runner source. */
class ScreenTaskRunnerLifecycleTest {

    private fun repoRoot(): File {
        var d: File? = File(System.getProperty("nova.root") ?: System.getProperty("user.dir")).absoluteFile
        while (d != null) {
            if (File(d, "app/src/main/AndroidManifest.xml").isFile && File(d, "settings.gradle").isFile) return d
            d = d.parentFile
        }
        throw AssertionError("repository root not found")
    }

    @Test
    fun startAndStopShareOneLifecycleLockAndWorkerAlwaysReleasesBusyState() {
        val src = File(
            repoRoot(),
            "app/src/main/java/com/builder/htmlapp/nativeui/ScreenTaskRunner.kt"
        ).readText()

        assertTrue("start transition is protected by the lifecycle lock",
            src.contains("val accepted = synchronized(lifecycleLock)"))
        assertTrue("stop request is protected by the same lifecycle lock",
            src.contains("val requested = synchronized(lifecycleLock)"))
        assertTrue("worker completion always clears busy state",
            src.contains("finally {\n                    synchronized(lifecycleLock) { running = false }"))
        assertTrue("executor submission failures clear busy state",
            src.contains("catch (t: Throwable) {\n            synchronized(lifecycleLock) { running = false }"))
    }
}
