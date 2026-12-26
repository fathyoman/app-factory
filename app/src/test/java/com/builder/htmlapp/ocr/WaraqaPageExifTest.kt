package com.builder.htmlapp.ocr

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A phone photo carries its rotation in EXIF, not in its pixels.
 *
 * A page photographed upright is often stored sideways with an orientation tag saying "rotate 90".
 * Decoding it and reading it as it lies gives sideways print, which neither the line finder nor the
 * reader can make sense of. These are the tag values the parser has to get right, on JPEG headers
 * built here byte by byte.
 */
class WaraqaPageExifTest {

    private fun jpeg(orientation: Int?, bigEndian: Boolean = true): ByteArray {
        val out = ArrayList<Byte>()
        fun u8(v: Int) { out.add((v and 0xFF).toByte()) }
        fun u16(v: Int) { if (bigEndian) { u8(v shr 8); u8(v) } else { u8(v); u8(v shr 8) } }
        fun u16be(v: Int) { u8(v shr 8); u8(v) }
        fun u32(v: Int) {
            if (bigEndian) { u8(v shr 24); u8(v shr 16); u8(v shr 8); u8(v) }
            else { u8(v); u8(v shr 8); u8(v shr 16); u8(v shr 24) }
        }
        u8(0xFF); u8(0xD8)                                   // SOI
        if (orientation != null) {
            val len = 2 + 6 + 8 + 2 + 12 + 4
            u8(0xFF); u8(0xE1); u16be(len)                   // APP1 (segment lengths are big-endian)
            for (c in "Exif") u8(c.code)
            u8(0); u8(0)
            if (bigEndian) { u8('M'.code); u8('M'.code) } else { u8('I'.code); u8('I'.code) }
            u16(42)
            u32(8)                                           // IFD starts right after the header
            u16(1)                                           // one entry
            u16(0x0112)                                       // Orientation
            u16(3)                                           // SHORT
            u32(1)
            u16(orientation)
            u16(0)
            u32(0)                                           // no next IFD
        }
        u8(0xFF); u8(0xD9)                                   // EOI
        return out.toByteArray()
    }

    @Test
    fun aSidewaysPhotoSaysSo() {
        assertEquals(6, WaraqaPage.exifOrientation(jpeg(6)))
        assertEquals(8, WaraqaPage.exifOrientation(jpeg(8)))
        assertEquals(3, WaraqaPage.exifOrientation(jpeg(3)))
    }

    @Test
    fun littleEndianHeadersAreReadToo() {
        assertEquals(6, WaraqaPage.exifOrientation(jpeg(6, bigEndian = false)))
    }

    @Test
    fun anUprightPhotoIsLeftAlone() {
        assertEquals(1, WaraqaPage.exifOrientation(jpeg(1)))
        assertEquals(1, WaraqaPage.exifOrientation(jpeg(null)))
    }

    @Test
    fun somethingThatIsNotAJpegIsNotRotated() {
        assertEquals(1, WaraqaPage.exifOrientation(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte())))
        assertEquals(1, WaraqaPage.exifOrientation(ByteArray(0)))
    }

    @Test
    fun aTruncatedHeaderDoesNotCrash() {
        val full = jpeg(6)
        for (n in 0 until full.size) {
            WaraqaPage.exifOrientation(full.copyOf(n))
        }
    }
}
