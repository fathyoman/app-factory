package com.builder.htmlapp.voice

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The order that decides whether the microphone service dies on Android 14.
 *
 * `startForeground(..., FOREGROUND_SERVICE_TYPE_MICROPHONE)` without RECORD_AUDIO throws
 * SecurityException on Android 14 with targetSdk 34. When that call came before the permission
 * check, the service went down and the button looked dead (SeeWithMeService, fixed 24 Dec; the
 * voice service shipped with the same shape). A source scan is the right test here: the failure is
 * about which line runs first, and a JVM test cannot run a Service.
 */
class VoiceServiceOrderTest {

    private fun source(path: String): String {
        var d = File("").absoluteFile
        while (d.parentFile != null && !File(d, "gradle.properties").exists()) d = d.parentFile
        val f = File(d, path)
        assertTrue("$path is missing", f.exists())
        return f.readText()
    }

    private fun bodyOf(text: String, signature: String): String {
        val start = text.indexOf(signature)
        assertTrue("$signature is gone", start >= 0)
        val end = text.indexOf("\n    }\n", start)
        assertTrue("$signature has no end", end > start)
        return text.substring(start, end)
    }

    @Test
    fun theVoiceServiceChecksTheMicPermissionBeforeItClaimsTheMicType() {
        val text = source("app/src/main/java/com/builder/htmlapp/voice/VoiceService.kt")
        val command = bodyOf(text, "override fun onStartCommand(")
        val permission = command.indexOf("RECORD_AUDIO")
        val foreground = command.indexOf("foreground()")
        assertTrue("onStartCommand no longer checks RECORD_AUDIO", permission >= 0)
        assertTrue("onStartCommand no longer starts the foreground service", foreground >= 0)
        assertTrue(
            "the microphone type is claimed before RECORD_AUDIO is checked: Android 14 throws SecurityException here",
            permission < foreground
        )
    }

    @Test
    fun aRefusedForegroundSaysWhy() {
        val text = source("app/src/main/java/com/builder/htmlapp/voice/VoiceService.kt")
        val foreground = bodyOf(text, "private fun foreground(")
        assertTrue("foreground() swallows the reason again", foreground.contains("return null"))
        assertTrue(
            "a background start and a missing permission are told apart",
            foreground.contains("ForegroundServiceStartNotAllowedException") && foreground.contains("SecurityException")
        )
        assertTrue("the refusal has to reach the notification", text.contains("note(refused)"))
    }

    @Test
    fun aHiddenNotificationIsReportedNotAssumed() {
        val text = source("app/src/main/java/com/builder/htmlapp/voice/VoiceService.kt")
        assertTrue("nothing checks POST_NOTIFICATIONS", text.contains("POST_NOTIFICATIONS"))
        assertTrue("the page cannot tell that the notification is hidden", text.contains("o.put(\"notif\""))
    }

    @Test
    fun theScreenReaderKeepsItsOwnGuard() {
        val text = source("app/src/main/java/com/builder/htmlapp/see/SeeWithMeService.kt")
        val command = bodyOf(text, "override fun onStartCommand(")
        val mic = command.indexOf("hasMic()")
        val foreground = command.indexOf("ensureForeground(")
        assertTrue("SeeWithMeService no longer checks the mic permission", mic >= 0)
        assertTrue("SeeWithMeService claims the microphone type before the permission check", mic < foreground)
    }
}
