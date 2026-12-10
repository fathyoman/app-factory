package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The download path, driven through the same installer a real download uses, with a tiny file
 * standing in for the model. No network, no phone, no gigabytes.
 *
 * Four things must hold, because each of them has already cost him real data:
 *  1. two taps leave exactly one writer;
 *  2. a restart resumes from what is on disk instead of fetching it again;
 *  3. a failed check or a failed move keeps both the bytes and the working model;
 *  4. the pin chosen for a job is the same one that is downloaded, checked and loaded.
 */
class ModelDownloaderTest {

    private val url = "https://huggingface.co/x/y/resolve/z/model.bin"

    private fun body(n: Int) = ByteArray(n) { (it % 251).toByte() }

    private fun dir(): File = File(
        System.getProperty("java.io.tmpdir"),
        "nova-dl-test-" + System.nanoTime()
    ).apply { mkdirs() }

    private fun run(
        dest: File,
        bytes: ByteArray,
        free: Long = Long.MAX_VALUE,
        from: Long = 0L,
        openAt: ((String, Long) -> InputStream)? = null,
        verify: (File) -> Boolean = { it.length() == bytes.size.toLong() },
        onOpen: () -> Unit = {}
    ): ModelDownloader.Result = ModelDownloader.download(
        confirmed = true,
        dest = dest,
        open = { onOpen(); ByteArrayInputStream(bytes) },
        freeBytes = { free },
        url = url,
        size = bytes.size.toLong(),
        onProgress = {},
        resumeFrom = from,
        openAt = openAt,
        maxRetries = 2,
        backoffMs = { 1L },
        verify = verify
    )

    @Test
    fun twoTapsLeaveExactlyOneWriter() {
        val d = dir()
        val dest = File(d, "model.bin")
        val bytes = body(64 * 1024)
        val writers = AtomicInteger(0)
        val gate = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)

        val slowOpen: () -> Unit = {
            writers.incrementAndGet()
            gate.await(2, TimeUnit.SECONDS)
        }
        val first = pool.submit<ModelDownloader.Result> { run(dest, bytes, onOpen = slowOpen) }
        /* Let the first one take the lock and start writing. */
        Thread.sleep(150)
        val second = run(dest, bytes, onOpen = slowOpen)
        gate.countDown()
        val r1 = first.get(5, TimeUnit.SECONDS)
        pool.shutdown()

        assertTrue("the first tap must finish", r1 is ModelDownloader.Result.Done)
        assertTrue("the second tap must be refused, not started: " + second, second is ModelDownloader.Result.Refused)
        assertEquals("exactly one writer may touch the file", 1, writers.get())
        assertEquals("the file must be whole", bytes.size.toLong(), dest.length())
    }

    @Test
    fun aRestartResumesInsteadOfFetchingAgain() {
        val d = dir()
        val dest = File(d, "model.bin")
        val bytes = body(40 * 1024)
        val part = File(dest.absolutePath + ".part")
        /* 16 KB already on disk from a download that was force-stopped. */
        part.writeBytes(bytes.copyOfRange(0, 16 * 1024))
        var askedFrom = -1L
        var openedWhole = false

        val r = ModelDownloader.download(
            confirmed = true,
            dest = dest,
            open = { openedWhole = true; ByteArrayInputStream(bytes) },
            freeBytes = { Long.MAX_VALUE },
            url = url,
            size = bytes.size.toLong(),
            onProgress = {},
            resumeFrom = part.length(),
            openAt = { _, from -> askedFrom = from; ByteArrayInputStream(bytes.copyOfRange(from.toInt(), bytes.size)) },
            maxRetries = 1,
            backoffMs = { 1L },
            verify = { it.length() == bytes.size.toLong() }
        )

        assertTrue("resume must finish: " + r, r is ModelDownloader.Result.Done)
        assertEquals("it must ask the server only for the missing bytes", 16L * 1024, askedFrom)
        assertFalse("it must not start over from the beginning", openedWhole)
        assertTrue("the bytes must be the same after resuming", dest.readBytes().contentEquals(bytes))
    }

    @Test
    fun aFailedCheckKeepsTheBytesAndTheWorkingModel() {
        val d = dir()
        val dest = File(d, "model.bin")
        val good = body(8 * 1024)
        dest.writeBytes(good)                    // the model that works today
        val bytes = body(12 * 1024)

        val r = run(dest, bytes, verify = { false })

        assertTrue("a bad check must fail: " + r, r is ModelDownloader.Result.Failed)
        assertTrue("the working model must still be there", dest.isFile)
        assertTrue("and unchanged", dest.readBytes().contentEquals(good))
        val part = File(dest.absolutePath + ".part")
        assertTrue("the downloaded bytes must be kept for the next try", part.isFile)
        assertEquals("all of them", bytes.size.toLong(), part.length())
    }

    @Test
    fun aMoveThatCannotLandKeepsTheNewBytes() {
        val d = dir()
        /* The final name is occupied by something a file cannot be moved onto. */
        val dest = File(d, "model.bin")
        dest.mkdirs()
        File(dest, "x").writeText("x")
        val bytes = body(12 * 1024)

        val r = run(dest, bytes)

        assertTrue("a move that cannot land must not report success: " + r,
            r is ModelDownloader.Result.Failed)
        val part = File(dest.absolutePath + ".part")
        assertTrue("the downloaded bytes must be kept", part.isFile)
        assertEquals("all of them", bytes.size.toLong(), part.length())
    }

    @Test
    fun aGoodInstallReplacesTheOldModelAndLeavesNothingBehind() {
        val d = dir()
        val dest = File(d, "model.bin")
        dest.writeBytes(body(4 * 1024))
        val bytes = body(12 * 1024)

        val r = run(dest, bytes)

        assertTrue("it must finish: " + r, r is ModelDownloader.Result.Done)
        assertTrue("the new model must be in place", dest.readBytes().contentEquals(bytes))
        assertFalse("no .part may be left", File(dest.absolutePath + ".part").exists())
        assertFalse("no .old may be left", File(dest.absolutePath + ".old").exists())
    }

    @Test
    fun aLockIsReleasedSoTheNextTapCanRun() {
        val d = dir()
        val dest = File(d, "model.bin")
        val bytes = body(4 * 1024)
        assertTrue(run(dest, bytes) is ModelDownloader.Result.Done)
        val held = DownloadLock.acquire(dest)
        assertNotNull("the lock must be free again after a finished download", held)
        held!!.close()
        assertTrue("a second download after the first is allowed", run(dest, bytes) is ModelDownloader.Result.Done)
    }
}
