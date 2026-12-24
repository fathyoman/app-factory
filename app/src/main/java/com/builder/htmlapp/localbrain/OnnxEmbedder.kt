package com.builder.htmlapp.localbrain

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.nio.LongBuffer

/**
 * The on-device embedder: multilingual-e5-small (int8) on the ONNX Runtime already in the app.
 *
 * e5 wants a prefix on each side, "query: " for a question and "passage: " for a stored text, so
 * both sides are embedded here rather than by the caller. The vector is mean-pooled over the real
 * tokens only and normalised, which is how the model was trained; anything else would compare
 * fine against itself and badly against the truth.
 *
 * Nothing opens until both files are on disk and verified. A failure is kept and reported, never
 * retried silently on every search.
 */
class OnnxEmbedder(
    private val model: File,
    private val tokenizer: () -> UnigramTokenizer?
) : Embedder {

    companion object {
        const val NAME = "multilingual-e5-small-int8"
        const val DIMS = 384
        const val MAX_TOKENS = 128
        const val QUERY_PREFIX = "query: "
        const val PASSAGE_PREFIX = "passage: "
    }

    override val name: String = NAME

    @Volatile private var session: OrtSession? = null
    @Volatile private var env: OrtEnvironment? = null
    @Volatile private var tok: UnigramTokenizer? = null
    @Volatile private var failure: String? = null

    /** True only when the session is open. Never a guess. */
    fun ready(): Boolean = open() != null

    /** Why it is not ready, or empty when it is. */
    fun why(): String = if (open() != null) "" else (failure ?: "not-loaded")

    override fun embed(text: String): FloatArray? = run(PASSAGE_PREFIX + text)

    override fun embedQuery(text: String): FloatArray? = run(QUERY_PREFIX + text)

    private fun open(): OrtSession? {
        session?.let { return it }
        synchronized(this) {
            session?.let { return it }
            if (failure != null) return null
            return try {
                if (!model.isFile || model.length() == 0L) {
                    failure = "model-missing"
                    return null
                }
                val t = tokenizer() ?: run {
                    failure = "tokenizer-unreadable"
                    return null
                }
                val e = OrtEnvironment.getEnvironment()
                val opts = OrtSession.SessionOptions()
                opts.setIntraOpNumThreads(1)
                val s = e.createSession(model.absolutePath, opts)
                env = e
                tok = t
                session = s
                s
            } catch (t: Throwable) {
                failure = t.javaClass.simpleName + ": " + (t.message ?: "").take(120)
                null
            }
        }
    }

    private fun run(text: String): FloatArray? {
        val s = open() ?: return null
        val e = env ?: return null
        val t = tok ?: return null
        val ids = try { t.encode(text, MAX_TOKENS) } catch (x: Throwable) { return null }
        if (ids.size < 2) return null
        val shape = longArrayOf(1, ids.size.toLong())
        return try {
            val idBuf = LongBuffer.allocate(ids.size)
            idBuf.put(LongArray(ids.size) { ids[it].toLong() })
            idBuf.rewind()
            val maskBuf = LongBuffer.allocate(ids.size)
            maskBuf.put(LongArray(ids.size) { 1L })
            maskBuf.rewind()
            OnnxTensor.createTensor(e, idBuf, shape).use { idT ->
                OnnxTensor.createTensor(e, maskBuf, shape).use { maskT ->
                    val feed = HashMap<String, OnnxTensor>()
                    feed["input_ids"] = idT
                    feed["attention_mask"] = maskT
                    if (s.inputNames.contains("token_type_ids")) {
                        val zero = LongBuffer.allocate(ids.size)
                        zero.put(LongArray(ids.size))
                        zero.rewind()
                        OnnxTensor.createTensor(e, zero, shape).use { typeT ->
                            feed["token_type_ids"] = typeT
                            runFeed(s, feed, ids.size)
                        }
                    } else {
                        runFeed(s, feed, ids.size)
                    }
                }
            }
        } catch (x: Throwable) {
            failure = x.javaClass.simpleName + ": " + (x.message ?: "").take(120)
            null
        }
    }

    /** last_hidden_state is (1, tokens, 384); the pooled vector is the mean over the real tokens. */
    private fun runFeed(s: OrtSession, feed: Map<String, OnnxTensor>, tokens: Int): FloatArray {
        s.run(feed).use { out ->
            @Suppress("UNCHECKED_CAST")
            val seq = (out.get(0).value as Array<Array<FloatArray>>)[0]
            if (seq.isEmpty() || seq[0].isEmpty()) return FloatArray(0)
            val dims = seq[0].size
            val v = FloatArray(dims)
            var counted = 0
            for (row in seq) {
                counted++
                for (d in 0 until dims) v[d] += row[d]
            }
            if (counted > 1) for (d in 0 until dims) v[d] /= counted.toFloat()
            return EmbeddingMath.unit(v)
        }
    }
}
