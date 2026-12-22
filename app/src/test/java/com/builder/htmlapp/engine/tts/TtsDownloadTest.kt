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

    /* ===== الاستكمال: البايتات اللي نزلت مش بتترمي ===== */

    /** Opener that serves [all] from an offset, and records the offsets it was asked for. */
    private fun rangedOpener(all: ByteArray, asked: MutableList<Long>): Pair<(String) -> InputStream, (String, Long) -> InputStream> {
        val whole: (String) -> InputStream = { ByteArrayInputStream(all) }
        val at: (String, Long) -> InputStream = { _, from ->
            asked.add(from)
            ByteArrayInputStream(all.copyOfRange(from.toInt().coerceAtMost(all.size), all.size))
        }
        return whole to at
    }

    @Test
    fun a_part_on_disk_is_continued_instead_of_downloaded_again() {
        val dir = tempDir()
        File(dir, "tts/test").mkdirs()
        File(dir, "tts/test/a.bin.part").writeBytes(byteArrayOf(1, 2))
        File(dir, "tts/test/b.bin").writeBytes(byteArrayOf(5, 6, 7))
        val asked = mutableListOf<Long>()
        val (whole, at) = rangedOpener(byteArrayOf(1, 2, 3, 4), asked)
        val out = TtsDownload.run(dir, model, whole, openAt = at)
        assertTrue(out.detail, out.ok)
        assertEquals("the request must start at the bytes already on disk", listOf(2L), asked)
        assertEquals(listOf<Byte>(1, 2, 3, 4), File(dir, "tts/test/a.bin").readBytes().toList())
        assertFalse(File(dir, "tts/test/a.bin.part").exists())
    }

    @Test
    fun a_server_that_ignores_the_range_gets_one_restart_not_a_broken_file() {
        val dir = tempDir()
        File(dir, "tts/test").mkdirs()
        File(dir, "tts/test/a.bin.part").writeBytes(byteArrayOf(9, 9))
        File(dir, "tts/test/b.bin").writeBytes(byteArrayOf(5, 6, 7))
        var ranged = 0
        val whole: (String) -> InputStream = { ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)) }
        val at: (String, Long) -> InputStream = { _, _ ->
            ranged++
            throw com.builder.htmlapp.engine.ModelDownloader.RangeIgnored()
        }
        val out = TtsDownload.run(dir, model, whole, openAt = at)
        assertTrue(out.detail, out.ok)
        assertEquals(1, ranged)
        assertEquals(listOf<Byte>(1, 2, 3, 4), File(dir, "tts/test/a.bin").readBytes().toList())
    }

    @Test
    fun a_connection_that_dies_keeps_the_part_for_the_next_tap() {
        val dir = tempDir()
        File(dir, "tts/test").mkdirs()
        File(dir, "tts/test/b.bin").writeBytes(byteArrayOf(5, 6, 7))
        /* Two bytes already arrived on an earlier tap; this one sends a third and then dies. */
        File(dir, "tts/test/a.bin.part").writeBytes(byteArrayOf(1, 2))
        val asked = mutableListOf<Long>()
        val diesMidStream: (String, Long) -> InputStream = { _, from ->
            asked.add(from)
            object : InputStream() {
                var n = 0
                override fun read(): Int = if (n++ == 0) 3 else throw java.io.IOException("connection reset")
            }
        }
        val broken: (String) -> InputStream = { throw java.io.IOException("connection reset") }
        val out = TtsDownload.run(dir, model, broken, openAt = diesMidStream)
        assertFalse(out.detail, out.ok)
        assertTrue("the message must name the file: " + out.detail, out.detail.contains("a.bin"))
        assertTrue("the bytes that arrived must stay: " + out.detail, out.detail.contains("دوس تاني"))
        assertEquals("the part keeps what arrived", 3L, File(dir, "tts/test/a.bin.part").length())
        assertFalse("nothing half-written may sit where the engine looks", File(dir, "tts/test/a.bin").exists())
        assertFalse(TtsInstall.installed(dir, model))
    }

    @Test
    fun a_verified_file_gets_a_stamp_so_the_next_start_does_not_hash_it() {
        val dir = tempDir()
        val out = TtsDownload.run(dir, model, opener(mapOf("a.bin" to byteArrayOf(1, 2, 3, 4), "b.bin" to byteArrayOf(5, 6, 7))))
        assertTrue(out.detail, out.ok)
        val a = File(dir, "tts/test/a.bin")
        assertTrue("no stamp was written: " + TtsStamp.stampFor(a), TtsStamp.stampFor(a).isFile)
        assertTrue(TtsStamp.trusted(a, model.file("a.bin")!!))
    }
}
