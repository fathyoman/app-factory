package com.builder.htmlapp.engine

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A dropped connection must not cost the owner a tap. The opener here delivers part of the file, throws,
 * and then serves the rest from the byte offset it is asked for.
 */
class ModelDownloadResumeTest {

    private val payload = ByteArray(64) { ('a'.code + it % 26).toByte() }
    private val hash = "5d1c9f0b9c0a1f0ff5f5a0a4a8b0e0e2f4a6c8d0e2f4a6c8d0e2f4a6c8d0e2f4"

    private class Dropping(private val data: ByteArray, private val throwAfter: Int) {
        var opens = 0
        var lastRange = -1L
        fun open(at: Long): InputStream {
            opens++
            lastRange = at
            val body = if (at > 0) data.copyOfRange(at.toInt(), data.size) else data
            return object : ByteArrayInputStream(body) {
                private var read = 0
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (read >= throwAfter) throw IOException("synthetic drop")
                    val n = super.read(b, off, minOf(len, throwAfter - read))
                    if (n > 0) read += n
                    return n
                }
            }
        }
    }

    @Test fun resumesFromTheBytesAlreadyOnDiskAfterADrop() {
        val dir = Files.createTempDirectory("nova-resume").toFile()
        try {
            val dest = File(dir, "model.bin")
            val server = Dropping(payload, throwAfter = 10)
            val result = ModelDownloader.download(
                confirmed = true,
                dest = dest,
                open = { _ -> server.open(0L) },
                openAt = { _, from -> server.open(from) },
                freeBytes = { 1L shl 30 },
                size = payload.size.toLong(),
                sha256 = hash,
                verify = { f -> f.isFile && f.length() == payload.size.toLong() && f.readBytes().contentEquals(payload) },
                backoffMs = { 0L }
            )
            assertTrue("expected Done, got $result", result is ModelDownloader.Result.Done)
            assertTrue(dest.readBytes().contentEquals(payload))
            assertTrue("it must have asked for a range", server.lastRange > 0L)
            assertTrue("more than one connection", server.opens > 1)
            assertFalse(File(dir, "model.bin.part").exists())
        } finally { dir.deleteRecursively() }
    }

    @Test fun aServerThatIgnoresTheRangeStartsOverInsteadOfDoublingTheFile() {
        val dir = Files.createTempDirectory("nova-resume").toFile()
        try {
            val dest = File(dir, "model.bin")
            var first = true
            val result = ModelDownloader.download(
                confirmed = true,
                dest = dest,
                open = { _ -> if (first) { first = false; Dropping(payload, 8).open(0L) } else ByteArrayInputStream(payload) },
                openAt = { _, _ -> throw ModelDownloader.RangeIgnored() },
                freeBytes = { 1L shl 30 },
                size = payload.size.toLong(),
                sha256 = hash,
                verify = { f -> f.isFile && f.length() == payload.size.toLong() && f.readBytes().contentEquals(payload) },
                backoffMs = { 0L }
            )
            assertTrue("expected Done, got $result", result is ModelDownloader.Result.Done)
            assertEquals(payload.size.toLong(), dest.length())
            assertTrue(dest.readBytes().contentEquals(payload))
        } finally { dir.deleteRecursively() }
    }

    @Test fun givesUpAfterTheBoundedRetriesAndKeepsThePartForTheNextTap() {
        val dir = Files.createTempDirectory("nova-resume").toFile()
        try {
            val dest = File(dir, "model.bin")
            var calls = 0
            val result = ModelDownloader.download(
                confirmed = true,
                dest = dest,
                open = { _ -> Dropping(payload, 4).open(0L) },
                openAt = { _, _ -> calls++; throw IOException("still down") },
                freeBytes = { 1L shl 30 },
                size = payload.size.toLong(),
                sha256 = hash,
                verify = { false },
                maxRetries = 3,
                backoffMs = { 0L }
            )
            assertTrue(result is ModelDownloader.Result.Failed)
            assertEquals(3, calls)
            assertFalse(dest.exists())
            assertTrue("the partial file stays so the next tap resumes", File(dir, "model.bin.part").exists())
        } finally { dir.deleteRecursively() }
    }
}

/** The screen must name the failure, not just its class: "IOException" alone tells nobody anything. */
class ModelDownloadDescribeTest {
    /* The full class name, not the simple one: the platform's socket layer throws more than one kind of
       IOException, and the package is the only part that says which. */
    @org.junit.Test fun describeCarriesTheExceptionMessage() {
        val msg = ModelDownloader.describe(java.io.IOException("unexpected end of stream"))
        org.junit.Assert.assertEquals("java.io.IOException: unexpected end of stream", msg)
    }

    /* This is the line the phone showed: an IOException the platform threw with no message at all. The old
       describe() answered "IOException" and stopped there, so six attempts taught nobody anything. */
    @org.junit.Test fun describeSaysWhenTheExceptionHadNoMessage() {
        val msg = ModelDownloader.describe(java.io.IOException())
        org.junit.Assert.assertTrue(msg, msg.contains("java.io.IOException"))
        org.junit.Assert.assertTrue(msg, msg.contains("من غير رسالة"))
        org.junit.Assert.assertNotEquals("a bare class name is the bug itself", "java.io.IOException", msg)
    }

    @org.junit.Test fun describeFollowsOneCause() {
        val msg = ModelDownloader.describe(
            java.io.IOException("wrapper", java.net.SocketTimeoutException("read timed out"))
        )
        org.junit.Assert.assertTrue(msg, msg.contains("java.io.IOException: wrapper"))
        org.junit.Assert.assertTrue(msg, msg.contains("java.net.SocketTimeoutException: read timed out"))
    }

    /* "It stopped" is not a diagnosis: dying while opening the connection and dying while reading the body
       point at different things, so the line says which. */
    @org.junit.Test fun theFailureSaysWhetherItWasOpeningOrReading() {
        val opening = reasonOf(open = { throw java.io.IOException() }, openAt = null)
        org.junit.Assert.assertTrue(opening, opening.contains("في الفتح"))
        org.junit.Assert.assertTrue(opening, opening.contains("java.io.IOException"))
        val reading = reasonOf(open = { throwingStream() }, openAt = { _, _ -> throwingStream() })
        org.junit.Assert.assertTrue(reading, reading.contains("في القراءة"))
    }

    /** Four bytes, then a message-less IOException, like the drop the platform reports on its own. */
    private fun throwingStream(): InputStream = object : InputStream() {
        private var served = 0
        override fun read(): Int = throw UnsupportedOperationException()
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (served >= 4) throw java.io.IOException()
            b[off] = 1; b[off + 1] = 2; b[off + 2] = 3; b[off + 3] = 4
            served += 4
            return 4
        }
    }

    private fun reasonOf(
        open: (String) -> InputStream,
        openAt: ((String, Long) -> InputStream)?,
        maxRetries: Int = 0
    ): String {
        val dir = java.nio.file.Files.createTempDirectory("nova-phase").toFile()
        try {
            val r = ModelDownloader.download(
                confirmed = true,
                dest = File(dir, "model.bin"),
                open = open,
                openAt = openAt,
                freeBytes = { 1L shl 30 },
                size = 100L,
                sha256 = "00",
                verify = { false },
                maxRetries = maxRetries,
                backoffMs = { 0L }
            )
            org.junit.Assert.assertTrue("expected a failure, got $r", r is ModelDownloader.Result.Failed)
            return (r as ModelDownloader.Result.Failed).reason
        } finally { dir.deleteRecursively() }
    }

    @org.junit.Test fun exhaustedRetriesNameTheByteCountAndTheReason() {
        val dir = java.nio.file.Files.createTempDirectory("nova-describe").toFile()
        try {
            val dest = java.io.File(dir, "model.bin")
            val r = ModelDownloader.download(
                confirmed = true,
                dest = dest,
                open = { _ ->
                    var calls = 0
                    object : java.io.InputStream() {
                        override fun read(): Int = throw UnsupportedOperationException()
                        override fun read(b: ByteArray, off: Int, len: Int): Int {
                            if (calls++ > 0) throw java.io.IOException("connection reset")
                            b[off] = 1; b[off + 1] = 2; b[off + 2] = 3; b[off + 3] = 4
                            return 4
                        }
                    }
                },
                openAt = { _, _ -> throw java.io.IOException("connection reset") },
                freeBytes = { 1L shl 30 },
                size = 100L,
                sha256 = "00",
                verify = { false },
                maxRetries = 1,
                backoffMs = { 0L }
            )
            org.junit.Assert.assertTrue(r is ModelDownloader.Result.Failed)
            val reason = (r as ModelDownloader.Result.Failed).reason
            org.junit.Assert.assertTrue(reason, reason.contains("connection reset"))
            org.junit.Assert.assertTrue(reason, reason.contains("4 بايت"))
        } finally { dir.deleteRecursively() }
    }
}
