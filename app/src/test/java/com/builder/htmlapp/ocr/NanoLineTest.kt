package com.builder.htmlapp.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The line side of "Nova sees": what goes into the recogniser and how its answer is read back.
 *
 * No model runs here. The frame sequences below are written by hand to be exactly what the model
 * would emit for the line, so a failure points at the decoding rule rather than at a download.
 */
class NanoLineTest {

    private fun vocab(vararg extra: String): NanoVocab {
        val tokens = StringBuilder("[\"<blank>\"")
        for (t in extra) tokens.append(",").append(t)
        tokens.append("]")
        return NanoVocab.parse("{\"blank\":0,\"tokens\":" + tokens + "}")
    }

    // ids: 1=م 2=ط 3=ع 4=space 5=3 6=5 7=0 8=.
    private val v = vocab(
        "[\"م\",0]", "[\"ط\",0]", "[\"ع\",0]", "[\" \",0]",
        "[\"3\",null]", "[\"5\",null]", "[\"0\",null]", "[\".\",null]"
    )

    @Test
    fun `a line comes back in reading order with its numbers the right way round`() {
        // The image, left to right: the price, then the space, then the letters of the word reversed.
        val frames = intArrayOf(5, 6, 8, 7, 0, 7, 4, 1, 3, 2, 1)
        assertEquals("مطعم 35.00", NanoLine.decode(frames, frames.size, v))
    }

    @Test
    fun `a repeated letter needs a blank between the two, as CTC says`() {
        // م م with no blank between them is one letter; with a blank it is two.
        assertEquals("م", NanoLine.decode(intArrayOf(1, 1, 1), 3, v))
        assertEquals("مم", NanoLine.decode(intArrayOf(1, 0, 1), 3, v))
    }

    @Test
    fun `only the frames that belong to the line are read`() {
        // م ع ط م is the word as it appears across the image; the four frames after it belong to
        // something else and must not be read.
        val frames = intArrayOf(1, 3, 2, 1, 4, 1, 1, 1)
        assertEquals("مطعم", NanoLine.decode(frames, 4, v))
    }

    @Test
    fun `an empty line is empty, not a stray letter`() {
        assertEquals("", NanoLine.decode(intArrayOf(0, 0, 0), 3, v))
    }

    @Test
    fun `a mark stays on its own letter while the run beside it is reversed`() {
        val vv = NanoVocab.parse(
            "{\"blank\":0,\"tokens\":[\"<blank>\",[\"ب\",1],[\"د\",0],[\"7\",null]]}"
        )
        // Image left to right: "7", space, ب with a fatha, د. Read the other way: د, بَ, space, 7 -
        // the mark travels with its own letter and the digit does not pick up the fatha.
        assertEquals("دبَ 7", NanoLine.decode(intArrayOf(3, 4, 1, 2), 4, vv))
    }

    @Test
    fun `a crop is resized to 32 pixels and its width is a multiple of four`() {
        val w = 200
        val h = 40
        val px = ByteArray(w * h) { 240.toByte() }
        for (y in 10 until 30) for (x in 20 until 180) px[y * w + x] = 10
        val crop = GrayPage(w, h, px)
        val p = NanoLine.prepare(crop)
        assertEquals(32, p.ink.size / p.width)
        assertEquals("width must be a multiple of 4", 0, p.width % 4)
        assertTrue("a wider crop must give a wider line", p.width > 32)
    }

    @Test
    fun `ink is one and paper is zero`() {
        val w = 64
        val h = 32
        val px = ByteArray(w * h) { 255.toByte() }
        for (y in 0 until h) for (x in 0 until 16) px[y * w + x] = 0
        val p = NanoLine.prepare(GrayPage(w, h, px))
        val mid = 16
        assertTrue("dark side should be near 1", p.ink[mid * p.width + 2] > 0.9f)
        assertTrue("light side should be near 0", p.ink[mid * p.width + p.width - 2] < 0.1f)
    }

    @Test
    fun `the vocab is read from the model's own json`() {
        val parsed = NanoVocab.parse("{\"blank\":0,\"tokens\":[\"<blank>\",[\"ش\",8],[\"9\",null]]}")
        assertEquals(3, parsed.size)
        assertTrue(parsed.isBlank(0))
        assertEquals('ش', parsed.letter(1))
        assertEquals("the shadda class", "\u0651", parsed.mark(1))
        assertEquals('9', parsed.letter(2))
        assertEquals("a digit carries no mark", "", parsed.mark(2))
    }
}
