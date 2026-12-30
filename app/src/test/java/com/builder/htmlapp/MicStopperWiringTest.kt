package com.builder.htmlapp

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every capture that takes the microphone from [com.builder.htmlapp.engine.asr.MicOwner] has to say
 * how it can be stopped.
 *
 * Without that hook the owner can only name a stuck holder: the next caller waits out its whole
 * timeout and is told "the microphone is busy" while the holder is still reading. Only the live
 * session in MainActivity registered one, so with the always-listening service on (it holds the mic
 * in WakeVad.START_MS windows) the chat mic failed almost every time. These are source checks on
 * purpose: the classes need AudioRecord and a Service, and the wiring is what went wrong.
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
    fun every_capture_that_takes_the_microphone_says_how_to_stop_it() {
        val files = listOf(
            "app/src/main/java/com/builder/htmlapp/voice/VoiceService.kt",
            "app/src/main/java/com/builder/htmlapp/engine/asr/AsrBridge.kt",
            "app/src/main/java/com/builder/htmlapp/see/SeeWithMeService.kt",
            "app/src/main/java/com/builder/htmlapp/share/FloatingShareService.kt"
        )
        for (f in files) {
            val src = read(f)
            assertTrue("$f never takes the microphone", src.contains("MicOwner.acquire("))
            assertTrue("$f takes the microphone but never registers how to stop it", src.contains("MicOwner.onStopRequested("))
        }
    }

    @Test
    fun the_recogniser_gives_the_token_back_and_stops_reading_before_it_lets_go() {
        val src = read("app/src/main/java/com/builder/htmlapp/engine/asr/AsrBridge.kt")
        assertTrue("a recorder that fails to open leaves the token behind",
            src.contains("MicOwner.release(TOKEN, \"recorder-not-initialised\")"))
        assertTrue("the stop hook is never cleared", src.contains("MicOwner.clearStopRequested(TOKEN)"))
        assertTrue("cancel hands the mic over while the recorder may still be read",
            src.contains("if (!stillReading)"))
        assertFalse("a failing read spins the capture loop again", src.contains("if (n <= 0) continue"))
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
    fun the_reply_goes_to_the_loudspeaker_and_waits_for_the_temporary_mute() {
        val service = read("app/src/main/java/com/builder/htmlapp/voice/VoiceService.kt")
        assertTrue("the loudspeaker is never switched on for the reply",
            service.contains("am.isSpeakerphoneOn = true"))
        assertTrue("the loudspeaker is never put back", service.contains("am.isSpeakerphoneOn = speakerBefore"))
        assertTrue("an older reply's watchdog can still cut a newer one", service.contains("if (g != speakGen)"))

        val speech = read("app/src/main/java/com/builder/htmlapp/speech/NovaSpeech.java")
        val prepared = speech.substringAfter("setOnPreparedListener").substringBefore("setOnCompletionListener")
        assertTrue("a chunk starts without waiting for the mute to be lifted",
            prepared.contains("startWhenAudible("))
        assertFalse("a chunk starts inside the temporary mute", prepared.contains("mp.start()"))
        assertTrue("the media mute is never read", speech.contains("mediaMuted()"))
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
