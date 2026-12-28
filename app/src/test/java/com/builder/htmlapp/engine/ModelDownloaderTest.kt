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
    fun `no space refuses before the first byte`() {
        /* فتحي (٢٥ ديسمبر): شرط رفض التنزيل قبل أول بايت. الاختبار بيقيس النداء مش الكلام:
           لو الشبكة اتفتحت قبل فحص المساحة، onOpen هيتسجّل — والرفض بيبقى بعد ما اتبهدلت باقة. */
        var opened = false
        val dest = File(dir(), "model.gguf")
        val r = run(dest, body(1024), free = 0L, onOpen = { opened = true })
        assertTrue("لازم يرفض: " + r, r is ModelDownloader.Result.Refused)
        assertFalse("اتصل بالشبكة قبل ما يفحص المساحة", opened)
        assertFalse("كتب ملف من غير مساحة", dest.exists())
    }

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

    /**
     * This used to assert that the complete bytes are kept for the next try. They must not be: a part
     * at the pinned size that fails the check is not a resume point, it is a file that will fail the
     * same way on every later tap, so it is dropped and the screen says the download starts over.
     * The half that matters did not change: the model that works today is never touched.
     */
    @Test
    fun aFailedCheckOnACompleteFileDropsItAndKeepsTheWorkingModel() {
        val d = dir()
        val dest = File(d, "model.bin")
        val good = body(8 * 1024)
        dest.writeBytes(good)                    // the model that works today
        val bytes = body(12 * 1024)

        val r = run(dest, bytes, verify = { false })

        assertTrue("a bad check must fail: " + r, r is ModelDownloader.Result.Failed)
        assertTrue("the message must say it starts over: " + (r as ModelDownloader.Result.Failed).reason,
            r.reason.contains("يبدأ من الأول"))
        assertTrue("the working model must still be there", dest.isFile)
        assertTrue("and unchanged", dest.readBytes().contentEquals(good))
        assertFalse("a complete file that failed the check must not be kept",
            File(dest.absolutePath + ".part").exists())
    }

    /**
     * The closed loop: a complete part with the wrong hash. Before this, the caller passed
     * resumeFrom = its length, the loop broke at once, the check failed, the part stayed, and every
     * later tap failed the same way. It must now say so, drop only that staging file, fetch nothing,
     * and leave the working model alone.
     */
    @Test
    fun aCompletePartWithTheWrongHashIsDroppedAndFetchesNothing() {
        val d = dir()
        val dest = File(d, "model.bin")
        val good = body(8 * 1024)
        dest.writeBytes(good)
        val bytes = body(12 * 1024)
        val part = File(dest.absolutePath + ".part")
        part.writeBytes(body(12 * 1024))         // complete, and not the pinned bytes
        var opened = 0

        val r = ModelDownloader.download(
            confirmed = true,
            dest = dest,
            open = { opened++; ByteArrayInputStream(bytes) },
            freeBytes = { Long.MAX_VALUE },
            url = url,
            size = bytes.size.toLong(),
            resumeFrom = part.length(),
            openAt = { _, _ -> opened++; ByteArrayInputStream(bytes) },
            maxRetries = 1,
            backoffMs = { 0L },
            verify = { false }
        )

        assertTrue("must report a failure: " + r, r is ModelDownloader.Result.Failed)
        assertTrue("the message must say it starts over: " + (r as ModelDownloader.Result.Failed).reason,
            r.reason.contains("يبدأ من الأول"))
        assertEquals("no byte may be fetched without a tap", 0, opened)
        assertFalse("the bad staging file must be gone", part.exists())
        assertTrue("the working model must be untouched", dest.isFile && dest.readBytes().contentEquals(good))
    }

    /**
     * The other half: the bytes are right, only the move failed. The part stays, and the next tap
     * puts it in place without asking the network for anything.
     */
    @Test
    fun aCompletePartThatCouldNotLandIsPromotedWithoutTheNetwork() {
        val d = dir()
        val dest = File(d, "model.bin")
        dest.mkdirs()
        File(dest, "x").writeText("x")           // something a file cannot be moved onto
        val bytes = body(12 * 1024)
        val part = File(dest.absolutePath + ".part")
        part.writeBytes(bytes)
        var opened = 0
        val verify: (File) -> Boolean = { it.isFile && it.readBytes().contentEquals(bytes) }

        val first = ModelDownloader.download(
            confirmed = true, dest = dest,
            open = { opened++; ByteArrayInputStream(bytes) },
            freeBytes = { Long.MAX_VALUE }, url = url, size = bytes.size.toLong(),
            resumeFrom = part.length(), openAt = { _, _ -> opened++; ByteArrayInputStream(bytes) },
            maxRetries = 1, backoffMs = { 0L }, verify = verify
        )
        assertTrue("a move that cannot land must not report success: " + first,
            first is ModelDownloader.Result.Failed)
        assertTrue("the bytes must be kept", part.isFile && part.readBytes().contentEquals(bytes))

        dest.deleteRecursively()                 // the blocker is gone; the next tap promotes
        val second = ModelDownloader.download(
            confirmed = true, dest = dest,
            open = { opened++; ByteArrayInputStream(bytes) },
            freeBytes = { Long.MAX_VALUE }, url = url, size = bytes.size.toLong(),
            resumeFrom = part.length(), openAt = { _, _ -> opened++; ByteArrayInputStream(bytes) },
            maxRetries = 1, backoffMs = { 0L }, verify = verify
        )
        assertTrue("the next tap must finish: " + second, second is ModelDownloader.Result.Done)
        assertEquals("the network must not be touched to promote bytes already on disk", 0, opened)
        assertTrue("the model must be in place", dest.isFile && dest.readBytes().contentEquals(bytes))
    }

    /**
     * The counter: it used to move before the write. A write that died halfway therefore left the
     * counter ahead of the file, and the retry asked the server for a later offset and appended it
     * past the gap - the middle of the file was lost and the check failed for ever. Now the retry
     * resumes from the bytes that actually reached the disk.
     */
    @Test
    fun aWriteThatDiesHalfwayDoesNotAdvanceTheResumePoint() {
        val d = dir()
        val dest = File(d, "model.bin")
        val bytes = body(64 * 1024)
        var firstWrite = true
        var askedFrom = -1L
        val keep = 10 * 1024

        val r = ModelDownloader.download(
            confirmed = true, dest = dest,
            open = { ByteArrayInputStream(bytes) },
            freeBytes = { Long.MAX_VALUE }, url = url, size = bytes.size.toLong(),
            resumeFrom = 0L,
            openAt = { _, from ->
                askedFrom = from
                ByteArrayInputStream(bytes.copyOfRange(from.toInt(), bytes.size))
            },
            maxRetries = 1, backoffMs = { 0L },
            verify = { it.isFile && it.readBytes().contentEquals(bytes) },
            out = { f, append ->
                object : java.io.OutputStream() {
                    private val real = java.io.FileOutputStream(f, append)
                    private var written = 0
                    override fun write(b: Int) = throw UnsupportedOperationException()
                    override fun write(b: ByteArray, off: Int, len: Int) {
                        if (!firstWrite) { real.write(b, off, len); return }
                        val room = keep - written
                        if (room >= len) { real.write(b, off, len); written += len; return }
                        /* A full disk: the bytes that fit are written, then the write fails. */
                        if (room > 0) { real.write(b, off, room); written += room }
                        firstWrite = false
                        throw IOException("no space left on device")
                    }
                    override fun close() { real.close() }
                }
            }
        )

        assertTrue("the retry must finish the file: " + r, r is ModelDownloader.Result.Done)
        assertEquals("the retry must resume from the bytes on the disk", keep.toLong(), askedFrom)
        assertTrue("the file must be whole", dest.readBytes().contentEquals(bytes))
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

    @Test
    fun cancellationKeepsThePartialFileForTheNextResume() {
        val dest = File(dir(), "model.bin")
        val bytes = body(8 * 1024)
        val part = File(dest.absolutePath + ".part")
        var cancelled = false
        val input = object : InputStream() {
            var sent = false
            override fun read(): Int = -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (sent) return -1
                sent = true
                val n = minOf(1024, len)
                System.arraycopy(bytes, 0, b, off, n)
                cancelled = true
                return n
            }
        }
        val result = ModelDownloader.download(
            confirmed = true, dest = dest, open = { input }, freeBytes = { Long.MAX_VALUE },
            url = url, size = bytes.size.toLong(), onProgress = {}, cancelled = { cancelled },
            verify = { it.isFile && it.length() == bytes.size.toLong() }
        )
        assertTrue("الإلغاء لازم يرجع فشل مفهوم", result is ModelDownloader.Result.Failed)
        assertEquals("اتلغى", (result as ModelDownloader.Result.Failed).reason)
        assertTrue("ملف .part اتمسح بدل ما يكمل منه", part.isFile)
        assertEquals("الجزء اللي نزل لازم يفضل زي ما هو", 1024L, part.length())
    }

}
