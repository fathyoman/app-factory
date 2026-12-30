package com.builder.htmlapp

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The microphone hand-off, checked where it can be checked without a device.
 *
 * These are source checks, so they have to look at the paths and not at the presence of a line: the
 * first version of this file asserted that "am.isSpeakerphoneOn = true" appeared somewhere, and that
 * line was dead - `setSpeakerphoneOn` needs MODIFY_AUDIO_SETTINGS, which the manifest does not
 * declare, and the platform refuses it without throwing. The checks below are the ones that would
 * have caught the real holes: a capture that takes the microphone and registers no stop action, a
 * thread that ends without releasing, and a reply that starts inside the temporary mute.
 */
class MicStopperWiringTest {

    private fun read(rel: String): String {
        var d = File("").absoluteFile
        while (d.parentFile != null && !File(d, "gradle.properties").exists()) d = d.parentFile
        val f = File(d, rel)
        assertTrue("$rel is missing", f.exists())
        return f.readText()
    }

    @Test
    fun every_capture_registers_one_stop_action_per_take() {
        val files = listOf(
            "app/src/main/java/com/builder/htmlapp/voice/VoiceService.kt",
            "app/src/main/java/com/builder/htmlapp/engine/asr/AsrBridge.kt",
            "app/src/main/java/com/builder/htmlapp/see/SeeWithMeService.kt",
            "app/src/main/java/com/builder/htmlapp/share/FloatingShareService.kt"
        )
        for (f in files) {
            val src = read(f)
            val takes = Regex("MicOwner\\.acquire\\(").findAll(src).count()
            val stops = Regex("MicOwner\\.onStopRequested\\(").findAll(src).count()
            assertTrue("$f never takes the microphone", takes > 0)
            assertEquals("$f takes the microphone $takes times but registers $stops stop actions", takes, stops)
        }
    }

    @Test
    fun the_recognisers_return_paths_let_go_of_the_microphone() {
        val src = read("app/src/main/java/com/builder/htmlapp/engine/asr/AsrBridge.kt")

        /* The token is taken before the recorder is built, so every way out of that block has to
           give it back - including the one where the recorder will not open. */
        val failedOpen = src.substringAfter("if (r.state != AudioRecord.STATE_INITIALIZED)")
            .substringBefore("echoCanceler = try")
        assertTrue("a recorder that will not open returns without giving the token back",
            failedOpen.contains("MicOwner.release(TOKEN"))

        /* The thread that owns the recorder frees it and the token, and that has to survive a throw
           anywhere in the loop, not only the normal way out. */
        val capture = src.substringAfter("val tmp = ShortArray(1600)").substringBefore("}, \"asr-rec\")")
        assertTrue("the capture loop is not inside a try/finally", capture.contains("} finally {"))
        val finallyBlock = capture.substringAfter("} finally {")
        assertTrue("the thread ends without clearing its stop action", finallyBlock.contains("clearStopRequested"))
        assertTrue("the thread ends without releasing the token", finallyBlock.contains("release(TOKEN"))

        assertFalse("a failing read spins the capture loop again", src.contains("if (n <= 0) continue"))
        assertTrue("cancel hands the microphone over while the recorder may still be read",
            src.contains("if (!stillReading)"))
        assertTrue("one failed engine start still disables the recogniser for the process",
            src.contains("initOnce(retry = true)"))
    }

    @Test
    fun the_wake_listener_does_not_join_for_ever() {
        val src = read("app/src/main/java/com/builder/htmlapp/engine/wake/WakeListener.kt")
        assertFalse("MicOwner.acquire with 0 joins the holder for ever",
            src.contains("WAKE_LISTENING, null, 0L"))
        assertTrue("the wake listener has no real timeout", src.contains("WAKE_LISTENING, null, 800L"))
    }

    @Test
    fun a_reply_waits_for_the_temporary_mute_instead_of_starting_inside_it() {
        val speech = read("app/src/main/java/com/builder/htmlapp/speech/NovaSpeech.java")
        val prepared = speech.substringAfter("setOnPreparedListener").substringBefore("setOnCompletionListener")
        assertTrue("a chunk starts without waiting for the mute to be lifted", prepared.contains("startWhenAudible("))
        assertFalse("a chunk starts inside the temporary mute", prepared.contains("mp.start()"))
        assertTrue("the media mute is never read", speech.contains("mediaMuted()"))
    }

    @Test
    fun the_service_does_not_call_audio_apis_it_has_no_permission_for() {
        /* setMode and setSpeakerphoneOn need MODIFY_AUDIO_SETTINGS. Without it the platform logs and
           returns - no exception - so a try/catch cannot tell the difference and the code reads as if
           it works. This is the check that keeps that dead code out. */
        val service = read("app/src/main/java/com/builder/htmlapp/voice/VoiceService.kt")
        assertFalse("the service sets the audio mode without MODIFY_AUDIO_SETTINGS",
            service.contains("am.mode = AudioManager"))
        assertFalse("the service sets the speakerphone without MODIFY_AUDIO_SETTINGS",
            service.contains("isSpeakerphoneOn ="))
        val manifest = read("app/src/main/AndroidManifest.xml")
        assertFalse("the manifest now asks for MODIFY_AUDIO_SETTINGS; this test has to change with it",
            manifest.contains("MODIFY_AUDIO_SETTINGS"))
    }

    @Test
    fun the_engine_decides_the_language_instead_of_being_told_one() {
        val src = read("app/src/main/java/com/builder/htmlapp/voice/VoiceSpeaker.kt")
        assertFalse("the language is assigned without looking at the answer",
            src.contains("engine?.language = lang"))
        assertTrue("setLanguage's answer is never checked", src.contains("e.setLanguage(loc)"))
        assertTrue("a failed engine is never retried", src.contains("retryInit()"))
    }
}
