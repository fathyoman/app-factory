package com.builder.htmlapp.localbrain

import org.json.JSONObject
import java.text.Normalizer

/**
 * The SentencePiece unigram tokenizer the embedding model was trained with, in Kotlin.
 *
 * The model file alone is not enough: text has to become the same ids the model saw in training,
 * or the vectors are noise. The vocabulary comes with the model download (`tokenizer.json`), and
 * this class turns it into ids with the standard Viterbi pass over the unigram scores.
 *
 * Only the pieces the model needs are here: NFKC normalisation, spaces turned into the metaspace
 * marker, a beginning and end token, and the unknown token for anything the vocabulary lacks.
 */
class UnigramTokenizer(
    private val vocab: Map<String, Int>,
    private val scores: FloatArray,
    private val unkId: Int,
    private val unkScore: Float,
    private val bos: Int,
    private val eos: Int
) {
    companion object {
        /** Longest piece worth trying. The vocabulary's longest real piece is far shorter. */
        const val MAX_PIECE = 32
        const val SPACE = '\u2581'

        /**
         * Read `tokenizer.json`. Returns null instead of guessing when the shape is not the one
         * this tokenizer knows: a wrong vocabulary would quietly ruin every vector.
         */
        fun parse(json: String): UnigramTokenizer? = try {
            val root = JSONObject(json)
            val m = root.getJSONObject("model")
            val arr = m.getJSONArray("vocab")
            val vocab = HashMap<String, Int>(arr.length() * 2)
            val scores = FloatArray(arr.length())
            for (i in 0 until arr.length()) {
                val row = arr.getJSONArray(i)
                val token = row.getString(0)
                val score = row.getDouble(1).toFloat()
                vocab[token] = i
                scores[i] = score
            }
            val unk = m.optInt("unk_id", vocab["<unk>"] ?: 3)
            var bos = vocab["<s>"] ?: 0
            var eos = vocab["</s>"] ?: 2
            val added = root.optJSONArray("added_tokens")
            if (added != null) {
                for (i in 0 until added.length()) {
                    val o = added.getJSONObject(i)
                    val content = o.optString("content", "")
                    val id = o.optInt("id", -1)
                    if (id < 0) continue
                    if (content == "<s>") bos = id
                    if (content == "</s>") eos = id
                }
            }
            val unkScore = if (unk in scores.indices) scores[unk] else -10f
            if (vocab.isEmpty()) null else UnigramTokenizer(vocab, scores, unk, unkScore, bos, eos)
        } catch (t: Throwable) {
            null
        }
    }

    /** ids for one text, with the beginning and end tokens, cut at [maxTokens]. */
    fun encode(text: String, maxTokens: Int = 256): IntArray {
        val ids = ArrayList<Int>(32)
        ids.add(bos)
        ids.addAll(pieces(normalize(text)))
        ids.add(eos)
        val n = if (maxTokens in 2..ids.size) maxTokens else ids.size
        return IntArray(n) { ids[it] }
    }

    /** NFKC, then every space becomes the metaspace marker, and the text starts with one. */
    fun normalize(text: String): String {
        val folded = Normalizer.normalize(text.trim(), Normalizer.Form.NFKC)
        val sb = StringBuilder(folded.length + 1)
        sb.append(SPACE)
        for (c in folded) sb.append(if (c == ' ' || c == '\t' || c == '\n' || c == '\r') SPACE else c)
        /* Collapse runs of the marker: the model never saw two in a row. */
        var out = sb.toString()
        while (out.contains("" + SPACE + SPACE)) out = out.replace("" + SPACE + SPACE, "" + SPACE)
        return out
    }

    /** Viterbi over the unigram scores: the highest-scoring segmentation wins. */
    private fun pieces(s: String): List<Int> {
        val n = s.length
        if (n == 0) return emptyList()
        val best = DoubleArray(n + 1) { Double.NEGATIVE_INFINITY }
        val from = IntArray(n + 1) { -1 }
        val idAt = IntArray(n + 1) { -1 }
        best[0] = 0.0
        for (i in 0 until n) {
            if (best[i] == Double.NEGATIVE_INFINITY) continue
            val stop = minOf(n, i + MAX_PIECE)
            var j = i + 1
            while (j <= stop) {
                val id = vocab[s.substring(i, j)]
                if (id != null) {
                    val cand = best[i] + scores[id]
                    if (cand > best[j]) {
                        best[j] = cand
                        from[j] = i
                        idAt[j] = id
                    }
                }
                j++
            }
            /* One character the vocabulary does not hold is one unknown token, never a dropped one. */
            val cand = best[i] + unkScore
            if (cand > best[i + 1]) {
                best[i + 1] = cand
                from[i + 1] = i
                idAt[i + 1] = unkId
            }
        }
        if (best[n] == Double.NEGATIVE_INFINITY) return emptyList()
        val out = ArrayList<Int>(n)
        var k = n
        while (k > 0 && from[k] >= 0) {
            out.add(idAt[k])
            k = from[k]
        }
        out.reverse()
        return out
    }
}
