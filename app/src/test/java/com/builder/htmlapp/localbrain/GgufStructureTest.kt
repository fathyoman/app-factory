package com.builder.htmlapp.localbrain

import java.io.File
import java.io.RandomAccessFile
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * A size and a magic number are not proof that a download finished. These tests write real GGUF
 * headers byte by byte and check what the walker makes of them: a whole header passes, a header that
 * declares more tensors than it carries does not, and one whose last tensor points past the end does
 * not either.
 */
class GgufStructureTest {

    @Rule @JvmField val tmp = TemporaryFolder()

    private fun u32(v: Long) = ByteArray(4) { i -> ((v shr (8 * i)) and 0xff).toByte() }
    private fun u64(v: Long) = ByteArray(8) { i -> ((v shr (8 * i)) and 0xff).toByte() }
    private fun str(s: String) = u64(s.toByteArray().size.toLong()) + s.toByteArray()

    private fun header(tensorsDeclared: Long, tensorOffsets: List<Long>): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        out.write("GGUF".toByteArray())
        out.write(u32(3))
        out.write(u64(tensorsDeclared))
        out.write(u64(1))
        out.write(str("general.alignment"))
        out.write(u32(4))
        out.write(u32(32))
        for (i in tensorOffsets.indices) {
            out.write(str("tensor.$i"))
            out.write(u32(1))
            out.write(u64(16))
            out.write(u32(0))
            out.write(u64(tensorOffsets[i]))
        }
        return out.toByteArray()
    }

    private fun file(name: String, header: ByteArray, totalBytes: Long): File {
        val f = File(tmp.root, name)
        RandomAccessFile(f, "rw").use { raf ->
            raf.write(header)
            if (totalBytes > header.size) raf.setLength(totalBytes)
        }
        return f
    }

    @Test
    fun a_whole_header_that_accounts_for_the_file_is_complete() {
        val f = file("whole.gguf", header(tensorsDeclared = 2, tensorOffsets = listOf(0L, 64L)), 4096)
        val s = GgufCheck.structure(f)
        assertTrue("reason: " + s.reason, s.complete)
        assertTrue("every declared tensor was walked", s.tensorsWalked == s.tensorsDeclared)
    }

    @Test
    fun a_header_that_declares_more_tensors_than_it_carries_is_not_complete() {
        /* Two ways the same lie shows up: the file stops at the metadata, or the metadata runs into
           padding. Both must be refused, because the count and the content disagree. */
        val cut = header(tensorsDeclared = 3, tensorOffsets = listOf(0L, 64L))
        val exact = file("short-exact.gguf", cut, cut.size.toLong())
        assertFalse("the file ends inside the header: " + GgufCheck.structure(exact).reason, GgufCheck.structure(exact).complete)
        val padded = file("short-padded.gguf", cut, 4096)
        val s = GgufCheck.structure(padded)
        assertFalse("the header runs into padding: " + s.reason, s.complete)
        assertTrue("and it says the header ends before its declared count: " + s.reason, s.reason.contains("declared count"))
    }

    @Test
    fun a_tensor_that_points_past_the_end_of_the_file_is_not_complete() {
        val f = file("past.gguf", header(tensorsDeclared = 1, tensorOffsets = listOf(999_999L)), 4096)
        val s = GgufCheck.structure(f)
        assertFalse("the file cannot be as long as the header claims: " + s.reason, s.complete)
        assertTrue("and it says why: " + s.reason, s.reason.contains("last tensor"))
    }

    @Test
    fun a_file_that_is_not_gguf_is_not_complete() {
        val f = File(tmp.root, "plain.bin")
        f.writeText("not a model")
        assertFalse(GgufCheck.structure(f).complete)
    }
}
