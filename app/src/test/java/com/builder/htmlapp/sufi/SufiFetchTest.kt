package com.builder.htmlapp.sufi

import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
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

    private val servers = ArrayList<HttpServer>()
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
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/pack.gz") { ex ->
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
        return "http://127.0.0.1:" + server.address.port + "/pack.gz"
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
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/manifest.txt") { ex ->
            val bytes = "format 1\nseq 7\n".toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        servers.add(server)
        val text = SufiFetch.fetchText("http://127.0.0.1:" + server.address.port + "/manifest.txt", 8192, 4000)
        assertEquals("format 1\nseq 7\n", text)
        assertEquals(null, SufiFetch.fetchText("http://127.0.0.1:" + server.address.port + "/nope", 8192, 4000))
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
}
