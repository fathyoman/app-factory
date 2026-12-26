package com.builder.htmlapp.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * Reading a printed Arabic page: two ONNX models from waraqa (Apache-2.0,
 * https://github.com/ieasybooks/waraqa), both CPU and quantised.
 *
 *  - the line finder (4.6 MB) is PP-OCRv5's mobile DBNet detector. It says where the lines are,
 *    which is what a page of print needs: the blank rows between lines are not reliable where
 *    harakat hang below the baseline and footnotes sit close to the text.
 *  - the reader (14.4 MB, 223-character alphabet) takes one line and gives back its characters.
 *
 * Weights are fetched by `scripts/fetch-waraqa-model.sh` with a pinned checksum, never committed.
 * The page arithmetic is in [WaraqaGray], the reading order in [WaraqaBidi]; this class owns the
 * sessions, the line batching and the CTC decode. It imports nothing from Android, so the same
 * code that runs on the phone runs in `qa/waraqa` against a real page image.
 */
internal class WaraqaEngine(readerBytes: ByteArray, finderBytes: ByteArray?) {

    class Result(val text: String, val lines: Int, val ms: Long, val confidence: Double)

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val reader: OrtSession
    private val finder: OrtSession?
    private var finderFailure: String? = null
    private val alphabet: List<String>
    private val lineHeight: Int
    private val maxWidth: Int

    init {
        reader = env.createSession(readerBytes, OrtSession.SessionOptions())
        val meta = reader.metadata.customMetadata
        alphabet = WaraqaVocab.parse(meta["alphabet"] ?: "")
        lineHeight = meta["line_height"]?.trim()?.toIntOrNull() ?: 64
        maxWidth = meta["max_width"]?.trim()?.toIntOrNull() ?: 2048
        finder = if (finderBytes == null) null else try {
            env.createSession(finderBytes, OrtSession.SessionOptions())
        } catch (t: Throwable) {
            // Without it the reader falls back to the blank rows between lines.
            finderFailure = t.javaClass.simpleName + ": " + (t.message ?: "")
            null
        }
    }

    /** Why the line finder is not in use, or empty when it is. */
    fun finderWhy(): String = finderFailure ?: ""

    /** Why lines were skipped, or empty when every line was read. */
    var lineFailure: String? = null
        private set

    fun readPage(page: WaraqaGray): Result {
        lineFailure = null
        val t0 = System.currentTimeMillis()
        val boxes = if (finder == null) null else try {
            findLines(page)
        } catch (t: Throwable) {
            finderFailure = t.javaClass.simpleName + ": " + (t.message ?: "")
            null
        }
        val crops = WaraqaImage.lineCrops(page, boxes)
        if (crops.isEmpty()) return Result("", 0, System.currentTimeMillis() - t0, 0.0)
        val texts = ArrayList<String>(crops.size)
        var confSum = 0.0
        var skipped = 0
        var lastLineError: String? = null
        for (crop in crops) {
            val prepared = WaraqaImage.scaleToHeight(crop, lineHeight, maxWidth)
            /* سطر واحد بيفشل مش سبب يوقّع الصفحة كلها: بنعدّيه وبنكمل، وبنحتفظ بالسبب. */
            val line = try {
                readLine(prepared)
            } catch (t: Throwable) {
                skipped++
                if (lastLineError == null) lastLineError = t.javaClass.simpleName + ": " + (t.message ?: "")
                null
            } ?: continue
            if (line.text.isNotBlank()) {
                texts.add(line.text)
                confSum += line.confidence
            }
        }
        val confidence = if (texts.isEmpty()) 0.0 else confSum / texts.size
        if (skipped > 0) lineFailure = "$skipped line(s) could not be read: " + (lastLineError ?: "")
        return Result(texts.joinToString("\n"), texts.size, System.currentTimeMillis() - t0, confidence)
    }

    /**
     * Where the lines are: the detector's probability map, row by row. A row of print is a row
     * where the map is high across the page, and a gap between lines is where it drops. waraqa
     * turns the same map into contours and unclipped quads, but it keeps only the top and bottom
     * of each quad (see its `finder_rows`), so the projection answers the same question without
     * the geometry.
     */
    private fun findLines(gray: WaraqaGray): List<FloatArray>? {
        val f = finder ?: return null
        val longSide = 960
        val longest = maxOf(gray.w, gray.h)
        val ratio = if (longest > longSide) longSide.toDouble() / longest else 1.0
        /* المضاعف بيتقرّب لتحت مش لفوق: التقريب لفوق بيوسّع الصورة عن آخر محتوى فيها، وبعدها
           الـResize جوه الموديل بيطلب شكل بسطر واحد زيادة ويرمي (شوفناه على صفحة ٩٨٤ بكسل). */
        val rh = maxOf((Math.floor(gray.h * ratio / 32.0) * 32).toInt(), 32)
        val rw = maxOf((Math.floor(gray.w * ratio / 32.0) * 32).toInt(), 32)
        val small = gray.resized(rw, rh)
        // three channels, ImageNet mean and std, channel first: how the detector was exported
        val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
        val std = floatArrayOf(0.229f, 0.224f, 0.225f)
        val plane = rw * rh
        val buf = FloatBuffer.allocate(3 * plane)
        for (c in 0 until 3) {
            for (i in 0 until plane) {
                val v = (small.px[i].toInt() and 0xFF) / 255.0f
                buf.put(c * plane + i, (v - mean[c]) / std[c])
            }
        }
        var prob = FloatArray(0)
        var ph = 0
        var pw = 0
        OnnxTensor.createTensor(env, buf, longArrayOf(1, 3, rh.toLong(), rw.toLong())).use { tensor ->
            f.run(mapOf(f.inputNames.first() to tensor)).use { out ->
                @Suppress("UNCHECKED_CAST")
                val map = out[0].value as Array<Array<Array<FloatArray>>>
                ph = map[0][0].size
                pw = if (ph > 0) map[0][0][0].size else 0
                prob = FloatArray(ph * pw)
                for (y in 0 until ph) {
                    val row = map[0][0][y]
                    for (x in 0 until pw) prob[y * pw + x] = row[x]
                }
            }
        }
        if (ph == 0 || pw == 0) return null
        val threshold = 0.3f
        val minFraction = 0.01f
        val textRow = BooleanArray(ph)
        for (y in 0 until ph) {
            var hit = 0
            for (x in 0 until pw) if (prob[y * pw + x] > threshold) hit++
            textRow[y] = hit.toFloat() / pw > minFraction
        }
        val sy = gray.h.toDouble() / ph
        val boxes = ArrayList<FloatArray>()
        var y = 0
        while (y < ph) {
            if (textRow[y]) {
                var end = y
                while (end + 1 < ph && textRow[end + 1]) end++
                boxes.add(floatArrayOf(0f, (y * sy).toFloat(), gray.w.toFloat(), ((end + 1) * sy).toFloat()))
                y = end + 1
            } else y++
        }
        if (System.getenv("WARAQA_DEBUG") == "1") {
            var peak = 0f
            for (v in prob) if (v > peak) peak = v
            System.err.println("DEBUG map=" + ph + "x" + pw + " peak=" + peak + " boxes=" + boxes.size)
        }
        return boxes
    }

    private class Line(val text: String, val confidence: Double)

    private fun readLine(line: WaraqaGray): Line? {
        val padRight = 16
        val width = (line.w + padRight + 3) / 4 * 4
        val buf = FloatBuffer.allocate(lineHeight * width)
        val ink = WaraqaImage.ink(line)
        for (y in 0 until lineHeight) {
            for (x in 0 until line.w) buf.put(y * width + x, ink[y * line.w + x])
        }
        /* العرض اللي الموديل بيتقال عليه هو عرض التنسور نفسه بعد الحشو، مش عرض السطر قبل
           الحشو: لو اختلفوا، الـResize جوه الموديل بيطلب شكل غير اللي في الـbuffer وبيرمي. */
        val lengths = LongBuffer.allocate(1).put(0, width.toLong())
        var text = ""
        var confidence = 0.0
        OnnxTensor.createTensor(env, buf, longArrayOf(1, 1, lineHeight.toLong(), width.toLong())).use { image ->
            OnnxTensor.createTensor(env, lengths, longArrayOf(1)).use { widths ->
                reader.run(mapOf("image" to image, "widths" to widths)).use { out ->
                    @Suppress("UNCHECKED_CAST")
                    val logprobs = out[0].value as Array<Array<FloatArray>>
                    /* الشكل التاني بيختلف مع نسخة الـruntime: [1] بيرجع long[] و[1,1] بيرجع
                       long[][]. الاتنين بيتقروا بدل ما الصفحة كلها تفشل على شكل واحد. */
                    val outLengths = when (val v = out[1].value) {
                        is Array<*> -> (v[0] as LongArray)
                        is LongArray -> v
                        else -> LongArray(0)
                    }
                    val frames = minOf(outLengths[0].toInt(), logprobs[0].size)
                    val sb = StringBuilder()
                    var previous = 0
                    var sum = 0.0
                    var n = 0
                    for (frame in 0 until frames) {
                        val row = logprobs[0][frame]
                        var best = 0
                        var bestV = Float.NEGATIVE_INFINITY
                        for (c in row.indices) if (row[c] > bestV) { bestV = row[c]; best = c }
                        if (best != 0 && best != previous) {
                            val ch = alphabet.getOrNull(best - 1)
                            if (ch != null) {
                                sb.append(ch)
                                sum += Math.exp(bestV.toDouble())
                                n++
                            }
                        }
                        previous = best
                    }
                    text = WaraqaBidi.logical(sb.toString()).trim()
                    confidence = if (n == 0) 0.0 else sum / n
                }
            }
        }
        return Line(text, confidence)
    }
}

/** The model's 223-character alphabet, from the ONNX metadata (a JSON array of strings). */
internal object WaraqaVocab {
    fun parse(json: String): List<String> {
        val out = ArrayList<String>()
        if (json.isBlank()) return out
        var i = 0
        while (i < json.length) {
            if (json[i] == '"') {
                val sb = StringBuilder()
                i++
                while (i < json.length && json[i] != '"') {
                    if (json[i] == '\\' && i + 1 < json.length) {
                        when (json[i + 1]) {
                            'n' -> sb.append('\n')
                            't' -> sb.append('\t')
                            'r' -> sb.append('\r')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'u' -> {
                                if (i + 5 < json.length) {
                                    val code = json.substring(i + 2, i + 6).toIntOrNull(16)
                                    if (code != null) {
                                        sb.append(code.toChar())
                                        i += 4
                                    }
                                }
                            }
                            else -> sb.append(json[i + 1])
                        }
                        i += 2
                    } else {
                        sb.append(json[i])
                        i++
                    }
                }
                out.add(sb.toString())
            }
            i++
        }
        return out
    }
}
