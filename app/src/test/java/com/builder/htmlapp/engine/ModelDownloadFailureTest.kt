package com.builder.htmlapp.engine

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class ModelDownloadFailureTest {
    private val bytes = "hello".toByteArray(Charsets.UTF_8)
    private val hash = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"
    private fun run(dest: File, input: InputStream, progress: (Long) -> Unit = {}, cancelled: () -> Boolean = { false }) =
        ModelDownloader.download(true, dest, { input }, { 100L }, size = 5L, sha256 = hash,
            onProgress = progress, cancelled = cancelled)

    @Test fun sameSizeWrongHashClosesStreamAndPreservesExistingFile() {
        val dir = Files.createTempDirectory("nova-download-test").toFile()
        try {
            val dest = File(dir, "model").apply { writeText("old") }
            var closed = false
            val input = object : ByteArrayInputStream("HELLO".toByteArray()) {
                override fun close() { closed = true; super.close() }
            }
            assertTrue(run(dest, input) is ModelDownloader.Result.Failed)
            assertTrue(closed)
            assertEquals("old", dest.readText())
            // This used to assert that the bytes stay in the .part, so the next tap would resume from
            // them. That is exactly the closed loop: a .part at the pinned size with the wrong hash is
            // not a resume point, it fails the check on every later tap and nothing ever changes. It is
            // dropped now, and ModelDownloaderTest.aCompletePartWithTheWrongHashIsDroppedAndFetchesNothing
            // pins that - including that dropping it costs no network. A SHORT part is still kept for the
            // resume, which is what this test's neighbour interruptionAfterBytesWritten... covers.
            assertFalse("a complete part with the wrong hash must be dropped", File(dir, "model.part").exists())
        } finally { dir.deleteRecursively() }
    }

    @Test fun interruptionAfterBytesWrittenCleansPartAndAllowsRetry() {
        val dir = Files.createTempDirectory("nova-download-test").toFile()
        try {
            val dest = File(dir, "model")
            var reads = 0; var closed = false; var progress = 0L
            val input = object : InputStream() {
                override fun read(): Int = throw UnsupportedOperationException()
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (reads++ > 0) throw IOException("synthetic interruption")
                    b[off] = 'h'.code.toByte(); b[off + 1] = 'e'.code.toByte()
                    return 2
                }
                override fun close() { closed = true }
            }
            assertTrue(run(dest, input, { progress = it }) is ModelDownloader.Result.Failed)
            assertEquals(2L, progress)
            assertTrue(closed)
            assertFalse(dest.exists())
            assertFalse(File(dir, "model.part").exists())
            assertTrue(run(dest, ByteArrayInputStream(bytes)) is ModelDownloader.Result.Done)
            assertTrue(LlamaModel.verify(dest, 5L, hash))
        } finally { dir.deleteRecursively() }
    }

    @Test fun cancellationAfterProgressPreservesExistingFileAndClosesStream() {
        val dir = Files.createTempDirectory("nova-download-test").toFile()
        try {
            val dest = File(dir, "model").apply { writeText("old") }
            var cancel = false; var closed = false
            val input = object : ByteArrayInputStream(bytes) {
                override fun close() { closed = true; super.close() }
            }
            assertTrue(run(dest, input, { cancel = true }, { cancel }) is ModelDownloader.Result.Failed)
            assertTrue(closed)
            assertEquals("old", dest.readText())
            // A cancelled download keeps what it already wrote: the .part is the resume point
            // for the next tap, so it is checked for, not against.
            assertTrue(File(dir, "model.part").isFile)
            assertEquals(5L, File(dir, "model.part").length())
            assertEquals("hello", File(dir, "model.part").readText())
        } finally { dir.deleteRecursively() }
    }

    @Test fun earlyEofNeverInstallsPartialModel() {
        val dir = Files.createTempDirectory("nova-download-test").toFile()
        try {
            val dest = File(dir, "model")
            assertTrue(run(dest, ByteArrayInputStream(bytes.copyOf(2))) is ModelDownloader.Result.Failed)
            // What must never happen is a short file landing under the model's name. The two bytes that
            // did arrive stay in the .part as the resume point, so it is checked for, not against.
            assertFalse(dest.exists())
            assertTrue(File(dir, "model.part").isFile)
            assertEquals(2L, File(dir, "model.part").length())
        } finally { dir.deleteRecursively() }
    }
}
