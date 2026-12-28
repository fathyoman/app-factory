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
        assertTrue("persona asset read must be timed", source.contains("persona_file_read_ms="))
        assertTrue("page load request must be timed", source.contains("page_load_requested_ms="))
        assertTrue("WebView page start must be timed", source.contains("page_started_ms="))
        assertTrue("use elapsed realtime for monotonic timing", source.contains("SystemClock.elapsedRealtime()"))
        assertTrue("uncover the chat as soon as the page finishes", source.contains("view.post(new Runnable() { public void run() { hideSplash(); } });"))
        assertFalse("the old forced 1500ms floor must stay removed", source.contains("1500 - elapsed"))
        val createStart = source.indexOf("onCreate(Bundle s)")
        val createEnd = source.indexOf("private void micAttemptFailed", createStart)
        assertTrue("onCreate boundary must be found", createStart >= 0 && createEnd > createStart)
        assertFalse("large book-pack unpack/hash must not start during onCreate", source.substring(createStart, createEnd).contains("ensureInBackground"))
        assertTrue("book-pack work must be deferred until after page finish", source.indexOf("ensureInBackground(MainActivity.this)") > source.indexOf("onPageFinished"))
        assertTrue("book-pack start must be delayed after first page render", source.contains("}}, 1500L);"))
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
