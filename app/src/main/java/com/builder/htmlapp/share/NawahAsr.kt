package com.builder.htmlapp.share

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import com.builder.htmlapp.engine.asr.AsrChunker
import com.builder.htmlapp.engine.asr.AsrFeatures
import com.builder.htmlapp.engine.asr.AsrFiles
import com.builder.htmlapp.engine.asr.AsrRecognizer
import com.builder.htmlapp.engine.asr.AsrWindowResult
import com.builder.htmlapp.engine.asr.Transcript
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.exp
import kotlin.math.ln

/**
 * The on-device recogniser: Nawah-ASR-60M int8, a parakeet TDT transducer run on ONNX Runtime.
 *
 * Shapes, taken from the graphs themselves:
 *   encoder  features [1,128,frames]      -> encoded [1,frames/8,384]
 *   decoder  token [1,1], h/c [2,1,320]   -> pred [1,384], h/c out
 *   joiner   enc [1,384], pred [1,384]    -> logits [1,1029] (1024 tokens + 5 durations)
 *
 * Long audio is cut into 15 s windows by AsrChunker before it reaches the encoder, because
 * the encoder's memory grows about 14 MB per second of audio.
 */
class NawahAsr(private val ctx: Context, private val dir: File?) : AsrRecognizer {

    companion object {
    /**
     * تقدّم إطار في حلقة TDT، وهو المكان الوحيد اللي بيقرر ازاي t و emitted بيتغيّروا.
     *
     * ليه دالة لوحدها: عشان تتقاس في تست JVM من غير محرك onnx. القاعدة:
     *  - إطار فاضي (blank): t بيتقدّم بـmax(dur,1) والعدّاد يرجع صفر.
     *  - توكن: t بيتقدّم بـdur، والعدّاد بيزيد. لو المدة صفر **و** وصلنا سقف التوكنات،
     *    بنجبر تقدّم إطار واحد — من غير كده الحلقة تقدر تلف للأبد.
     */
    internal fun advanceFrame(t: Int, dur: Int, emitted: Int, blank: Boolean, maxSymbols: Int = MAX_SYMBOLS): Pair<Int, Int> {
        if (blank) return Pair(t + maxOf(dur, 1), 0)
        val e = emitted + 1
        if (e >= maxSymbols) return Pair(t + maxOf(dur, 1), 0)
        return Pair(t + dur, e)
    }

        const val MODEL_ID = "nawah-asr-60m-int8"
        const val ENCODER = "encoder.int8.onnx"
        const val DECODER = "decoder.onnx"
        const val JOINER = "joiner.onnx"
        const val TOKENIZER = "tokenizer_bpe1024.json"
        const val VOCAB = 1024
        const val PRED_DIM = 384
        const val PRED_HIDDEN = 320
        const val PRED_LAYERS = 2
        const val MAX_SYMBOLS = 10

        /**
         * Diagnostics only: what the last transcribe() produced. Written once after the decode
         * loop, read by the diagnostics screen. It cannot change the decode path.
         */
        @Volatile var lastTokenCount: Int = 0
        @Volatile var lastRawText: String = ""

        /** آخر فشل حقيقي في التفريغ، عشان يظهر بدل ما يتشال في صمت. */
        @Volatile var lastError: String? = null
        val DURATIONS = intArrayOf(0, 1, 2, 3, 4)

        /**
         * Where the installer drops the five pinned files. This has to be AsrModelInstall's own
         * directory, not a subdirectory of it: if the two disagree the downloader fills one
         * folder and the recogniser looks in another, and the phone silently reports "not
         * installed" forever while the model sits on disk.
         */
        fun defaultDir(ctx: Context): File = AsrModelInstall.dir(ctx)
    }

    private val features = AsrFeatures()
    private var env: OrtEnvironment? = null
    private var encoder: OrtSession? = null
    private var decoder: OrtSession? = null
    private var joiner: OrtSession? = null
    private var vocab: Array<String> = emptyArray()

    override fun modelId(): String = MODEL_ID

    override fun isReady(): Boolean {
        val d = dir ?: return false
        return listOf(ENCODER, DECODER, JOINER, TOKENIZER).all { File(d, it).isFile }
    }

    override fun transcribe(samples: ShortArray, sampleRate: Int): Transcript? {
        if (!isReady() || samples.isEmpty()) return null
        val started = System.currentTimeMillis()
        val pcm = if (sampleRate != AsrFiles.MODEL_SAMPLE_RATE) {
            AsrChunker.resample(samples, sampleRate, AsrFiles.MODEL_SAMPLE_RATE)
        } else {
            samples
        }
        val parts = ArrayList<String>()
        var probSum = 0.0
        var probCount = 0
        for (w in AsrChunker.windows(pcm.size, AsrFiles.MODEL_SAMPLE_RATE)) {
            val seg = pcm.copyOfRange(w.startSample, w.endSample)
            val r = decode(seg) ?: continue
            if (r.text.isNotBlank()) parts.add(r.text)
            probSum += r.confidence * r.tokens
            probCount += r.tokens
        }
        val text = AsrChunker.stitch(parts).trim()
        lastTokenCount = probCount
        lastRawText = parts.joinToString(" ")
        /* النص الموجود هو الدليل، مش العدّاد. العدّاد صفر معناها إن آخر إطار سكوت، مش إن
           الجملة مش موجودة. */
        if (text.isBlank()) return null
        return Transcript(
            text = text,
            confidence = if (probCount > 0) probSum / probCount else 0.0,
            modelId = MODEL_ID,
            tookMs = System.currentTimeMillis() - started,
            parts = parts
        )
    }

    private class Piece(val text: String, val confidence: Double, val tokens: Int)

    @Synchronized
    private fun sessions(): Boolean {
        if (encoder != null && decoder != null && joiner != null) return true
        val d = dir ?: return false
        return try {
            val e = OrtEnvironment.getEnvironment()
            val opts = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(2)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            env = e
            encoder = e.createSession(File(d, ENCODER).absolutePath, opts)
            decoder = e.createSession(File(d, DECODER).absolutePath, opts)
            joiner = e.createSession(File(d, JOINER).absolutePath, opts)
            vocab = readVocab(File(d, TOKENIZER))
            true
        } catch (t: Throwable) {
            lastError = "sessions: " + t.javaClass.simpleName + ": " + (t.message ?: "")
            encoder = null; decoder = null; joiner = null
            false
        }
    }

    private fun decode(seg: ShortArray): Piece? {
        if (!sessions()) return null
        val e = env ?: return null
        val enc = encoder ?: return null
        val dec = decoder ?: return null
        val joi = joiner ?: return null

        val flat = features.flatMelFirst(seg)
        val frames = flat.size / AsrFeatures.MEL_BINS
        if (frames <= 0) return null

        val encoded: Array<FloatArray>
        OnnxTensor.createTensor(e, FloatBuffer.wrap(flat), longArrayOf(1, AsrFeatures.MEL_BINS.toLong(), frames.toLong())).use { t ->
            enc.run(mapOf("features" to t)).use { r ->
                @Suppress("UNCHECKED_CAST")
                val v = (r.get(0) as OnnxTensor).value as Array<Array<FloatArray>>
                encoded = Array(v[0].size) { i -> v[0][i].copyOf() }
            }
        }
        if (encoded.isEmpty()) return null

        var h = FloatArray(PRED_LAYERS * PRED_HIDDEN)
        var c = FloatArray(PRED_LAYERS * PRED_HIDDEN)
        val first = decoderStep(e, dec, 0L, h, c) ?: return null
        var pred = first.pred
        h = first.h
        c = first.c

        val sb = StringBuilder()
        var probSum = 0.0
        var emitted = 0
        /* عدد التوكنات في الشباك كله، مش العدّاد اللي بيتصفّر عند كل إطار فاضي. التاني كان
           بيوصل صفر لو الشباك خلص على سكوت، و[AsrWindowResult.of] بيرجّعه كعدد توكنات،
           و[transcribe] كان بيرمي النص لما العدد صفر — يعني كل جملة حقيقية كانت بتختفي
           لأن آخر إطار فيها سكوت. */
        var tokensTotal = 0
        var t = 0
        // The joiner returns 1024 token logits followed by 5 duration logits, and decoding takes
        // both argmaxes: on blank advance by max(duration, 1), on a token emit it, step the
        // predictor and advance by the duration. One argmax over all 1029 was the bug that made
        // every frame look like a duration.
        /* حارس مطلق: كل دورة لازم تقدّم حاجة، والحارس ده بيمنع أي لفّ أبدي لو حصل شكل مش متوقع. */
        var guard = 0
        val guardMax = encoded.size * (MAX_SYMBOLS + 2) + 64
        while (t < encoded.size) {
            if (++guard > guardMax) break
            val logits = join(e, joi, encoded[t], pred) ?: return null
            val tok = argmax(logits, 0, VOCAB)
            /* argmax بيرجع الفهرس المطلق في المصفوفة (١٠٢٤..١٠٢٨ لمدة)، فطرح VOCAB هو اللي
               يحوّله لرقم مدة. من غير الطرح ده كل جملة كانت بتقع بـArrayIndexOutOfBounds
               (١٠٢٥ في مصفوفة طولها ٥) والاستثناء كان بيتبلع فوق فترجع null — يعني نوفا
               كانت بتسمع وما بتفهمش أبدًا، والسبب هنا مش في الموديل. */
            val dur = DURATIONS[argmax(logits, VOCAB, logits.size) - VOCAB]
            val blank = tok == 0
            if (!blank) {
                sb.append(vocab.getOrElse(tok) { "" })
                probSum += ln(softmax(logits, tok, VOCAB))
                tokensTotal++
                val next = decoderStep(e, dec, tok.toLong(), h, c) ?: return null
                pred = next.pred; h = next.h; c = next.c
            }
            /* مدة صفر مع توكن مش فاضي كانت بتخلّي t ثابت، وemitted بيتصفّر عند MAX_SYMBOLS،
               فالحلقة تقدر تلف للأبد. التقدّم بقى مضمون في advanceFrame. */
            val step = advanceFrame(t, dur, emitted, blank)
            t = step.first; emitted = step.second
        }
        // A blank last frame puts the counter back to zero. That is not a reason to drop the
        // window's text: it only means the window ended on silence. Only a window that decoded
        // no text at all answers empty, so silence still answers nothing.
        val out = AsrWindowResult.of(sb.toString(), probSum, tokensTotal) ?: return Piece("", 0.0, 0)
        return Piece(out.text, out.confidence, out.tokens)
    }

    private class Step(val pred: FloatArray, val h: FloatArray, val c: FloatArray)

    private fun decoderStep(e: OrtEnvironment, dec: OrtSession, token: Long, h: FloatArray, c: FloatArray): Step? = try {
        OnnxTensor.createTensor(e, LongBuffer.wrap(longArrayOf(token)), longArrayOf(1, 1)).use { tok ->
            OnnxTensor.createTensor(e, FloatBuffer.wrap(h), longArrayOf(PRED_LAYERS.toLong(), 1, PRED_HIDDEN.toLong())).use { ht ->
                OnnxTensor.createTensor(e, FloatBuffer.wrap(c), longArrayOf(PRED_LAYERS.toLong(), 1, PRED_HIDDEN.toLong())).use { ct ->
                    dec.run(mapOf("token" to tok, "h" to ht, "c" to ct)).use { r ->
                        @Suppress("UNCHECKED_CAST")
                        val pred = ((r.get(0) as OnnxTensor).value as Array<FloatArray>)[0].copyOf()
                        @Suppress("UNCHECKED_CAST")
                        val hOut = (r.get(1) as OnnxTensor).value as Array<Array<FloatArray>>
                        @Suppress("UNCHECKED_CAST")
                        val cOut = (r.get(2) as OnnxTensor).value as Array<Array<FloatArray>>
                        Step(pred, flatten(hOut), flatten(cOut))
                    }
                }
            }
        }
    } catch (t: Throwable) {
        lastError = "decoder: " + t.javaClass.simpleName + ": " + (t.message ?: "")
        null
    }

    private fun join(e: OrtEnvironment, joi: OrtSession, enc: FloatArray, pred: FloatArray): FloatArray? = try {
        OnnxTensor.createTensor(e, FloatBuffer.wrap(enc), longArrayOf(1, PRED_DIM.toLong())).use { et ->
            OnnxTensor.createTensor(e, FloatBuffer.wrap(pred), longArrayOf(1, PRED_DIM.toLong())).use { pt ->
                joi.run(mapOf("enc" to et, "pred" to pt)).use { r ->
                    @Suppress("UNCHECKED_CAST")
                    ((r.get(0) as OnnxTensor).value as Array<FloatArray>)[0].copyOf()
                }
            }
        }
    } catch (t: Throwable) {
        lastError = "joiner: " + t.javaClass.simpleName + ": " + (t.message ?: "")
        null
    }

    private fun flatten(a: Array<Array<FloatArray>>): FloatArray {
        val out = FloatArray(a.size * a[0].size * a[0][0].size)
        var i = 0
        for (layer in a) for (row in layer) for (v in row) out[i++] = v
        return out
    }

    private fun argmax(a: FloatArray, from: Int, to: Int): Int {
        var best = from
        for (i in from + 1 until to) if (a[i] > a[best]) best = i
        return best
    }

    /**
     * Probability of [at] within the first [to] logits (the tokens, not the durations). The
     * duration logits are a different distribution; including them in the normalisation made every
     * confidence read near zero, and the gate then treated every real sentence as a weak guess.
     */
    private fun softmax(a: FloatArray, at: Int, to: Int = a.size): Double {
        var max = a[0]
        for (i in 0 until to) if (a[i] > max) max = a[i]
        var sum = 0.0
        for (i in 0 until to) sum += exp((a[i] - max).toDouble())
        return exp((a[at] - max).toDouble()) / sum
    }

    private fun readVocab(f: File): Array<String> {
        val out = Array(VOCAB) { "" }
        val root = JSONObject(f.readText())
        val model = root.optJSONObject("model")
        val vocabObj = model?.optJSONObject("vocab") ?: root.optJSONObject("vocab")
        if (vocabObj != null) {
            for (key in vocabObj.keys()) {
                val id = vocabObj.optInt(key, -1)
                if (id in 0 until VOCAB) out[id] = key
            }
            return out
        }
        val arr: JSONArray? = root.optJSONArray("vocab") ?: root.optJSONArray("id_to_token")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val item = arr.opt(i)
                when (item) {
                    is JSONArray -> {
                        val tok = item.optString(0)
                        val id = item.optInt(1, i)
                        if (id in 0 until VOCAB) out[id] = tok
                    }
                    is String -> if (i < VOCAB) out[i] = item
                    else -> {}
                }
            }
        }
        return out
    }
}
