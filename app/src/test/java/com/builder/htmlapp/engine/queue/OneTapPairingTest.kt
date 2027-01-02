package com.builder.htmlapp.engine.queue

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** الاقتران بدوسة: التذكرة، اللينك، والحالات الأربعة للسؤال. */
class OneTapPairingTest {

    private class Http(var reply: Pair<Int, String> = 200 to "{}") {
        val calls = ArrayList<Triple<String, String, String?>>()
        fun send(method: String, url: String, body: String?): Pair<Int, String> {
            calls.add(Triple(method, url, body))
            return reply
        }
    }

    private fun pairing(http: Http) = OneTapPairing("https://q.example/", http::send)

    private val startJson = "{\"ok\":true,\"pair_token\":\"pt-1\",\"deep_link\":\"https://t.me/prompten4_bot?start=pt-1\"," +
        "\"expires_in\":600,\"poll\":\"GET /pair/status?pair_token=...\"}"

    private val deviceToken = "a".repeat(48)

    @Test
    fun aStartReturnsTheTicketAndTheLink() {
        val http = Http(200 to startJson)
        val r = pairing(http).start()
        assertTrue(r is OneTapPairing.Started.Ok)
        val t = (r as OneTapPairing.Started.Ok).ticket
        assertEquals("pt-1", t.pairToken)
        assertEquals("https://t.me/prompten4_bot?start=pt-1", t.deepLink)
        assertEquals(600, t.expiresIn)
        assertEquals("POST", http.calls[0].first)
        assertTrue(http.calls[0].second.endsWith("/pair/start"))
    }

    @Test
    fun aLinkThatIsNotTelegramIsRefused() {
        val bad = startJson.replace("https://t.me/prompten4_bot?start=pt-1", "https://evil.example/x")
        assertTrue(pairing(Http(200 to bad)).start() is OneTapPairing.Started.Failed)
    }

    @Test
    fun aStartWithoutAPairTokenIsAFailure() {
        assertTrue(pairing(Http(200 to "{\"ok\":true,\"deep_link\":\"https://t.me/b?start=x\"}")).start() is OneTapPairing.Started.Failed)
        assertTrue(pairing(Http(500 to "{}")).start() is OneTapPairing.Started.Failed)
    }

    @Test
    fun pendingKeepsWaiting() {
        val http = Http(200 to "{\"ok\":true,\"pending\":true}")
        assertEquals(OneTapPairing.Status.Pending, pairing(http).status("pt-1"))
        assertTrue(http.calls[0].second.contains("/pair/status?pair_token=pt-1"))
    }

    @Test
    fun aBoundAnswerCarriesTheDeviceToken() {
        val r = pairing(Http(200 to "{\"ok\":true,\"token\":\"" + deviceToken + "\"}")).status("pt-1")
        assertTrue(r is OneTapPairing.Status.Bound)
        assertEquals(deviceToken, (r as OneTapPairing.Status.Bound).token)
    }

    @Test
    fun aTokenThatIsNotTheExpectedShapeIsNotStored() {
        assertTrue(pairing(Http(200 to "{\"ok\":true,\"token\":\"haha\"}")).status("pt-1") is OneTapPairing.Status.Failed)
    }

    @Test
    fun expiredAndUnknownAreTheirOwnStates() {
        assertEquals(OneTapPairing.Status.Expired, pairing(Http(410 to "{}")).status("pt-1"))
        assertEquals(OneTapPairing.Status.Unknown, pairing(Http(404 to "{}")).status("pt-1"))
    }

    @Test
    fun pollingStopsWhenItShould() {
        assertTrue(OneTapPairing.keepPolling(OneTapPairing.Status.Pending))
        assertTrue(OneTapPairing.keepPolling(OneTapPairing.Status.Failed("مفيش اتصال")))
        assertTrue(!OneTapPairing.keepPolling(OneTapPairing.Status.Bound(deviceToken)))
        assertTrue(!OneTapPairing.keepPolling(OneTapPairing.Status.Expired))
        assertTrue(!OneTapPairing.keepPolling(OneTapPairing.Status.Unknown))
    }

    @Test
    fun aDeadConnectionIsAFailureNotABoundToken() {
        assertTrue(pairing(Http(0 to "")).status("pt-1") is OneTapPairing.Status.Failed)
    }

    @Test
    fun theTokenShapeCheckMatchesTheContract() {
        assertTrue(OneTapPairing.looksLikeDeviceToken("ab12".repeat(12)))
        assertTrue(!OneTapPairing.looksLikeDeviceToken("short"))
        assertTrue(!OneTapPairing.looksLikeDeviceToken("z".repeat(48)))
    }
}
