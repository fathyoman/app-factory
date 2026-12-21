package com.builder.htmlapp.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer

/**
 * Reading an image on the phone, with no network and no key.
 *
 * The model is the recogniser half of arabic-ocr-nano (1.85M parameters in two halves; only the
 * recogniser is shipped, 3.7 MB): it reads one line at a time, and the rows are found by [PageRows].
 * Weights: CC BY-SA 4.0, https://huggingface.co/ahmadsy/arabic-ocr-nano - see NOTICES.md.
 *
 * Measured on the receipt fixture with this exact path (Kotlin, onnxruntime, x86): 1.9% character
 * error on a clean render and 7.9% on a badly photographed copy, about 15 ms a line. Those numbers
 * come from a synthetic receipt; a real photo and a phone are still unmeasured.
 */
class NanoOcr(private val context: Context) {

    /** [scale] is how much the page was shrunk before reading: 1.0 means it was read as it came. */
    class Result(val text: String, val lines: Int, val ms: Long, val engine: String, val scale: Double = 1.0)

    @Volatile private var session: OrtSession? = null
    @Volatile private var vocab: NanoVocab? = null
    @Volatile private var env: OrtEnvironment? = null
    @Volatile private var failure: String? = null

    /** True only when both files are in the APK and the session opened. Never a guess. */
    fun ready(): Boolean = open() != null

    /** Why it is not ready, in the words of whoever refused, or empty when it is ready. */
    fun why(): String = if (open() != null) "" else (failure ?: "not loaded")

    private fun open(): OrtSession? {
        session?.let { return it }
        synchronized(this) {
            session?.let { return it }
            if (failure != null) return null
            return try {
                val e = OrtEnvironment.getEnvironment()
                val bytes = context.assets.open(MODEL).use { it.readBytes() }
                val v = context.assets.open(VOCAB).use { NanoVocab.parse(it.reader().readText()) }
                val s = e.createSession(bytes, OrtSession.SessionOptions())
                env = e
                vocab = v
                session = s
                s
            } catch (t: Throwable) {
                failure = t.javaClass.simpleName + ": " + (t.message ?: "")
                null
            }
        }
    }

    /** Read a JPEG or PNG the page handed over as base64, or null when it could not be decoded. */
    fun readBase64(base64: String): Result? {
        val raw = try {
            android.util.Base64.decode(base64, android.util.Base64.DEFAULT)
        } catch (t: Throwable) {
            return null
        }
        val bitmap = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: return null
        return read(bitmap)
    }

    fun read(bitmap: Bitmap): Result? {
        val s = open() ?: return null
        val v = vocab ?: return null
        val e = env ?: return null
        val t0 = System.currentTimeMillis()
        /* بلا قص للورق: المحاولة اللي كانت بتقص الورق من صورة على ترابيزة نجحت في القص لكن وقعت
           سطور على الصورة المصطنعة (7.9% بقت 57%)، فمش مفعّلة. صورة الإيصال الحقيقي على خلفية
           غامقة لسه مش شغالة، وهي مكتوبة كعيب مفتوح في qa/ocr-receipt/README.md. */
        var page = grey(bitmap)
        var flat = PageRows.flatten(page)
        var rows = PageRows.rows(flat)
        /* الخط الطويل بيتكبس على 32 بكسل جوه الموديل، فصورة بدقة عالية بتقرا أسوأ من صورة صغيرة
           (147 بكسل = 58.9% مقابل 29 بكسل = 1.5% على الإيصال المصطنع). فبنصغّر الصفحة لارتفاع
           سطر ~40 بكسل قبل القراية، وبنعيد إيجاد السطور على الصفحة الصغيرة. */
        var scale = 1.0
        val median = PageScale.medianRowHeight(rows)
        if (median > 0) {
            val f = PageScale.factorFor(median)
            if (f < 0.999) {
                page = PageScale.resize(page, f)
                flat = PageRows.flatten(page)
                rows = PageRows.rows(flat)
                scale = f
            }
        }
        if (rows.isEmpty()) return Result("", 0, System.currentTimeMillis() - t0, ENGINE, scale)
        val texts = ArrayList<String>(rows.size)
        for (row in rows) {
            val prepared = NanoLine.prepare(PageRows.crop(flat, row))
            val buf = FloatBuffer.allocate(prepared.width * NanoLine.HEIGHT)
            buf.put(prepared.ink)
            buf.rewind()
            OnnxTensor.createTensor(
                e, buf, longArrayOf(1, 1, NanoLine.HEIGHT.toLong(), prepared.width.toLong())
            ).use { tensor ->
                s.run(mapOf("lines" to tensor)).use { out ->
                    @Suppress("UNCHECKED_CAST")
                    val logits = out[0].value as Array<Array<FloatArray>>
                    val frames = logits[0].size
                    val ids = IntArray(frames)
                    for (f in 0 until frames) {
                        var best = 0
                        var bestV = Float.NEGATIVE_INFINITY
                        val row = logits[0][f]
                        for (c in row.indices) if (row[c] > bestV) { bestV = row[c]; best = c }
                        ids[f] = best
                    }
                    texts.add(NanoLine.decode(ids, prepared.width / 2, v))
                }
            }
        }
        return Result(texts.joinToString("\n"), rows.size, System.currentTimeMillis() - t0, ENGINE, scale)
    }

    /** The same grey conversion the model was measured with; no colour information is used. */
    private fun grey(bitmap: Bitmap): GrayPage {
        val w = bitmap.width
        val h = bitmap.height
        val px = ByteArray(w * h)
        val row = IntArray(w)
        for (y in 0 until h) {
            bitmap.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                val c = row[x]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                px[y * w + x] = ((r * 299 + g * 587 + b * 114) / 1000).toByte()
            }
        }
        return GrayPage(w, h, px)
    }

    companion object {
        const val MODEL = "ocr/rec.onnx"
        const val VOCAB = "ocr/vocab.json"
        const val ENGINE = "arabic-ocr-nano rec (offline)"
    }
}
