package com.builder.htmlapp.engine.queue

import java.io.IOException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * السوكت: إطار أمر بيبقى أمر، والـping بيترد عليه، واللي يقع بيرجع بولينج، والبلاغ بيمشي على
 * السوكت ومعاه ack — ولو مفيش ack بيرجع HTTP.
 */
class SocketSourceTest {

    private class FakeLink : WsLink {
        val script = ArrayList<WsFrame>()
        val written = ArrayList<WsFrame>()
        var connects = 0
        var failConnect = false
        var readFails = false
        var closed = 0

        override fun connect() {
            connects++
            if (failConnect) throw IOException("مفيش نت")
        }

        override fun read(): WsFrame {
            if (readFails) throw IOException("السوكت قفل")
            if (script.isEmpty()) throw IOException("خلص اللي في السكربت")
            return script.removeAt(0)
        }

        override fun write(frame: WsFrame) {
            written.add(frame)
        }

        override fun close() {
            closed++
        }
    }

    private class FakePolling : CommandSource {
        var calls = 0
        override fun next(): CommandQueueClient.Pending {
            calls++
            return CommandQueueClient.Pending.Empty
        }
    }

    private class Http {
        val calls = ArrayList<Pair<String, String?>>()
        fun send(method: String, url: String, body: String?): Pair<Int, String> {
            calls.add(url to body)
            return 200 to "{\"ok\":true}"
        }
        fun results(): List<String> = calls.filter { it.first.endsWith("/result") }.map { it.second ?: "" }
    }

    private var now = 0L

    private fun commandFrame(
        id: Long = 8,
        text: String = "افتح الكاميرا",
        type: String = "",
        query: String? = null,
        limit: Int = 6,
        destructive: Boolean = false
    ): WsFrame {
        val c = JSONObject().put("id", id).put("type", type).put("text", text).put("destructive", destructive)
        if (query != null) c.put("payload", JSONObject().put("query", query).put("limit", limit))
        return WsFrame.text(JSONObject().put("type", "command").put("command", c).toString())
    }

    private fun ackFrame(id: Long): WsFrame =
        WsFrame.text(JSONObject().put("type", "ack").put("id", id).put("ok", true).toString())

    private fun source(link: FakeLink, http: Http, polling: FakePolling = FakePolling(), alive: Boolean = true) =
        SocketSource(
            open = { link },
            client = CommandQueueClient("https://q.example", "T", http::send),
            fallback = polling,
            clock = { now },
            alive = { alive }
        )

    @Test
    fun aCommandFrameBecomesACommand() {
        val link = FakeLink()
        link.script.add(commandFrame(id = 8, text = "افتح الكاميرا"))
        val p = source(link, Http()).next()
        assertTrue(p is CommandQueueClient.Pending.One)
        val c = (p as CommandQueueClient.Pending.One).command
        assertEquals(8L, c.id)
        assertEquals("افتح الكاميرا", c.text)
        assertEquals(1, link.connects)
    }

    @Test
    fun aSearchBooksFrameKeepsItsQueryAndLimit() {
        val link = FakeLink()
        link.script.add(commandFrame(id = 9, text = "", type = "search_books", query = "التوبة", limit = 4))
        val p = source(link, Http()).next() as CommandQueueClient.Pending.One
        assertEquals("search_books", p.command.type)
        assertEquals("التوبة", p.command.query)
        assertEquals(4, p.command.limit)
        assertEquals("السؤال هو النص لما مفيش نص", "التوبة", p.command.text)
    }

    @Test
    fun aPingIsAnsweredAndTheCommandStillArrives() {
        val link = FakeLink()
        link.script.add(WsFrame.ping())
        link.script.add(commandFrame())
        val p = source(link, Http()).next()
        assertTrue(p is CommandQueueClient.Pending.One)
        assertEquals(WsFrame.PONG, link.written[0].opcode)
    }

    @Test
    fun theKeepalivePingGetsAPongAndTheCommandStillArrives() {
        val link = FakeLink()
        link.script.add(WsFrame.text("{\"type\":\"ping\"}"))
        link.script.add(commandFrame(id = 11))
        val p = source(link, Http()).next() as CommandQueueClient.Pending.One
        assertEquals(11L, p.command.id)
        assertEquals("{\"type\":\"pong\"}", link.written[0].text())
        assertEquals(WsFrame.TEXT, link.written[0].opcode)
    }

    @Test
    fun aSocketThatWillNotOpenFallsBackToPollingAndWaitsBeforeRetrying() {
        val link = FakeLink()
        link.failConnect = true
        val http = Http()
        val polling = FakePolling()
        val s = source(link, http, polling)

        assertTrue(s.next() is CommandQueueClient.Pending.Empty)
        assertEquals(1, polling.calls)

        /* نفس اللحظة: مفيش محاولة اتصال تانية (الانتظار المضاعف)، بس السؤال لسه بيمشي. */
        assertTrue(s.next() is CommandQueueClient.Pending.Empty)
        assertEquals(1, link.connects)
        assertEquals(2, polling.calls)

        /* بعد الانتظار: بيحاول تاني. */
        now += SocketSource.MIN_BACKOFF
        s.next()
        assertEquals(2, link.connects)
    }

    @Test
    fun aSocketThatDropsMidReadFallsBackAndReconnectsLater() {
        val link = FakeLink()
        link.readFails = true
        val polling = FakePolling()
        val s = source(link, Http(), polling)

        assertTrue(s.next() is CommandQueueClient.Pending.Empty)
        assertEquals(1, polling.calls)
        assertTrue("الحالة بتقول بولينج", s.state.contains("بولينج"))

        now += SocketSource.MIN_BACKOFF
        s.next()
        assertEquals(2, link.connects)
    }

    @Test
    fun theResultGoesOverTheSocketWhenTheAckArrives() {
        val link = FakeLink()
        link.script.add(commandFrame(id = 8))
        link.script.add(ackFrame(8))
        val http = Http()
        val s = source(link, http)
        /* الأمر جه على السوكت، فالبلاغ بيرجع على نفس الاتصال. */
        val p = s.next() as CommandQueueClient.Pending.One
        assertTrue(s.report(p.command.id, true, "اتنفّذ"))
        val sent = link.written.last().text()
        assertTrue(sent.contains("\"type\":\"result\""))
        assertTrue(sent.contains("\"id\":8"))
        assertTrue("مفيش HTTP لما الـack وصل", http.results().isEmpty())
    }

    @Test
    fun aResultWithoutAnAckStillGoesOverHttp() {
        val link = FakeLink()
        link.script.add(commandFrame(id = 8))
        val http = Http()
        val s = source(link, http)
        s.next()
        /* مفيش ack في السكربت: القراءة بترمي، فالبلاغ بيمشي HTTP عشان مايضيعش. */
        assertTrue(s.report(8, false, "فشل"))
        assertEquals(1, http.results().size)
        assertTrue(http.results()[0].contains("\"id\":8"))
    }

    @Test
    fun aCommandThatArrivesWhileReportingIsNotLost() {
        val link = FakeLink()
        link.script.add(commandFrame(id = 9, text = "أمر جه في نص البلاغ"))
        link.script.add(ackFrame(8))
        val s = source(link, Http())
        assertTrue(s.report(8, true, "اتنفّذ"))
        val p = s.next() as CommandQueueClient.Pending.One
        assertEquals(9L, p.command.id)
    }

    @Test
    fun aStoppedSourceDoesNothing() {
        val link = FakeLink()
        link.script.add(commandFrame())
        val s = source(link, Http(), alive = false)
        assertTrue(s.next() is CommandQueueClient.Pending.Failed)
        assertEquals(0, link.connects)
    }
}
