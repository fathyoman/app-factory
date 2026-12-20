package com.builder.htmlapp.engine.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream

/**
 * The voice's download, with no network: a fake opener serves the bytes, and the test watches what
 * lands on disk.
 *
 * The failures are the point. A file that arrives short, or with the wrong hash, must leave nothing
 * behind that the engine could load, and must say which file it was.
 */
class TtsDownloadTest {

    private fun tempDir(): File = File.createTempFile("ttsdl", "").let { f ->
        f.delete(); f.mkdirs(); f
    }

    private val model = TtsPins.TtsModel(
        id = "test", label = "اختبار", repo = "r/r", revision = "abc", license = "x",
        sampleRate = 24000,
        files = listOf(
            TtsPins.TtsFile("a.bin", 4L, ""),
            TtsPins.TtsFile("b.bin", 3L, "")
        ),
        voices = listOf(TtsPins.TtsVoice("v", 1, "v")),
        defaultVoice = "v", dir = "tts/test", note = ""
    )

    private fun opener(bytes: Map<String, ByteArray>): (String) -> InputStream = { url ->
        val name = url.substringAfterLast('/')
        val b = bytes[name] ?: throw IllegalStateException("no such file: $name")
        ByteArrayInputStream(b)
    }

    @Test
    fun every_file_lands_with_its_bytes_and_no_part_is_left() {
        val dir = tempDir()
        val out = TtsDownload.run(dir, model, opener(mapOf("a.bin" to byteArrayOf(1, 2, 3, 4), "b.bin" to byteArrayOf(5, 6, 7))))
        assertTrue(out.detail, out.ok)
        assertEquals(2, out.fetched)
        assertEquals(listOf<Byte>(1, 2, 3, 4), File(dir, "tts/test/a.bin").readBytes().toList())
        assertFalse(File(dir, "tts/test/a.bin.part").exists())
        assertTrue(TtsInstall.installed(dir, model))
    }

    @Test
    fun a_short_file_is_refused_and_leaves_nothing_behind() {
        val dir = tempDir()
        val out = TtsDownload.run(dir, model, opener(mapOf("a.bin" to byteArrayOf(1, 2), "b.bin" to byteArrayOf(5, 6, 7))))
        assertFalse("a file of the wrong length must fail the install", out.ok)
        assertTrue("the message must name the file: " + out.detail, out.detail.contains("a.bin"))
        assertFalse(File(dir, "tts/test/a.bin").exists())
        assertFalse(File(dir, "tts/test/a.bin.part").exists())
        assertFalse(TtsInstall.installed(dir, model))
    }

    @Test
    fun a_wrong_hash_is_refused_even_when_the_length_is_right() {
        val dir = tempDir()
        val pinned = TtsPins.TtsModel(
            id = "test", label = "اختبار", repo = "r/r", revision = "abc", license = "x",
            sampleRate = 24000,
            files = listOf(TtsPins.TtsFile("a.bin", 4L, "00".repeat(32))),
            voices = listOf(TtsPins.TtsVoice("v", 1, "v")),
            defaultVoice = "v", dir = "tts/test", note = ""
        )
        val out = TtsDownload.run(dir, pinned, opener(mapOf("a.bin" to byteArrayOf(1, 2, 3, 4))))
        assertFalse(out.ok)
        assertTrue(out.detail, out.detail.contains("a.bin"))
        assertFalse(File(dir, "tts/test/a.bin").exists())
    }

    @Test
    fun a_file_that_is_already_there_at_the_pinned_size_is_not_fetched_again() {
        val dir = tempDir()
        File(dir, "tts/test").mkdirs()
        File(dir, "tts/test/a.bin").writeBytes(byteArrayOf(1, 2, 3, 4))
        File(dir, "tts/test/b.bin").writeBytes(byteArrayOf(5, 6, 7))
        var opened = 0
        val out = TtsDownload.run(dir, model, open = { _ -> opened++; ByteArrayInputStream(ByteArray(0)) })
        assertTrue(out.ok)
        assertEquals(0, opened)
        assertEquals(2, out.skipped)
    }

    @Test
    fun not_enough_space_is_said_before_anything_is_written() {
        val dir = tempDir()
        val out = TtsDownload.run(dir, model, opener(emptyMap()), { _, _, _ -> }, { 0L })
        assertFalse(out.ok)
        assertTrue(out.detail, out.detail.contains("المساحة"))
        assertFalse(File(dir, "tts/test/a.bin").exists())
    }

    @Test
    fun the_hash_is_the_files_own() {
        val f = File.createTempFile("hash", ".bin")
        try {
            f.writeBytes(byteArrayOf(0x61, 0x62, 0x63))
            /* sha256("abc"), a value anyone can check. */
            assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", TtsDownload.sha256(f))
        } finally {
            f.delete()
        }
    }
}
