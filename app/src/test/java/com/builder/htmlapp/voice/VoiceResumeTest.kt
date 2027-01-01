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

    /* Service مابيشتغلش على الـJVM، فالفحص على ترتيب السطور زي VoiceServiceOrderTest. */
    @Test
    fun aFailedStartNeverRecordsAnEnable() {
        val text = service()
        val command = text.substring(text.indexOf("override fun onStartCommand("), text.indexOf("private fun foreground("))
        val write = "putBoolean(KEY_ON, true)"
        assertTrue("one writer of true", text.indexOf(write) == text.lastIndexOf(write))
        val saved = command.indexOf(write)
        assertTrue(saved > command.indexOf("checkSelfPermission(Manifest.permission.RECORD_AUDIO)"))
        assertTrue(saved > command.indexOf("val refused = foreground()"))
        val refusedBranch = command.substring(command.indexOf("if (refused != null)"), command.indexOf("startLoop()"))
        assertTrue("a refused start must return before the write", refusedBranch.contains("return START_NOT_STICKY"))
        assertTrue(saved > command.indexOf("startLoop()"))
        assertTrue("any refused start still offers the tap", refusedBranch.contains("postTapToStart(this)"))
    }

    @Test
    fun aFailedStartTakesItsListeningNotificationWithIt() {
        val text = service()
        val shutdown = text.substring(text.indexOf("private fun shutdown()"), text.indexOf("override fun onDestroy()"))
        assertTrue("shutdown cancels the listening notification", shutdown.contains("cancel(NOTIF_ID)"))
        val command = text.substring(text.indexOf("override fun onStartCommand("), text.indexOf("private fun foreground("))
        val refused = command.substring(command.indexOf("if (refused != null)"), command.indexOf("startLoop()"))
        assertTrue("a refused start shuts down instead of leaving the note up", refused.contains("shutdown()"))
    }

    @Test
    fun theTapToStartNoteDoesNotBuzzOnEveryOpen() {
        val text = service()
        val post = text.substring(text.indexOf("private fun postTapToStart("), text.indexOf("private fun channel("))
        assertTrue("every resume attempt alerts again", post.contains("setOnlyAlertOnce(true)"))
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
