package com.builder.htmlapp.voice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class VoiceResumeTest {

    @Test
    fun aDeadServiceTheOwnerTurnedOnComesBack() {
        assertTrue(VoiceResume.shouldStart(chosenOn = true, running = false, micGranted = true))
    }

    @Test
    fun nothingStartsWhenOffRunningOrWithoutTheMic() {
        assertFalse(VoiceResume.shouldStart(chosenOn = false, running = false, micGranted = true))
        assertFalse(VoiceResume.shouldStart(chosenOn = true, running = true, micGranted = true))
        assertFalse(VoiceResume.shouldStart(chosenOn = true, running = false, micGranted = false))
    }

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
