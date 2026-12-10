package com.builder.htmlapp.sufi

import java.io.File
import java.io.OutputStream
import java.util.zip.GZIPOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * مسار التنزيل نفسه: تنزيل كامل، إكمال من نص الطريق، رجوع للأول لما السيرفر ميدعمش المدى،
 * الاحتفاظ بالجزء لو النت قطع، ورفض أي ملف بصمته مش مطابقة.
 */
class SufiFetchTest {

    private val servers = ArrayList<FakeServer>()
    private val tmp = File(System.getProperty("java.io.tmpdir"), "sufi-fetch-" + System.nanoTime()).apply { mkdirs() }

    @After fun tearDown() {
        servers.forEach { it.stop(0) }
        tmp.deleteRecursively()
    }

    private fun body(size: Int): ByteArray = ByteArray(size) { i -> ((i * 31 + 7) % 251).toByte() }

    /**
     * سيرفر محلي بيدعم Range زي أصول إصدارات GitHub، و[truncateAfter] بيقطع النص في النص
     * عشان نتأكد إن اللي نزل بيفضل مكانه.
     */
    private fun serve(
        payload: ByteArray,
        honourRange: Boolean = true,
        truncateAfter: Int = -1,
        ranges: MutableList<String?> = ArrayList(),
        requests: IntArray = IntArray(1)
    ): String {
        val server = FakeServer { ex ->
            if (ex.path != "/pack.gz") { ex.sendResponseHeaders(404, 0); ex.close(); return@FakeServer }
            requests[0]++
            val rh = ex.requestHeaders.getFirst("Range")
            ranges.add(rh)
            var start = 0
            if (honourRange && rh != null && rh.startsWith("bytes=")) {
                start = rh.removePrefix("bytes=").removeSuffix("-").toIntOrNull() ?: 0
            }
            val out = ex.responseHeaders
            out.add("Content-Type", "application/octet-stream")
            val len = payload.size - start
            if (start > 0 && honourRange) {
                out.add("Content-Range", "bytes $start-" + (payload.size - 1) + "/" + payload.size)
                ex.sendResponseHeaders(206, len.toLong())
            } else {
                ex.sendResponseHeaders(200, len.toLong())
            }
            val os = ex.responseBody
            val end = if (truncateAfter >= 0) minOf(payload.size, truncateAfter) else payload.size
            if (start < end) os.write(payload, start, end - start)
            os.flush()
            ex.close()
        }
        server.start()
        servers.add(server)
        return "http://127.0.0.1:" + server.port + "/pack.gz"
    }

    @Test fun downloadsTheWholeFileAndChecksItsHash() {
        val payload = body(300_000)
        val url = serve(payload)
        val part = File(tmp, "sufi_corpus.db.gz.part")
        val sha = SufiPackHash.sha256(payload)
        val r = SufiFetch.download(url, part, payload.size.toLong(), sha) { _, _ -> }
        assertTrue(r.error, r.ok)
        assertEquals(payload.size.toLong(), r.bytes)
        assertEquals(sha, SufiFetch.sha256(part))
        assertEquals("", SufiFetch.verify(part, payload.size.toLong(), sha))
    }

    @Test fun resumesFromWhereThePartFileStopped() {
        val payload = body(300_000)
        val ranges = ArrayList<String?>()
        val url = serve(payload, ranges = ranges)
        val part = File(tmp, "sufi_corpus.db.gz.part")
        part.writeBytes(payload.copyOfRange(0, 120_000))

        val r = SufiFetch.download(url, part, payload.size.toLong(), SufiPackHash.sha256(payload)) { _, _ -> }
        assertTrue(r.error, r.ok)
        assertEquals(120_000L, r.resumedFrom)
        assertEquals("bytes=120000-", ranges[0])
        assertTrue(payload.contentEquals(part.readBytes()))
    }

    @Test fun restartsFromZeroWhenTheServerIgnoresRange() {
        val payload = body(200_000)
        val url = serve(payload, honourRange = false)
        val part = File(tmp, "sufi_corpus.db.gz.part")
        part.writeBytes(ByteArray(90_000) { 0x41 })

        val r = SufiFetch.download(url, part, payload.size.toLong(), SufiPackHash.sha256(payload)) { _, _ -> }
        assertTrue(r.error, r.ok)
        assertTrue(payload.contentEquals(part.readBytes()))
    }

    @Test fun keepsWhatArrivedWhenTheStreamBreaks() {
        val payload = body(300_000)
        val url = serve(payload, truncateAfter = 60_000)
        val part = File(tmp, "sufi_corpus.db.gz.part")

        val r = SufiFetch.download(url, part, payload.size.toLong(), SufiPackHash.sha256(payload)) { _, _ -> }
        assertFalse(r.ok)
        assertTrue(r.error, r.error.contains("هيكمّل"))
        assertTrue(part.isFile)
        assertTrue("نزل " + part.length(), part.length() in 1 until payload.size.toLong())
    }

    @Test fun rejectsAFileWhoseHashDoesNotMatch() {
        val payload = body(50_000)
        val url = serve(payload)
        val part = File(tmp, "sufi_corpus.db.gz.part")
        val wrong = "0".repeat(64)

        val r = SufiFetch.download(url, part, payload.size.toLong(), wrong) { _, _ -> }
        assertFalse(r.ok)
        assertTrue(r.error, r.error.contains("تالف"))
        assertFalse("الملف الوحش لازم يتمسح", part.exists())
    }

    @Test fun reportsWhatTheServerSaid() {
        val part = File(tmp, "sufi_corpus.db.gz.part")
        val r = SufiFetch.download("http://127.0.0.1:1/pack.gz", part, 10L, "0".repeat(64)) { _, _ -> }
        assertFalse(r.ok)
        assertTrue(r.error, r.error.isNotEmpty())
    }

    @Test fun gunzipChecksTheSizeAndTheHashBeforeHandingOver() {
        val payload = body(400_000)
        val gz = File(tmp, "pack.gz")
        GZIPOutputStream(gz.outputStream()).use { it.write(payload) }
        val out = File(tmp, "sufi_corpus.db")

        val ok = SufiFetch.gunzip(gz, out, payload.size.toLong(), SufiPackHash.sha256(payload)) { _, _ -> }
        assertTrue(ok.error, ok.ok)
        assertTrue(payload.contentEquals(out.readBytes()))

        val bad = SufiFetch.gunzip(gz, out, payload.size.toLong(), "0".repeat(64)) { _, _ -> }
        assertFalse(bad.ok)
        assertFalse("الملف الغلط لازم يتمسح", out.exists())
    }

    @Test fun readsASmallTextFile() {
        val server = FakeServer { ex ->
            if (ex.path == "/manifest.txt") {
                val bytes = "format 1\nseq 7\n".toByteArray()
                ex.sendResponseHeaders(200, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            } else {
                ex.sendResponseHeaders(404, 0)
                ex.close()
            }
        }
        server.start()
        servers.add(server)
        val text = SufiFetch.fetchText("http://127.0.0.1:" + server.port + "/manifest.txt", 8192, 4000)
        assertEquals("format 1\nseq 7\n", text)
        assertEquals(null, SufiFetch.fetchText("http://127.0.0.1:" + server.port + "/nope", 8192, 4000))
    }

    @Test fun resumeNeverStartsPastTheEnd() {
        assertEquals(0L, SufiFetch.resumeStart(0L, 100L))
        assertEquals(40L, SufiFetch.resumeStart(40L, 100L))
        assertEquals(0L, SufiFetch.resumeStart(100L, 100L))
        assertEquals(0L, SufiFetch.resumeStart(140L, 100L))
    }

    @Test fun theSpaceMessageSaysHowMuchIsMissing() {
        val msg = SufiPackInstaller.spaceMessage(need = 300L * 1024 * 1024, free = 40L * 1024 * 1024)
        assertTrue(msg, msg.contains("300"))
        assertTrue(msg, msg.contains("40"))
        assertTrue(msg, msg.contains("مساحة"))
    }

    @Test fun spaceRuleLetsAnUnknownFreeSpaceThrough() {
        assertTrue(SufiPackInstaller.spaceOk(-1L, 100L))
        assertFalse(SufiPackInstaller.spaceOk(99L, 100L))
        assertTrue(SufiPackInstaller.spaceOk(100L, 100L))
    }

/**
 * A tiny HTTP/1.1 server for the tests, on a plain ServerSocket.
 *
 * It replaces com.sun.net.httpserver, which lives in the JDK's jdk.httpserver module and is not
 * on the Android unit-test compile classpath. The surface is deliberately the same shape the
 * tests already use: a handler per connection, request headers by name, a status line with a
 * declared length, and a body stream the handler can close early.
 */
private class FakeServer(private val handler: (FakeExchange) -> Unit) {
    private val ss = java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
    private val alive = java.util.concurrent.atomic.AtomicBoolean(true)
    private val workers = ArrayList<Thread>()
    val port: Int get() = ss.localPort

    fun start() {
        val t = Thread {
            while (alive.get()) {
                val c = try { ss.accept() } catch (e: Exception) { break }
                val w = Thread { serveOne(c) }
                w.isDaemon = true
                synchronized(workers) { workers.add(w) }
                w.start()
            }
        }
        t.isDaemon = true
        t.start()
    }

    fun stop(delay: Int) {
        alive.set(false)
        try { ss.close() } catch (e: Exception) {}
        synchronized(workers) { workers.forEach { try { it.join(500) } catch (e: Exception) {} } }
    }

    private fun serveOne(c: java.net.Socket) {
        try {
            c.soTimeout = 5000
            val input = c.getInputStream().bufferedReader()
            val requestLine = input.readLine() ?: return
            val path = requestLine.split(" ").getOrNull(1) ?: "/"
            val req = FakeHeaders()
            while (true) {
                val line = input.readLine() ?: break
                if (line.isEmpty()) break
                val i = line.indexOf(':')
                if (i > 0) req.add(line.substring(0, i).trim(), line.substring(i + 1).trim())
            }
            val ex = FakeExchange(path, c.getOutputStream(), req)
            handler(ex)
            try { c.getOutputStream().flush() } catch (e: Exception) {}
        } catch (e: Exception) {
        } finally {
            try { c.close() } catch (e: Exception) {}
        }
    }
}

private class FakeHeaders {
    private val map = LinkedHashMap<String, String>()
    fun add(name: String, value: String) { map[name.lowercase()] = value }
    fun getFirst(name: String): String? = map[name.lowercase()]
    fun all(): List<Pair<String, String>> = map.entries.map { it.key to it.value }
}

private class FakeExchange(
    val path: String,
    private val out: OutputStream,
    val requestHeaders: FakeHeaders
) {
    val responseHeaders = FakeHeaders()
    private var headWritten = false
    private var declared = 0L

    val responseBody: OutputStream get() = out

    fun sendResponseHeaders(code: Int, len: Long) {
        if (headWritten) { return }
        headWritten = true
        declared = if (len < 0) 0 else len
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(code).append(' ').append(reason(code)).append("\r\n")
        responseHeaders.add("Content-Length", declared.toString())
        responseHeaders.add("Connection", "close")
        for ((k, v) in responseHeaders.all()) { sb.append(k).append(": ").append(v).append("\r\n") }
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        out.flush()
    }

    fun close() { try { out.flush() } catch (e: Exception) {} }

    private fun reason(code: Int): String = when (code) {
        200 -> "OK"
        206 -> "Partial Content"
        404 -> "Not Found"
        else -> "OK"
    }
}

}
