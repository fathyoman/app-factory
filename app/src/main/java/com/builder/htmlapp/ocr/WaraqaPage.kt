package com.builder.htmlapp.ocr

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64

/**
 * The Bitmap door to the page arithmetic: decode what the page sent, and turn a photo into the
 * grayscale page [WaraqaOcr] reads.
 *
 * A phone photo can be 12 megapixels; the reader does not need more than about 2,000 px on the
 * long side to read print, and holding the whole photo as one byte per pixel plus its masks is
 * what would run a phone out of memory. So the page is scaled down once here, and the factor is
 * reported back with the result instead of being hidden.
 */
internal object WaraqaPage {

    const val MAX_LONG_SIDE = 2000

    class Page(val gray: WaraqaGray, val scale: Double)

    fun decodeBase64(base64: String): Bitmap? {
        val raw = try {
            Base64.decode(base64, Base64.DEFAULT)
        } catch (t: Throwable) {
            return null
        }
        val bitmap = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: return null
        return upright(bitmap, exifOrientation(raw))
    }

    /**
     * A phone photo carries its rotation in EXIF, not in its pixels. Reading it as it arrives turns
     * a portrait page sideways, and sideways print is unreadable for both the finder and the
     * reader. The JPEG's orientation tag is read here and applied before anything else looks at
     * the image.
     */
    private fun upright(bitmap: Bitmap, orientation: Int): Bitmap {
        val m = android.graphics.Matrix()
        when (orientation) {
            2 -> m.setScale(-1f, 1f)
            3 -> m.setRotate(180f)
            4 -> m.setScale(1f, -1f)
            5 -> { m.setRotate(90f); m.postScale(-1f, 1f) }
            6 -> m.setRotate(90f)
            7 -> { m.setRotate(270f); m.postScale(-1f, 1f) }
            8 -> m.setRotate(270f)
            else -> return bitmap
        }
        return try {
            val out = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
            if (out !== bitmap) bitmap.recycle()
            out
        } catch (t: Throwable) {
            bitmap
        }
    }

    /** The EXIF orientation tag (0x0112) out of a JPEG's APP1 segment, or 1 when there is none. */
    internal fun exifOrientation(jpeg: ByteArray): Int {
        if (jpeg.size < 4 || (jpeg[0].toInt() and 0xFF) != 0xFF || (jpeg[1].toInt() and 0xFF) != 0xD8) return 1
        var i = 2
        while (i + 4 <= jpeg.size) {
            if ((jpeg[i].toInt() and 0xFF) != 0xFF) { i++; continue }
            val marker = jpeg[i + 1].toInt() and 0xFF
            if (marker == 0xD8 || marker == 0x01 || (marker in 0xD0..0xD7)) { i += 2; continue }
            if (marker == 0xDA || marker == 0xD9) return 1
            val len = ((jpeg[i + 2].toInt() and 0xFF) shl 8) or (jpeg[i + 3].toInt() and 0xFF)
            if (len < 2 || i + 2 + len > jpeg.size) return 1
            if (marker == 0xE1 && len >= 8 &&
                jpeg[i + 4] == 'E'.code.toByte() && jpeg[i + 5] == 'x'.code.toByte() &&
                jpeg[i + 6] == 'i'.code.toByte() && jpeg[i + 7] == 'f'.code.toByte()
            ) {
                val tiff = i + 10
                if (tiff + 8 > jpeg.size) return 1
                val big = jpeg[tiff] == 'M'.code.toByte()
                fun u16(p: Int): Int = if (big) {
                    ((jpeg[p].toInt() and 0xFF) shl 8) or (jpeg[p + 1].toInt() and 0xFF)
                } else {
                    ((jpeg[p + 1].toInt() and 0xFF) shl 8) or (jpeg[p].toInt() and 0xFF)
                }
                fun u32(p: Int): Int = if (big) {
                    ((jpeg[p].toInt() and 0xFF) shl 24) or ((jpeg[p + 1].toInt() and 0xFF) shl 16) or
                        ((jpeg[p + 2].toInt() and 0xFF) shl 8) or (jpeg[p + 3].toInt() and 0xFF)
                } else {
                    ((jpeg[p + 3].toInt() and 0xFF) shl 24) or ((jpeg[p + 2].toInt() and 0xFF) shl 16) or
                        ((jpeg[p + 1].toInt() and 0xFF) shl 8) or (jpeg[p].toInt() and 0xFF)
                }
                val ifd = tiff + u32(tiff + 4)
                if (ifd + 2 > jpeg.size) return 1
                val count = u16(ifd)
                for (k in 0 until count) {
                    val e = ifd + 2 + k * 12
                    if (e + 12 > jpeg.size) return 1
                    if (u16(e) == 0x0112) {
                        val v = u16(e + 8)
                        return if (v in 1..8) v else 1
                    }
                }
                return 1
            }
            i += 2 + len
        }
        return 1
    }

    fun fromBitmap(bitmap: Bitmap): Page {
        val longest = maxOf(bitmap.width, bitmap.height)
        val scale = if (longest > MAX_LONG_SIDE) MAX_LONG_SIDE.toDouble() / longest else 1.0
        val bmp = if (scale < 1.0) {
            Bitmap.createScaledBitmap(
                bitmap,
                maxOf(1, Math.round(bitmap.width * scale).toInt()),
                maxOf(1, Math.round(bitmap.height * scale).toInt()),
                true,
            )
        } else bitmap
        val w = bmp.width
        val h = bmp.height
        val argb = IntArray(w * h)
        bmp.getPixels(argb, 0, w, 0, 0, w, h)
        val px = ByteArray(w * h)
        for (i in argb.indices) {
            val c = argb[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            // luminance, then composite any transparency onto white paper
            val a = (c ushr 24) and 0xFF
            val y = (0.299 * r + 0.587 * g + 0.114 * b).toInt()
            val v = if (a == 255) y else (y * a + 255 * (255 - a)) / 255
            px[i] = v.toByte()
        }
        if (bmp !== bitmap) bmp.recycle()
        return Page(WaraqaGray(w, h, px), scale)
    }
}
