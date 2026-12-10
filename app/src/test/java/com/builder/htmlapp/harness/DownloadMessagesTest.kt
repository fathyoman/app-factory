package com.builder.htmlapp.harness

import com.builder.htmlapp.engine.ModelDownloader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/**
 * Every way a download can fail has to say which way it was. One sentence for all of them is how a
 * download dies six times while the screen says nothing useful.
 *
 * No network here: the opener is a function, so each cause is produced exactly.
 */
class DownloadMessagesTest {

    private val bytes = ByteArray(4096) { (it % 251).toByte() }
    private val sha: String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun dir(name: String): File =
        File(File(System.getProperty("java.io.tmpdir"), "nova-msg"), name).apply { deleteRecursively(); mkdirs() }

    private fun dest(d: File) = File(d, "Qwen3-0.6B-Q4_K_M.gguf")

    private fun run(
        d: File,
        open: (String) -> InputStream,
        openAt: ((String, Long) -> InputStream)? = null,
        free: Long = 1_000_000_000L,
        resumeFrom: Long = 0L,
        backoffMs: (Int) -> Long = { 0L },
        verify: (File) -> Boolean = { f ->
            f.isFile && f.length() == bytes.size.toLong() &&
                MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) } == sha
        }
    ): ModelDownloader.Result = ModelDownloader.download(
        confirmed = true,
        dest = dest(d),
        open = open,
        openAt = openAt,
        freeBytes = { free },
        url = "https://huggingface.co/unsloth/Qwen3-0.6B-GGUF/resolve/x/Qwen3-0.6B-Q4_K_M.gguf",
        size = bytes.size.toLong(),
        sha256 = sha,
        resumeFrom = resumeFrom,
        backoffMs = backoffMs,
        verify = verify
    )

    private fun reason(r: ModelDownloader.Result): String = when (r) {
        is ModelDownloader.Result.Done -> "DONE"
        is ModelDownloader.Result.Refused -> r.reason
        is ModelDownloader.Result.Failed -> r.reason
    }

    @Test
    fun spaceIsSaidAsSpace() {
        val r = run(dir("space"), { ByteArrayInputStream(bytes) }, free = 10L)
        assertTrue("expected a refusal, got ${reason(r)}", r is ModelDownloader.Result.Refused)
        assertTrue(reason(r), reason(r).contains("مساحة التخزين"))
    }

    @Test
    fun aBadHashIsSaidAsABadHash() {
        val r = run(dir("hash"), { ByteArrayInputStream(bytes) }, verify = { false })
        assertTrue("expected a failure, got ${reason(r)}", r is ModelDownloader.Result.Failed)
        assertTrue(reason(r), reason(r).contains("التحقق فشل"))
    }

    @Test
    fun aServerCodeIsSaidAsAServerCode() {
        val r = run(dir("server"), { throw IOException("HTTP 416") })
        assertTrue("expected a failure, got ${reason(r)}", r is ModelDownloader.Result.Failed)
        assertTrue(reason(r), reason(r).contains("HTTP 416"))
        assertTrue(reason(r), reason(r).contains("استكمال"))
    }

    @Test
    fun aServerThatDropsSaysWhereItStopped() {
        val d = dir("drops")
        val part = File(dest(d).absolutePath + ".part")
        part.writeBytes(ByteArray(2048))
        val r = run(d, { throw IOException("unexpected end of stream") }, openAt = { _, _ -> throw IOException("unexpected end of stream") }, resumeFrom = 2048L)
        assertTrue("expected a failure, got ${reason(r)}", r is ModelDownloader.Result.Failed)
        assertTrue(reason(r), reason(r).contains("2048"))
        assertTrue(reason(r), reason(r).contains("محاولات"))
    }

    /** A part bigger than the pin is garbage: truncate it, never ask the server for a range past the end. */
    @Test
    fun anOversizedPartIsTruncatedNotRequested() {
        val d = dir("oversized")
        val part = File(dest(d).absolutePath + ".part")
        part.writeBytes(ByteArray(bytes.size + 500) { 7 })
        var askedFrom = -1L
        val r = run(
            d,
            open = { ByteArrayInputStream(bytes) },
            openAt = { _, from -> askedFrom = from; ByteArrayInputStream(bytes, from.toInt(), bytes.size - from.toInt()) },
            resumeFrom = part.length()
        )
        assertEquals("expected Done, got ${reason(r)}", "DONE", reason(r))
        assertEquals("must not ask for a range at or past the end", -1L, askedFrom)
        assertEquals("final size", bytes.size.toLong(), dest(d).length())
        assertTrue("the oversized part must not survive", !part.exists())
    }

    /** A part that is already complete needs no request at all, so it can never be answered 416. */
    @Test
    fun aCompletePartAsksForNothing() {
        val d = dir("complete")
        val part = File(dest(d).absolutePath + ".part")
        part.writeBytes(bytes)
        var opened = 0
        val r = run(
            d,
            open = { opened++; ByteArrayInputStream(ByteArray(0)) },
            openAt = { _, _ -> opened++; ByteArrayInputStream(ByteArray(0)) },
            resumeFrom = part.length()
        )
        assertEquals("expected Done, got ${reason(r)}", "DONE", reason(r))
        assertEquals("the network must not be touched", 0, opened)
        assertEquals("final size", bytes.size.toLong(), dest(d).length())
    }

    /** The four causes must read differently, not just "failed". */
    @Test
    fun theCausesAreToldApart() {
        val space = reason(run(dir("c1"), { ByteArrayInputStream(bytes) }, free = 10L))
        val hash = reason(run(dir("c2"), { ByteArrayInputStream(bytes) }, verify = { false }))
        val server = reason(run(dir("c3"), { throw IOException("HTTP 416") }))
        val gone = reason(run(dir("c4"), { throw IOException("HTTP 404") }))
        val all = listOf(space, hash, server, gone)
        assertEquals("every cause must say something different: $all", all.size, all.toSet().size)
    }
}
