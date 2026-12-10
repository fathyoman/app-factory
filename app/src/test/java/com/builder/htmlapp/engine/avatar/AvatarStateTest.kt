package com.builder.htmlapp.engine.avatar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The avatar model's state machine and its chunk arithmetic. Pure Kotlin: what a phone with a
 * half-downloaded 17 MB file reports, and how the file is handed over, is checked here rather
 * than hoped for on the device.
 */
class AvatarStateTest {

    private val total = AvatarPin.BYTES

    @Test fun nothingOnThePhoneAsksForTheDownload() {
        val i = AvatarState.of(0, 0, false)
        assertEquals(AvatarState.ABSENT, i.state)
        assertFalse(i.ready)
        assertEquals(0, i.percent)
        assertTrue(i.reason.contains(AvatarPin.MIB.toString()))
    }

    @Test fun aVerifiedFileIsReady() {
        val i = AvatarState.of(total, 0, false)
        assertEquals(AvatarState.READY, i.state)
        assertTrue(i.ready)
        assertEquals(100, i.percent)
        assertEquals("", i.reason)
    }

    @Test fun aPartialFileIsResumedNotRestarted() {
        val i = AvatarState.of(0, total / 2, false)
        assertEquals(AvatarState.PARTIAL, i.state)
        assertEquals(50, i.percent)
        assertFalse(i.ready)
    }

    @Test fun aSliverOfAPartialFileIsNotWorthResuming() {
        val i = AvatarState.of(0, AvatarState.MIN_RESUME - 1, false)
        assertEquals(AvatarState.ABSENT, i.state)
    }

    @Test fun whileItDownloadsItSaysSo() {
        val i = AvatarState.of(0, total / 4, true)
        assertEquals(AvatarState.DOWNLOADING, i.state)
        assertEquals(25, i.percent)
    }

    @Test fun aFailureKeepsItsOwnArabicLine() {
        val line = "التحقق فشل (الحجم أو البصمة). مش هحفظ الملف."
        val i = AvatarState.of(0, 0, false, line)
        assertEquals(AvatarState.FAILED, i.state)
        assertEquals(line, i.reason)
    }

    @Test fun bytesOnDiskAreClampedToThePinnedSize() {
        val i = AvatarState.of(total + 4096, 0, false)
        assertEquals(total, i.haveBytes)
        assertEquals(100, i.percent)
    }

    @Test fun thePinIsARealSha256AndAnHttpsHost() {
        assertEquals(64, AvatarPin.SHA256.length)
        assertTrue(AvatarPin.SHA256.all { it in "0123456789abcdef" })
        assertTrue(AvatarPin.BYTES > 10_000_000L)
        assertTrue(AvatarPin.URL.startsWith("https://"))
        assertTrue(AvatarPin.HOSTS.any { AvatarPin.URL.contains(it) })
    }

    @Test fun chunksCoverTheWholeFileAndStopAtTheEnd() {
        val size = AvatarPin.BYTES
        val chunk = 2 * 1024 * 1024
        assertEquals(9, AvatarChunks.count(size, chunk))
        assertEquals(chunk, AvatarChunks.len(0, chunk, size, chunk))
        assertEquals((size - 8L * chunk).toInt(), AvatarChunks.len(8L * chunk, chunk, size, chunk))
        assertEquals(0, AvatarChunks.len(size, chunk, size, chunk))
        assertEquals(0, AvatarChunks.len(-1, chunk, size, chunk))
        assertEquals(0, AvatarChunks.len(0, 0, size, chunk))
        var off = 0L
        var n = 0
        while (off < size) {
            val k = AvatarChunks.len(off, chunk, size, chunk)
            assertTrue("chunk at " + off, k > 0)
            off += k
            n++
        }
        assertEquals(size, off)
        assertEquals(9, n)
    }
}
