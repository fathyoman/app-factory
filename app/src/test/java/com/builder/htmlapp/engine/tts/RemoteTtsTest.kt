package com.builder.htmlapp.engine.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** عقد /voice/current و/tts: الاسم، البايتات، والأخطاء. */
class RemoteTtsTest {

    private class Http(var reply: Pair<Int, ByteArray> = 200 to ByteArray(0)) {
        val calls = ArrayList<Triple<String, String, String?>>()
        fun send(method: String, url: String, body: String?): Pair<Int, ByteArray> {
            calls.add(Triple(method, url, body))
            return reply
        }
    }

    private val voiceJson = ("{\"ok\":true,\"voice\":\"ar-SY-AmanyNeural\",\"rate\":96,\"format\":\"audio/mpeg\"," +
        "\"sample_rate\":24000,\"engine\":\"edge\",\"max_chars\":1200}").toByteArray()

    private fun client(http: Http, token: String = "T") = RemoteTtsClient("https://q.example/", token, http::send)

    @Test
    fun theCurrentVoiceComesBackWithItsSettings() {
        val http = Http(200 to voiceJson)
        val v = client(http).voice()!!
        assertEquals("ar-SY-AmanyNeural", v.name)
        assertEquals(96, v.rate)
        assertEquals("audio/mpeg", v.format)
        assertEquals(24000, v.sampleRate)
        assertEquals(1200, v.maxChars)
        assertEquals("GET", http.calls[0].first)
        assertTrue(http.calls[0].second, http.calls[0].second.contains("/voice/current?token=T"))
    }

    @Test
    fun aVoiceWithoutANameIsNotAVoice() {
        assertNull(client(Http(200 to "{\"ok\":true,\"rate\":96}".toByteArray())).voice())
        assertNull(client(Http(403 to "{\"ok\":false}".toByteArray())).voice())
    }

    @Test
    fun theAudioBytesComeBackUntouched() {
        /* بايتات mp3 حقيقية الشكل: 0xFF 0xFB مش نص UTF-8 سليم، وده بالظبط اللي بيتخرّب لو
           اتقرا كنص. */
        val mp3 = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x00, 0x2A, 0x7F)
        val http = Http(200 to mp3)
        val r = client(http).speak("إزيك")
        assertTrue(r is RemoteTtsClient.Speech.Audio)
        val a = r as RemoteTtsClient.Speech.Audio
        assertTrue("البايتات زي ما هي", a.bytes.contentEquals(mp3))
        assertEquals("audio/mpeg", a.format)
    }

    @Test
    fun theRequestCarriesTheTokenAndTheTextAndNoVoice() {
        val http = Http(200 to byteArrayOf(1, 2, 3))
        client(http).speak("  إزيك يا فا  ")
        assertEquals("POST", http.calls[0].first)
        assertTrue(http.calls[0].second.endsWith("/tts"))
        val body = http.calls[0].third ?: ""
        assertTrue(body, body.contains("\"token\":\"T\""))
        assertTrue(body, body.contains("\"text\":\"إزيك يا فا\""))
        assertTrue("الصوت مش في الطلب", !body.contains("voice"))
    }

    @Test
    fun textOverTheCapIsRefusedBeforeTheNetworkWithTooLong() {
        val http = Http()
        val r = client(http).speak("ا".repeat(1300))
        assertTrue(r is RemoteTtsClient.Speech.Failed)
        assertTrue((r as RemoteTtsClient.Speech.Failed).tooLong)
        assertEquals(0, http.calls.size)
    }

    @Test
    fun anEmptyTextNeverGoesOut() {
        val http = Http()
        assertTrue(client(http).speak("   ") is RemoteTtsClient.Speech.Failed)
        assertEquals(0, http.calls.size)
    }

    @Test
    fun aRefusedTokenSaysSo() {
        val r = client(Http(403 to "{\"ok\":false,\"error\":\"unauthorized\"}".toByteArray())).speak("إزيك")
        assertTrue(r is RemoteTtsClient.Speech.Failed)
        assertTrue((r as RemoteTtsClient.Speech.Failed).unauthorized)
    }

    @Test
    fun aRejectedBodyKeepsTheServersReason() {
        val r = client(Http(400 to "{\"ok\":false,\"error\":\"empty text\"}".toByteArray())).speak("إزيك")
        assertTrue(r is RemoteTtsClient.Speech.Failed)
        assertTrue((r as RemoteTtsClient.Speech.Failed).why.contains("empty text"))
    }

    @Test
    fun a200WithNoBytesIsAFailureNotSilence() {
        assertTrue(client(Http(200 to ByteArray(0))).speak("إزيك") is RemoteTtsClient.Speech.Failed)
    }

    @Test
    fun aDeadConnectionIsAFailure() {
        val r = client(Http(0 to ByteArray(0))).speak("إزيك")
        assertTrue((r as RemoteTtsClient.Speech.Failed).why.contains("اتصال"))
    }

    @Test
    fun longRepliesAreSplitAtSentenceEndsUnderTheCap() {
        val one = "ده أول جملة. ".repeat(40)
        val two = "وده تاني جملة؟ ".repeat(40)
        val parts = TtsText.splitSentences(one + two, 1200)
        assertTrue("أكتر من حتة", parts.size > 1)
        for (p in parts) {
            assertTrue("كل حتة تحت السقف: " + p.length, p.length <= 1200)
        }
        assertTrue("الترتيب محفوظ", parts[0].contains("أول"))
    }
}
