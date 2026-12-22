package com.builder.htmlapp.engine.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The install gate: a file that is the right size and the wrong bytes must not count as installed.
 *
 * The size was the whole check, so a truncated copy that kept its length, or a file replaced under the
 * same name, passed and the engine loaded it. The other extreme is hashing 27 MB on every start, which
 * is why the stamp exists: verified once, trusted while the file has not moved, hashed again the moment
 * it has. The hash is injected here so the test can count how much work a start actually does.
 *
 * sha256 of the bytes below, so the pins in this test are real:
 *   {1,2,3,4} -> 9f64a747e1b97f131fabb6b447296c9b6f0201e79fb3c5356e6c77e89b6a806a
 */
class TtsStampTest {

    private fun dir(): File = File.createTempFile("ttsstamp", "").let { f -> f.delete(); f.mkdirs(); f }

    private val pinned = TtsPins.TtsModel(
        id = "test", label = "اختبار", repo = "r/r", revision = "abc", license = "x",
        sampleRate = 24000,
        files = listOf(
            TtsPins.TtsFile("a.bin", 4L, "9f64a747e1b97f131fabb6b447296c9b6f0201e79fb3c5356e6c77e89b6a806a"),
            TtsPins.TtsFile("b.bin", 3L, "")
        ),
        voices = listOf(TtsPins.TtsVoice("v", 1, "v")),
        defaultVoice = "v", dir = "tts/test", note = ""
    )

    private fun place(base: File, a: ByteArray, b: ByteArray = byteArrayOf(5, 6, 7)) {
        val d = File(base, "tts/test")
        d.mkdirs()
        File(d, "a.bin").writeBytes(a)
        File(d, "b.bin").writeBytes(b)
    }

    @Test
    fun the_right_size_with_the_wrong_bytes_is_not_installed() {
        val base = dir()
        place(base, byteArrayOf(1, 2, 3, 9))
        assertEquals(4L, File(base, "tts/test/a.bin").length())
        assertFalse("a file of the pinned length and the wrong bytes passed as installed", TtsInstall.installed(base, pinned))
    }

    @Test
    fun a_verified_file_is_hashed_once_and_then_trusted() {
        val base = dir()
        place(base, byteArrayOf(1, 2, 3, 4))
        var hashed = 0
        val count: (File) -> String = { f -> hashed++; TtsDownload.sha256(f) }
        assertTrue(TtsInstall.installed(base, pinned, count))
        assertEquals("the first start has to hash the file once", 1, hashed)
        assertTrue(TtsInstall.installed(base, pinned, count))
        assertEquals("the second start must trust the stamp, not hash 27 MB again", 1, hashed)
    }

    @Test
    fun a_file_replaced_under_the_same_name_is_hashed_again_and_refused() {
        val base = dir()
        place(base, byteArrayOf(1, 2, 3, 4))
        assertTrue(TtsInstall.installed(base, pinned))
        /* Same length, different bytes, written later: the modification time moves, so it is in doubt. */
        val a = File(base, "tts/test/a.bin")
        val later = a.lastModified() + 2000L
        a.writeBytes(byteArrayOf(1, 2, 3, 9))
        a.setLastModified(later)
        assertFalse("the stamp described the old bytes, so this must be re-hashed and refused", TtsInstall.installed(base, pinned))
    }

    @Test
    fun a_pin_with_no_hash_is_checked_by_size_and_says_so_in_its_stamp() {
        val base = dir()
        place(base, byteArrayOf(1, 2, 3, 4))
        val b = File(base, "tts/test/b.bin")
        assertTrue(TtsStamp.check(b, pinned.file("b.bin")!!) { throw AssertionError("a size-only pin must not be hashed") })
        assertTrue(TtsStamp.stampFor(b).readText().endsWith(TtsStamp.SIZE_ONLY))
    }

    @Test
    fun a_short_file_is_never_installed() {
        val base = dir()
        place(base, byteArrayOf(1, 2, 3))
        assertFalse(TtsInstall.installed(base, pinned))
    }
}
