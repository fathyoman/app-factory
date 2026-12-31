package com.builder.htmlapp.voice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class VoiceResumeTest {

    @Test
    fun aDeadServiceTheOwnerTurnedOnComesBack() {
        assertTrue(VoiceResume.shouldStart(true, running = false, micGranted = true, modelOnDisk = false))
    }

    @Test
    fun anExplicitStopStaysStopped() {
        assertFalse(VoiceResume.shouldStart(false, running = false, micGranted = true, modelOnDisk = true))
    }

    @Test
    fun neverChosenStartsOnlyWhenTheModelIsAlreadyThere() {
        assertTrue(VoiceResume.shouldStart(null, running = false, micGranted = true, modelOnDisk = true))
        assertFalse(VoiceResume.shouldStart(null, running = false, micGranted = true, modelOnDisk = false))
    }

    @Test
    fun nothingStartsWhileRunningOrWithoutTheMic() {
        assertFalse(VoiceResume.shouldStart(true, running = true, micGranted = true, modelOnDisk = true))
        assertFalse(VoiceResume.shouldStart(true, running = false, micGranted = false, modelOnDisk = true))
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
