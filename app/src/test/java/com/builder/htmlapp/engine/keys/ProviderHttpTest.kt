package com.builder.htmlapp.engine.keys

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * النداء على شبكة حقيقية: سيرفر محلي بيرد بالكود اللي بنحدده، فالتصنيف والسياسة بيتقاسوا على
 * HTTP فعلي مش على محاكاة. السيرفر مكتوب بـServerSocket عشان com.sun.net.httpserver مش موجود
 * في مسار اختبارات أندرويد.
 */
class ProviderHttpTest {

    private val servers = ArrayList<ServerSocket>()

    private fun serve(code: Int, body: String, retryAfter: String? = null, hits: MutableList<Int>? = null): String {
        val s = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        servers.add(s)
        val t = Thread {
            while (!s.isClosed) {
                val c = try { s.accept() } catch (e: Throwable) { break }
                try { answer(c, code, body, retryAfter, hits) } catch (e: Throwable) { }
            }
        }
        t.isDaemon = true
        t.start()
        return "http://127.0.0.1:" + s.localPort + "/v1"
    }

    private fun answer(c: Socket, code: Int, body: String, retryAfter: String?, hits: MutableList<Int>?) {
        c.use { sock ->
            val input = sock.getInputStream()
            val head = StringBuilder()
            var last = 0
            while (true) {
                val b = input.read()
                if (b < 0) break
                head.append(b.toChar())
                last = (last shl 8) or b
                if (last == 0x0d0a0d0a) break
            }
            val length = Regex("(?i)content-length:\\s*(\\d+)").find(head)?.groupValues?.get(1)?.toInt() ?: 0
            var left = length
            while (left > 0) {
                val n = input.read(ByteArray(minOf(left, 8192)))
                if (n < 0) break
                left -= n
            }
            hits?.add(1)
            val bytes = body.toByteArray(Charsets.UTF_8)
            val out = StringBuilder("HTTP/1.1 " + code + " X\r\n")
            out.append("Content-Type: application/json\r\n")
            if (retryAfter != null) out.append("Retry-After: " + retryAfter + "\r\n")
            out.append("Content-Length: " + bytes.size + "\r\n")
            out.append("Connection: close\r\n\r\n")
            val os = sock.getOutputStream()
            os.write(out.toString().toByteArray(Charsets.UTF_8))
            os.write(bytes)
            os.flush()
        }
    }

    @After
    fun stop() {
        for (s in servers) try { s.close() } catch (t: Throwable) { }
    }

    private fun key(base: String, id: String = "p") =
        ProviderKey(id = id, label = id, baseUrl = base, model = "m", secret = "k", priority = 0)

    private val good = """{"choices":[{"message":{"content":"أهلاً"}}]}"""

    @Test
    fun aGoodAnswerComesBackAsText() {
        val r = ProviderHttp().post(key(serve(200, good)), "{}")
        assertTrue(r.ok)
        assertEquals(200, r.code)
        assertEquals("أهلاً", r.text)
    }

    @Test
    fun aQuotaHitCarriesItsCodeAndRetryAfter() {
        val r = ProviderHttp().post(key(serve(429, "{}", retryAfter = "7")), "{}")
        assertTrue(!r.ok)
        assertEquals(429, r.code)
        assertEquals("7", r.retryAfter)
        assertEquals(Failure.QUOTA, ProviderError.classify(r.code))
        assertEquals(7_000L, ProviderError.retryAfterMs(r.retryAfter, 0L, 60_000L))
    }

    @Test
    fun aRejectedKeyIsAnAuthFailureNotAQuotaOne() {
        val r = ProviderHttp().post(key(serve(401, "{}")), "{}")
        assertEquals(401, r.code)
        assertEquals(Failure.AUTH, ProviderError.classify(r.code))
    }

    @Test
    fun aServerErrorIsTransient() {
        val r = ProviderHttp().post(key(serve(503, "{}")), "{}")
        assertEquals(503, r.code)
        assertEquals(Failure.TRANSIENT, ProviderError.classify(r.code))
    }

    @Test
    fun a200WithAnUnreadableBodyIsNotAnAnswer() {
        val r = ProviderHttp().post(key(serve(200, "مش JSON")), "{}")
        assertTrue(r.ok)
        assertEquals("", r.text)
    }

    @Test
    fun aDeadEndpointIsTransientAndDoesNotThrow() {
        val r = ProviderHttp(connectMs = 500, readMs = 500).post(key("http://127.0.0.1:1/v1"), "{}")
        assertTrue(!r.ok)
        assertEquals(0, r.code)
        assertEquals(Failure.TRANSIENT, ProviderError.classify(r.code))
    }

    /** الاختبار اللي يهم: 429 من الأول، رد من التاني، والطلب اللي بعده مايضربش الأول تاني. */
    @Test
    fun theCallerRoutesAroundAQuotaHitAndRemembersIt() {
        val firstHits = ArrayList<Int>()
        val secondHits = ArrayList<Int>()
        val first = key(serve(429, "{}", retryAfter = "60", hits = firstHits), "gemini")
        val second = key(serve(200, good, hits = secondHits), "groq")
        val prefs = object : RawPrefs {
            val m = LinkedHashMap<String, String>()
            override fun get(key: String): String? = m[key]
            override fun put(key: String, value: String) { m[key] = value }
            override fun remove(key: String) { m.remove(key) }
        }
        val vault = object : KeyVault {
            var all = listOf(first.copy(priority = 10), second.copy(priority = 20))
            override fun load(): List<ProviderKey> = all
            override fun save(all: List<ProviderKey>): List<String> { this.all = all; return emptyList() }
        }
        val health = ProviderHealthStore(prefs)
        val http = ProviderHttp()
        var now = 1_000_000L
        val caller = ProviderCaller(vault, CandidateRouter(vault, health, { now }), health, { now }) { k ->
            http.post(k, "{}")
        }

        val r = caller.run(false, false)
        assertTrue(r.ok)
        assertEquals("groq", r.providerId)
        assertEquals("أهلاً", r.text)
        assertEquals(1, firstHits.size)
        assertEquals(1, secondHits.size)

        /* الطلب اللي بعده: الأول لسه مستني، فمفيش نداء ليه. */
        now += 30_000L
        val again = caller.run(false, false)
        assertTrue(again.ok)
        assertEquals(1, firstHits.size)
        assertEquals(2, secondHits.size)

        /* بعد ما وقته يخلص بيرجع للترتيب. */
        now += 60_000L
        caller.run(false, false)
        assertEquals(2, firstHits.size)
    }
}
