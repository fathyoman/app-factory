package com.builder.htmlapp.ocr

import android.content.Context
import android.graphics.Bitmap

/**
 * The phone's door to the reader: the models are in the APK's assets, the image arrives as a
 * Bitmap, and the answer is text.
 *
 * The work itself is in [WaraqaEngine], which knows nothing about Android. This class only opens
 * the two asset files once, remembers why it could not, and scales a photo down before reading it.
 */
class WaraqaOcr(private val context: Context) {

    class Result(
        val text: String,
        val lines: Int,
        val ms: Long,
        val confidence: Double,
        val engine: String = ENGINE,
        /** How much the page was shrunk before reading: 1.0 means it was read as it came. */
        val scale: Double = 1.0,
    )

    @Volatile private var engine: WaraqaEngine? = null
    @Volatile private var failure: String? = null

    /** True only when both model files are in the APK and their sessions opened. Never a guess. */
    fun ready(): Boolean = open() != null

    /** Why it is not ready, in the words of whoever refused, or empty when it is ready. */
    fun why(): String = if (open() != null) "" else (failure ?: "not loaded")

    /** Why the line finder is not in use, or empty when it is. */
    fun finderWhy(): String = try {
        engine?.finderWhy() ?: ""
    } catch (t: Throwable) {
        ""
    }

    private fun open(): WaraqaEngine? {
        engine?.let { return it }
        synchronized(this) {
            engine?.let { return it }
            if (failure != null) return null
            return try {
                val reader = context.assets.open(MODEL).use { it.readBytes() }
                val finder = try {
                    context.assets.open(FINDER).use { it.readBytes() }
                } catch (t: Throwable) {
                    null
                }
                WaraqaEngine(reader, finder).also { engine = it }
            } catch (t: Throwable) {
                failure = t.javaClass.simpleName + ": " + (t.message ?: "")
                null
            }
        }
    }

    /** Read a JPEG or PNG the page handed over as base64, or null when it could not be decoded. */
    fun readBase64(base64: String): Result? {
        val bitmap = WaraqaPage.decodeBase64(base64) ?: return null
        return read(bitmap)
    }

    fun read(bitmap: Bitmap): Result? {
        val e = open() ?: return null
        val page = WaraqaPage.fromBitmap(bitmap)
        val r = e.readPage(page.gray)
        return Result(r.text, r.lines, r.ms, r.confidence, ENGINE, page.scale)
    }

    companion object {
        const val ENGINE = "waraqa-v1-int8"
        const val MODEL = "waraqa/v1-int8.onnx"
        const val FINDER = "waraqa/lines.onnx"
    }
}
