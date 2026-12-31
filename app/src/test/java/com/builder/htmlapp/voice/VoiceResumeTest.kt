package com.builder.htmlapp.voice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class VoiceResumeTest {

    /* العلامة المحفوظة افتراضيها false، فـ«عمره ما فعّل» = chosenOn false. */
    @Test
    fun neverEnabledNeverStarts() {
        assertFalse(VoiceResume.shouldStart(chosenOn = false, running = false, micGranted = true))
        assertTrue(service().contains("getBoolean(KEY_ON, false)"))
    }

    @Test
    fun enabledThenTurnedOffStaysOff() {
        val text = service()
        /* الإيقاف من المفتاح أو الشات (stop) ومن زرار الإشعار (ACTION_STOP) بيكتبوا false. */
        val stop = text.substring(text.indexOf("fun stop(c: Context)"), text.indexOf("fun onBoot("))
        assertTrue(stop.contains("putBoolean(KEY_ON, false)"))
        val command = text.substring(text.indexOf("ACTION_STOP == intent.action"), text.indexOf("putBoolean(KEY_ON, true)"))
        assertTrue(command.contains("putBoolean(KEY_ON, false)"))
        assertFalse(VoiceResume.shouldStart(chosenOn = false, running = false, micGranted = true))
    }

    @Test
    fun enabledAndStillOnComesBackWhenTheAppOpens() {
        assertTrue(VoiceResume.shouldStart(chosenOn = true, running = false, micGranted = true))
        assertTrue(service().contains("VoiceResume.shouldStart(isOn(c), alive, mic)"))
    }

    @Test
    fun nothingStartsWhileRunningOrWithoutTheMic() {
        assertFalse(VoiceResume.shouldStart(chosenOn = true, running = true, micGranted = true))
        assertFalse(VoiceResume.shouldStart(chosenOn = true, running = false, micGranted = false))
    }

    private fun service() = source("app/src/main/java/com/builder/htmlapp/voice/VoiceService.kt")

    private fun source(path: String): String {
        var d = File("").absoluteFile
        while (d.parentFile != null && !File(d, "gradle.properties").exists()) d = d.parentFile
        return File(d, path).readText()
    }

    @Test
    fun openingTheAppAsksTheServiceToResume() {
        val bridge = source("app/src/main/java/com/builder/htmlapp/voice/VoiceBridge.kt")
        assertTrue(bridge.contains("registerActivityLifecycleCallbacks"))
        assertTrue(bridge.contains("VoiceService.resumeIfWanted(act)"))
    }

    @Test
    fun theChatCommandTrustsTheRunningServiceNotTheSavedChoice() {
        val bridge = source("app/src/main/java/com/builder/htmlapp/voice/VoiceBridge.kt")
        val start = bridge.substring(bridge.indexOf("fun start(): Boolean"), bridge.indexOf("fun stop()"))
        assertTrue(start.contains("VoiceService.isRunning()"))
        assertFalse(start.contains("VoiceService.isOn("))
    }
}
