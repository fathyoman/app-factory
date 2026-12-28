package com.builder.htmlapp

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class StartupResponsivenessTest {
    @Test fun `page finish does not impose an artificial splash wait`() {
        val source = source("app/src/main/java/com/builder/htmlapp/MainActivity.java")
            ?: throw AssertionError("MainActivity.java not found")
        assertTrue("startup duration should be recorded", source.contains("NOVA_STARTUP"))
        assertTrue("use elapsed realtime for monotonic timing", source.contains("SystemClock.elapsedRealtime()"))
        assertTrue("uncover the chat as soon as the page finishes", source.contains("view.post(new Runnable() { public void run() { hideSplash(); } });"))
        assertFalse("the old forced 1500ms floor must stay removed", source.contains("1500 - elapsed"))
    }

    private fun source(rel: String): String? {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val file = File(dir, rel)
            if (file.isFile) return file.readText()
            dir = dir.parentFile
        }
        return null
    }
}
