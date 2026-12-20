package com.builder.htmlapp

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The notification text must never leave the phone to become audio.
 *
 * Every adhan, reminder and adhkar body used to be fetched from translate.google.com as a URL and
 * played back from the downloaded mp3, with the system voice only as a fallback. That sent the text of
 * the reminder to a third party every time it rang. The notification path is now local only: the
 * system voice speaks it, and with no Arabic engine it stays silent.
 *
 * The cloud voice in the chat is a different thing: it is a labelled choice, so it is allowed to send
 * the reply text, but the settings screen has to say so. Both halves are checked here.
 */
class NoTextLeavesForAudioTest {

    private fun read(rel: String): String {
        var d = File("").absoluteFile
        while (d.parentFile != null && !File(d, "gradle.properties").exists()) d = d.parentFile
        val f = File(d, rel)
        assertTrue("$rel is missing", f.exists())
        return f.readText()
    }

    @Test
    fun the_notification_path_never_opens_a_connection() {
        val receiver = read("app/src/main/java/com/builder/htmlapp/NotificationReceiver.java")
        assertTrue("the notification audio still names a translation endpoint", !receiver.contains("translate_tts"))
        assertTrue("the notification path still opens a connection", !receiver.contains("openConnection"))
        assertTrue("the notification path still carries a URL", !receiver.contains("https://"))
    }

    @Test
    fun the_notification_is_spoken_by_the_device_engine() {
        val receiver = read("app/src/main/java/com/builder/htmlapp/NotificationReceiver.java")
        val chain = receiver.substring(receiver.indexOf("private static void speakChain"))
        val body = chain.substring(0, chain.indexOf("private static java.util.List<String> chunkText"))
        assertTrue("speakChain no longer uses the device engine: " + body.take(200), body.contains("speakDevice(c, ch)"))
        assertTrue("the device engine is never shut down", receiver.contains("t.shutdown()"))
    }

    @Test
    fun the_cloud_voice_says_that_it_sends_the_text() {
        val page = read("ai-agent/index.html")
        assertTrue("the cloud voice no longer discloses that it sends the reply text",
            page.contains("صوت Gemini السحابي (بمفتاحك) هو الوحيد اللي بيبعت نص الرد لجوجل"))
        assertTrue("the free public endpoint is not mentioned as an option any more",
            !page.contains("translate_tts"))
        assertTrue("the note no longer says the local voices send nothing",
            page.contains("مابيبعتوش أي نص"))
    }
}
