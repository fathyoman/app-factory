package com.builder.htmlapp

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Turning the wake word off has to keep the microphone closed.
 *
 * [native-tts/WakeMic.java] needs AudioRecord, so the class itself cannot run in a JVM test; what is
 * checked here is that the stop flag survives and that a capture refuses to start once it is set.
 * The behaviour was measured separately with the capture API stubbed out: before this change
 * recordUtterance() opened a microphone after stopCapture() (one capture object built), after it none
 * (zero built), while a capture that was never stopped still opens one.
 */
class WakeMicStopWiringTest {

    private fun read(rel: String): String {
        var d = File("").absoluteFile
        while (d.parentFile != null && !File(d, "gradle.properties").exists()) d = d.parentFile
        val f = File(d, rel)
        assertTrue("$rel is missing", f.exists())
        return f.readText()
    }

    @Test
    fun stopping_keeps_the_flag_and_a_capture_refuses_to_start() {
        val mic = read("native-tts/WakeMic.java")
        /* One occurrence is the field's own initialiser; a second would be a method clearing it. */
        val clears = Regex("stopWanted\\s*=\\s*false").findAll(mic).count()
        assertTrue("the stop flag is cleared again by a new capture (" + clears + " places)", clears == 1)
        val body = mic.substring(mic.indexOf("public byte[] recordUtterance()"))
        val head = body.take(300)
        assertTrue("recordUtterance does not refuse after stop: " + head, head.contains("if (stopWanted) { return null; }"))
        assertTrue("the capture loop no longer watches the stop flag", mic.contains("while (!stopWanted)"))
        assertTrue("there is no way to ask whether the capture was stopped", mic.contains("public boolean stopped()"))
    }
}
