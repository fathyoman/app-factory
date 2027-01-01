package com.builder.htmlapp.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** NativeArz بيتنسخ وقت البناء ومش في كومبايل التستات، فالفحص على المصدر. */
class VoiceEgyptianTest {

    private fun source(path: String): String {
        var d = File("").absoluteFile
        while (d.parentFile != null && !File(d, "gradle.properties").exists()) d = d.parentFile
        return File(d, path).readText()
    }

    @Test
    fun theServiceCopyOfTheEngineGetsLoaded() {
        val arz = source("native-tts/NativeArz.java")
        val entry = arz.substring(arz.indexOf("speakText(android.content.Context c, String text, Runnable onDone)"))
        assertTrue("a service never loads the engine", entry.substring(0, entry.indexOf("return true")).contains("warm(c)"))
        assertTrue(arz.contains("public static void warm(android.content.Context c)"))
        assertTrue(arz.contains("t.engine()"))
    }

    @Test
    fun stoppingTheVoiceStopsTheEgyptianEngineToo() {
        val speaker = source("app/src/main/java/com/builder/htmlapp/voice/VoiceSpeaker.kt")
        val stop = speaker.substring(speaker.indexOf("fun stop()"), speaker.indexOf("fun stop()") + 220)
        assertTrue("stop leaves the Egyptian engine talking", stop.contains("arz(\"stopService\", app)"))
    }

    @Test
    fun stoppingASentenceDoesNotReportItAsFinished() {
        val arz = source("native-tts/NativeArz.java")
        val stop = arz.substring(arz.indexOf("public static void stopService("), arz.indexOf("private boolean canLoad("))
        assertTrue("a stopped sentence still calls its completion", stop.indexOf("serviceDone = null") < stop.indexOf("t.stop()"))
    }

    @Test
    fun theEngineIsWarmedOnceAndOnlyWhenItsFilesAreThere() {
        val arz = source("native-tts/NativeArz.java")
        val warm = arz.substring(arz.indexOf("public static void warm("), arz.indexOf("public static String serviceError("))
        assertTrue("a second warm starts a second load", warm.contains("t.warming"))
        assertTrue("warming without the files spins a thread for nothing", warm.contains("!t.canLoad()"))
        assertEquals("one warm thread", 1, Regex("new Thread").findAll(warm).count())
    }

    @Test
    fun aFailureInTheMiddleOfASentenceStillSpeaksIt() {
        val speaker = source("app/src/main/java/com/builder/htmlapp/voice/VoiceSpeaker.kt")
        assertTrue("a failed utterance is swallowed", speaker.contains("if (err.isEmpty()) onDone?.invoke() else speakSystem(t, onDone)"))
        assertTrue("the note never clears after a real Egyptian sentence", speaker.contains("if (ok) voiceNote = \"\""))
    }

    @Test
    fun aFallbackToThePhoneVoiceIsShown() {
        assertTrue(source("app/src/main/java/com/builder/htmlapp/voice/VoiceSpeaker.kt").contains("voiceNote = FALLBACK_NOTE"))
        assertTrue(source("app/src/main/java/com/builder/htmlapp/voice/VoiceService.kt").contains("speaker.voiceNote"))
    }

    @Test
    fun theBackgroundVoiceTriesEgyptianAndNeverGoesSilent() {
        val speaker = source("app/src/main/java/com/builder/htmlapp/voice/VoiceSpeaker.kt")
        assertTrue(speaker.contains("com.builder.htmlapp.NativeArz"))
        assertTrue("no fallback when the Egyptian voice is not ready", speaker.contains("return speakSystem(t, onDone)"))
        assertTrue("a failed synthesis is silent", speaker.contains("speakSystem(t, onDone)\n") && speaker.contains("serviceError"))
        assertFalse("the queued sentence loops back into the engine choice", speaker.contains("speak(queued, cb)\n") && !speaker.contains("speakSystem(queued, cb)"))
    }
}
