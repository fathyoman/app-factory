package com.builder.htmlapp.engine.queue

import com.builder.htmlapp.engine.keys.RawPrefs
import com.builder.htmlapp.engine.keys.SecretBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** الاقتران: التوكن بيتحفظ مشفّر، والكود الغلط مايحفظش حاجة. */
class DevicePairingTest {

    private class FakePrefs : RawPrefs {
        val map = HashMap<String, String>()
        override fun get(key: String): String? = map[key]
        override fun put(key: String, value: String) {
            map[key] = value
        }
        override fun remove(key: String) {
            map.remove(key)
        }
    }

    /** مشفّر بالشكل اللي بنتأكد بيه إن اللي في الـprefs مش التوكن نفسه. */
    private class FakeBox(var broken: Boolean = false) : SecretBox {
        override fun seal(plain: String): String {
            if (broken) throw IllegalStateException("الكيستور مش متاح")
            return "S:" + plain.reversed()
        }
        override fun open(sealed: String): String? =
            if (sealed.startsWith("S:")) sealed.removePrefix("S:").reversed() else null
    }

    private class Http(var reply: Pair<Int, String> = 200 to "{\"ok\":true,\"token\":\"T1\"}") {
        val calls = ArrayList<Pair<String, String?>>()
        fun send(method: String, url: String, body: String?): Pair<Int, String> {
            calls.add(url to body)
            return reply
        }
    }

    private fun pairing(prefs: FakePrefs, http: Http, box: FakeBox = FakeBox()) = DevicePairing(
        prefs, box,
        { base, token -> CommandQueueClient(base, token, http::send) }
    )

    @Test
    fun aGoodCodeStoresTheTokenSealed() {
        val prefs = FakePrefs()
        val http = Http()
        val msg = pairing(prefs, http).pair("1234")
        assertTrue(msg, msg.contains("اتقرن"))
        val stored = prefs.map[DevicePairing.KEY_TOKEN]
        assertTrue("التوكن مخزّن", stored != null && stored.isNotEmpty())
        assertTrue("مش باين زي ما هو", stored != "T1" && !stored!!.contains("T1"))
        assertEquals("T1", pairing(prefs, http).token())
    }

    @Test
    fun theCodeGoesToPairAndTheTokenComesBack() {
        val http = Http()
        pairing(FakePrefs(), http).pair("  1234 ")
        assertEquals(1, http.calls.size)
        assertTrue(http.calls[0].first.endsWith("/pair"))
        assertEquals("{\"code\":\"1234\"}", http.calls[0].second)
    }

    @Test
    fun aRefusedCodeSavesNothing() {
        val prefs = FakePrefs()
        val http = Http(403 to "{\"ok\":false,\"error\":\"bad_or_expired_code\"}")
        val msg = pairing(prefs, http).pair("0000")
        assertTrue(msg, msg.contains("الكود غلط"))
        assertNull(prefs.map[DevicePairing.KEY_TOKEN])
        assertTrue(!pairing(prefs, http).state().paired)
    }

    @Test
    fun aTokenThatWillNotOpenIsNotAPairing() {
        val prefs = FakePrefs()
        prefs.map[DevicePairing.KEY_TOKEN] = "حاجة مش من عندنا"
        val st = pairing(prefs, Http()).state()
        assertTrue(!st.paired)
        assertTrue(st.why.contains("مافتحش"))
    }

    @Test
    fun sealingThatFailsDoesNotStoreAPlainToken() {
        val prefs = FakePrefs()
        val msg = pairing(prefs, Http(), FakeBox(broken = true)).pair("1234")
        assertNull("مفيش توكن محفوظ", prefs.map[DevicePairing.KEY_TOKEN])
        assertTrue(msg, msg.contains("ماحفظش"))
    }

    @Test
    fun theSocketUrlIsTheSameBotOnWss() {
        val prefs = FakePrefs()
        val p = pairing(prefs, Http())
        p.pair("1234")
        val url = p.socketUrl()!!
        assertTrue(url, url.startsWith("wss://nova-bot.nova-fathy1995.workers.dev/device/socket?token="))
        assertTrue(url, url.endsWith("T1"))
    }

    @Test
    fun aTokenFromTheOneTapFlowIsStoredSealed() {
        val prefs = FakePrefs()
        val p = pairing(prefs, Http())
        assertTrue(p.storeToken("ab12".repeat(12)))
        val stored = prefs.map[DevicePairing.KEY_TOKEN]!!
        assertTrue("مش باين زي ما هو", !stored.contains("ab12"))
        assertEquals("ab12".repeat(12), p.token())
        assertTrue(p.state().paired)
    }

    @Test
    fun aBlankTokenIsNotStored() {
        val prefs = FakePrefs()
        assertTrue(!pairing(prefs, Http()).storeToken("   "))
        assertNull(prefs.map[DevicePairing.KEY_TOKEN])
    }

    @Test
    fun forgettingRemovesTheToken() {
        val prefs = FakePrefs()
        val p = pairing(prefs, Http())
        p.pair("1234")
        assertTrue(p.forget().contains("اتفصل"))
        assertNull(p.token())
        assertTrue(!p.state().paired)
    }
}
