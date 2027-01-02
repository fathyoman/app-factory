package com.builder.htmlapp.engine.queue

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * عقد الطابور زي ما البوت بناه: اقتران، سحب، بلاغ، ذاكرة مشتركة، وصوت.
 *
 * كل نداء بيتسجل، فالتست بيقيس الشكل اللي بيطلع من التطبيق مش نيته.
 */
class CommandQueueClientTest {

    private class Fake {
        val calls = ArrayList<Triple<String, String, String?>>()
        var answer: (String, String) -> Pair<Int, String> = { _, _ -> 200 to "{}" }
        fun http(method: String, url: String, body: String?): Pair<Int, String> {
            calls.add(Triple(method, url, body))
            return answer(method, url)
        }
    }

    private fun client(f: Fake, token: String = "T0KEN") =
        CommandQueueClient("https://nova-bot.example", token, f::http)

    // ---------- ١) الاقتران ----------

    @Test
    fun pairingStoresTheTokenTheServerReturned() {
        val f = Fake()
        f.answer = { _, _ -> 200 to "{\"ok\":true,\"token\":\"48hex\"}" }
        val r = client(f).pair(" 123456 ")
        assertTrue(r is CommandQueueClient.Paired.Ok)
        assertEquals("48hex", (r as CommandQueueClient.Paired.Ok).token)
        assertEquals("POST", f.calls[0].first)
        assertTrue(f.calls[0].second.endsWith("/pair"))
        assertEquals("{\"code\":\"123456\"}", f.calls[0].third)
    }

    @Test
    fun aBadOrExpiredCodeIsARefusalNotAFailure() {
        val f = Fake()
        f.answer = { _, _ -> 403 to "{\"ok\":false,\"error\":\"bad_or_expired_code\"}" }
        val r = client(f).pair("000000")
        assertTrue(r is CommandQueueClient.Paired.Refused)
        assertEquals("bad_or_expired_code", (r as CommandQueueClient.Paired.Refused).error)
    }

    // ---------- ٢) السحب ----------

    @Test
    fun aPendingCommandCarriesItsIdTextAndDestructiveFlag() {
        val f = Fake()
        f.answer = { _, _ -> 200 to "{\"ok\":true,\"command\":{\"id\":12,\"text\":\"افتح الكاميرا\",\"destructive\":false}}" }
        val p = client(f).pending()
        assertTrue(p is CommandQueueClient.Pending.One)
        val c = (p as CommandQueueClient.Pending.One).command
        assertEquals(12L, c.id)
        assertEquals("افتح الكاميرا", c.text)
        assertTrue(!c.destructive)
        assertTrue("التوكن لازم يتبعت في النداء: " + f.calls[0].second, f.calls[0].second.contains("token=T0KEN"))
    }

    @Test
    fun noCommandIsNotAnError() {
        val f = Fake()
        f.answer = { _, _ -> 200 to "{\"ok\":true,\"command\":null}" }
        assertTrue(client(f).pending() is CommandQueueClient.Pending.Empty)
    }

    @Test
    fun aRejectedTokenIsUnauthorizedNotEmpty() {
        val f = Fake()
        f.answer = { _, _ -> 403 to "{\"ok\":false,\"error\":\"unauthorized\"}" }
        val p = client(f).pending()
        assertTrue(p is CommandQueueClient.Pending.Unauthorized)
        assertEquals("unauthorized", (p as CommandQueueClient.Pending.Unauthorized).error)
    }

    @Test
    fun aTypedSearchBooksCommandIsParsedFromTheText() {
        val f = Fake()
        f.answer = { _, _ ->
            200 to "{\"ok\":true,\"command\":{\"id\":7,\"text\":\"{\\\"type\\\":\\\"search_books\\\",\\\"query\\\":\\\"التوبة\\\",\\\"limit\\\":4}\",\"destructive\":false}}"
        }
        val c = (client(f).pending() as CommandQueueClient.Pending.One).command
        assertEquals("search_books", c.type)
        assertEquals("التوبة", c.query)
        assertEquals(4, c.limit)
    }

    // ---------- ٣) البلاغ ----------

    @Test
    fun theResultCarriesTheIdAndIsCutAtTheCap() {
        val f = Fake()
        f.answer = { _, _ -> 200 to "{\"ok\":true}" }
        val long = "x".repeat(5000)
        assertTrue(client(f).result(12, true, long))
        val body = f.calls[0].third!!
        assertTrue(body, body.contains("\"id\":12"))
        assertTrue(body, body.contains("\"ok\":true"))
        assertTrue("الرد لازم يتقص عند ٣٠٠٠: " + body.length, body.length < 4000)
    }

    @Test
    fun aFailedExecutionIsReportedToo() {
        val f = Fake()
        f.answer = { _, _ -> 200 to "{\"ok\":true}" }
        client(f).result(12, false, "وقعت")
        assertTrue(f.calls[0].third!!.contains("\"ok\":false"))
    }

    // ---------- ٤/٥) الذاكرة المشتركة ----------

    @Test
    fun anAppTurnIsPostedWithItsRole() {
        val f = Fake()
        f.answer = { _, _ -> 200 to "{\"ok\":true}" }
        assertTrue(client(f).appTurn("user", "ازيك"))
        val body = f.calls[0].third!!
        assertTrue(body, body.contains("\"role\":\"user\"") && body.contains("\"text\":\"ازيك\""))
        assertTrue("التوكن جوه الجسم: " + body, body.contains("\"token\":\"T0KEN\""))
    }

    @Test
    fun aRoleOtherThanUserOrAssistantIsNotSent() {
        val f = Fake()
        assertTrue(!client(f).appTurn("system", "x"))
        assertTrue(f.calls.isEmpty())
    }

    @Test
    fun theContextLimitIsClampedToSixty() {
        val f = Fake()
        f.answer = { _, _ -> 200 to "{\"ok\":true,\"memory\":[],\"notes\":[]}" }
        assertTrue(client(f).appContext(500) != null)
        assertTrue("الحد لازم يتقفل عند ٦٠: " + f.calls[0].second, f.calls[0].second.contains("limit=60"))
    }

    // ---------- ٦) الصوت ----------

    @Test
    fun theVoiceComesFromTheServerNotFromTheApp() {
        val f = Fake()
        f.answer = { _, _ -> 200 to "{\"ok\":true,\"voice\":{\"id\":\"ar-EG-SalmaNeural\"}}" }
        val v = client(f).voiceCurrent()
        assertTrue(v != null && v.contains("ar-EG-SalmaNeural"))
        assertTrue(f.calls[0].second.contains("/voice/current"))
    }
}
