package com.builder.htmlapp.engine.chat

import com.builder.htmlapp.engine.keys.RawPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** الشخصية من البوت: القراءة، الحفظ بالنسخة، والتحديث لما النسخة تتغيّر. */
class PersonaSourceTest {

    private class Prefs : RawPrefs {
        val map = HashMap<String, String>()
        var writes = 0
        override fun get(key: String): String? = map[key]
        override fun put(key: String, value: String) {
            writes++
            map[key] = value
        }
        override fun remove(key: String) {
            map.remove(key)
        }
    }

    private class Http(var reply: Pair<Int, String> = 200 to good()) {
        val calls = ArrayList<String>()
        fun send(method: String, url: String, body: String?): Pair<Int, String> {
            calls.add(url)
            return reply
        }
    }

    private companion object {
        fun good(version: String = "nova-persona-1", text: String = "إنت نوفا، بتتكلم مصري.") =
            "{\"ok\":true,\"version\":\"" + version + "\",\"persona\":\"" + text + "\"," +
                "\"notes\":[\"قصير\",\"مصري\"],\"passage_rules\":\"من المقاطع بس\"}"
    }

    @Test
    fun thePersonaComesBackWithItsVersionAndRules() {
        val http = Http()
        val p = PersonaClient("https://q.example/", "T", http::send).fetch()!!
        assertEquals("nova-persona-1", p.version)
        assertTrue(p.persona.contains("مصري"))
        assertEquals(listOf("قصير", "مصري"), p.notes)
        assertEquals("من المقاطع بس", p.passageRules)
        assertTrue(http.calls[0], http.calls[0].contains("/persona?token=T"))
    }

    @Test
    fun aRefusedOrEmptyAnswerIsNoPersona() {
        assertNull(PersonaClient("https://q.example", "T", Http(403 to "{}")::send).fetch())
        assertNull(PersonaClient("https://q.example", "T", Http(200 to "{\"ok\":true,\"persona\":\"  \"}")::send).fetch())
        assertNull(PersonaClient("https://q.example", "", Http()::send).fetch())
    }

    @Test
    fun theFirstFetchIsStored() {
        val prefs = Prefs()
        val cache = PersonaCache(prefs)
        assertNull(cache.current())
        assertTrue(cache.store(PersonaClient("https://q.example", "T", Http()::send).fetch()!!))
        assertEquals("nova-persona-1", cache.current()!!.version)
    }

    @Test
    fun theSameVersionIsNotWrittenAgain() {
        val prefs = Prefs()
        val cache = PersonaCache(prefs)
        cache.store(RemotePersona("v1", "نص", emptyList(), ""))
        val writes = prefs.writes
        assertTrue("مفيش كتابة تانية", !cache.store(RemotePersona("v1", "نص", emptyList(), "")))
        assertEquals(writes, prefs.writes)
    }

    @Test
    fun aNewVersionReplacesTheText() {
        val prefs = Prefs()
        val cache = PersonaCache(prefs)
        cache.store(RemotePersona("v1", "النص القديم", emptyList(), ""))
        assertTrue(cache.store(RemotePersona("v2", "النص الجديد", emptyList(), "")))
        assertEquals("النص الجديد", cache.current()!!.persona)
        assertEquals("v2", cache.current()!!.version)
    }

    @Test
    fun aBrokenCacheIsNotAPersona() {
        val prefs = Prefs()
        prefs.map[PersonaCache.KEY] = "مش JSON"
        assertNull(PersonaCache(prefs).current())
    }

    @Test
    fun theBotTextWinsAndTheLocalTextIsTheFallback() {
        assertEquals("نص البوت", PersonaPick.pick("نص البوت", "نص التطبيق"))
        assertEquals("نص التطبيق", PersonaPick.pick(null, "نص التطبيق"))
        assertEquals("نص التطبيق", PersonaPick.pick("   ", "نص التطبيق"))
    }
}
