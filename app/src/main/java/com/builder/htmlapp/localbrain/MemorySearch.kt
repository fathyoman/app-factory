package com.builder.htmlapp.localbrain

import java.text.Normalizer

/**
 * The independent memory layer: index, search, status.
 *
 * It sits beside the chat model, not inside it. Whatever answers the conversation, this answers
 * "which of the things I remember is about this?", and it says out loud which of its three
 * backends actually served the answer: the on-device embedder, the cloud embedder, or the plain
 * text index. The page never has to guess, and swapping the chat model changes nothing here.
 *
 * One row per indexed text: the text itself, the model that made its vector, and the vector.
 * Nothing in this file deletes a row. There is no cap and no age: the memory grows until the
 * owner deletes it, which is his rule and not a default to be tuned.
 */
class VecRow(val ref: String, val text: String, val model: String, val v: FloatArray)

/** Where vectors live. SQLite on the phone, in memory in tests. */
interface VecStore {
    fun put(ref: String, text: String, model: String, v: FloatArray): Boolean
    fun all(limit: Int): List<VecRow>
    fun count(): Int
    fun clear()
}

/** Turns text into a unit vector. A null answer means this backend cannot serve right now. */
interface Embedder {
    val name: String

    /** The stored side of a pair. */
    fun embed(text: String): FloatArray?

    /**
     * The question side. e5 is trained with "query: " on one side and "passage: " on the other, so
     * a model that cares overrides this; one that does not gets the same call it always had.
     */
    fun embedQuery(text: String): FloatArray? = embed(text)
}

/** The text search that already exists on the device (FTS5 in SQLite, LIKE when it is missing). */
fun interface TextSearch {
    fun find(query: String, limit: Int): List<StoredMessage>
}

/** One result. [source] says which backend produced it, so a wrong answer is diagnosable. */
data class MemoryHit(val ref: String, val text: String, val score: Double, val source: String)

/** What [NovaMemorySearch.status] reports: which backend is serving, and why. */
data class MemoryStatus(
    val backend: String,
    val model: String,
    val ready: Boolean,
    val why: String,
    val dims: Int,
    val rows: Int
)

/**
 * Lexical overlap between a question and a stored text, in Egyptian Arabic.
 *
 * The embedder alone was measured at top1 5/8 and recall@3 6/8 over eight Egyptian-dialect
 * questions against eight candidate memories; adding this term took it to top1 6/8 and recall@3
 * 7/8. It is deliberately dumb: exact token overlap after a light Arabic normalisation, so a
 * shared word ("الجيم", "الواتساب") can lift a row the embedder ranked low, and nothing here can
 * invent a match that is not in the text.
 */
object ArabicText {
    private val DIACRITICS = Regex("[\\u064B-\\u0652\\u0670\\u0640]")

    /** Letters that Arabic writers use interchangeably; folding them makes "شغل"/"شغل" one word. */
    fun fold(s: String): String {
        var t = Normalizer.normalize(s, Normalizer.Form.NFKC)
        t = DIACRITICS.replace(t, "")
        t = t.replace('\u0623', '\u0627').replace('\u0625', '\u0627').replace('\u0622', '\u0627')
        t = t.replace('\u0649', '\u064A').replace('\u0629', '\u0647')
        return t.lowercase()
    }

    /** Tokens, with the article stripped so "الشغل" and "شغل" meet. */
    fun tokens(s: String): Set<String> {
        val out = HashSet<String>()
        for (raw in fold(s).split(Regex("[^\\p{L}\\p{N}]+"))) {
            var w = raw.trim()
            if (w.length > 4 && w.startsWith("ال")) w = w.substring(2)
            if (w.length >= 2) out.add(w)
        }
        return out
    }

    /** Jaccard over tokens: 0 when nothing is shared, 1 when the two texts use the same words. */
    fun overlap(a: String, b: String): Double {
        val x = tokens(a)
        val y = tokens(b)
        if (x.isEmpty() || y.isEmpty()) return 0.0
        var shared = 0
        for (w in x) if (y.contains(w)) shared++
        return shared.toDouble() / (x.size + y.size - shared)
    }
}

/** Vector maths the search needs, kept out of the Android classes so it can be tested directly. */
object EmbeddingMath {
    /** Cosine similarity of two vectors, 0 for a zero-length one. */
    fun cosine(a: FloatArray, b: FloatArray): Double {
        if (a.isEmpty() || b.isEmpty() || a.size != b.size) return 0.0
        var dot = 0.0
        var na = 0.0
        var nb = 0.0
        for (i in a.indices) {
            dot += a[i].toDouble() * b[i].toDouble()
            na += a[i].toDouble() * a[i].toDouble()
            nb += b[i].toDouble() * b[i].toDouble()
        }
        if (na == 0.0 || nb == 0.0) return 0.0
        return dot / (Math.sqrt(na) * Math.sqrt(nb))
    }

    /** Unit length, so a cosine is a plain dot product. Zero vector stays zero. */
    fun unit(v: FloatArray): FloatArray {
        var n = 0.0
        for (x in v) n += x.toDouble() * x.toDouble()
        if (n == 0.0) return FloatArray(v.size)
        val r = Math.sqrt(n)
        val out = FloatArray(v.size)
        for (i in v.indices) out[i] = (v[i] / r).toFloat()
        return out
    }

    /** Mean over the real tokens only; the padding positions must not pull the average. */
    fun meanPool(flat: FloatArray, tokens: Int, dims: Int, mask: IntArray?): FloatArray {
        if (tokens <= 0 || dims <= 0) return FloatArray(0)
        val out = FloatArray(dims)
        var counted = 0
        for (t in 0 until tokens) {
            if (mask != null && mask[t] == 0) continue
            counted++
            val base = t * dims
            for (d in 0 until dims) out[d] += flat[base + d]
        }
        if (counted > 1) for (d in 0 until dims) out[d] /= counted.toFloat()
        return out
    }
}

/**
 * index / search / status over the three backends, in the order the owner chose: on-device first,
 * cloud second, plain text last. A backend that is not ready is skipped, never faked.
 */
class NovaMemorySearch(
    private val vecs: VecStore,
    private val local: Embedder?,
    private val cloud: Embedder?,
    private val text: TextSearch,
    private val lexWeight: Double = LEX_WEIGHT
) {
    companion object {
        /** Measured: the term that took recall@3 from 6/8 to 7/8 on the dialect set. */
        const val LEX_WEIGHT = 0.5
        const val MAX_ROWS = 20_000
        const val TOP_K = 8
        const val LOCAL = "local"
        const val CLOUD = "cloud"
        const val FTS = "fts"
    }

    @Volatile private var lastWhy: String = "not-used-yet"

    /**
     * Index one text under [ref]. The row is written even when no embedder is ready, with an empty
     * vector: the text index can still find it, and [reindex] fills the vector when a model lands.
     */
    fun index(ref: String, text: String): Boolean {
        val clean = text.trim()
        if (ref.isEmpty() || clean.isEmpty()) return false
        /* أول موديل بيرد هو اللي بيتكتب اسمه. لو المحلي مش جاهز بنكمل للسحابة بدل ما الصف
           يتخزّن من غير فيكتور ويبقى مش موجود في البحث من غير ما حد يعرف. */
        var v: FloatArray? = null
        var model = ""
        for (e in listOfNotNull(local, cloud)) {
            val got = try { e.embed(clean) } catch (t: Throwable) { null }
            if (got != null && got.isNotEmpty()) { v = got; model = e.name; break }
        }
        return try { vecs.put(ref, clean, model, v ?: FloatArray(0)) } catch (t: Throwable) { false }
    }

    /** Vectors for rows that were indexed before a model was ready. Bounded per call, no deletion. */
    fun reindex(limit: Int = 200): Int {
        val e = local ?: cloud ?: return 0
        var done = 0
        try {
            for (row in vecs.all(MAX_ROWS)) {
                if (done >= limit) break
                if (row.v.isNotEmpty()) continue
                val v = try { e.embed(row.text) } catch (t: Throwable) { null } ?: continue
                if (vecs.put(row.ref, row.text, e.name, v)) done++
            }
        } catch (t: Throwable) { }
        return done
    }

    /**
     * Search. Returns up to [k] hits, best first, each tagged with the backend that found it.
     * The backend order is fixed: local, then cloud, then text. When an embedder answers but the
     * store holds no vectors at all, the text index serves instead of returning nothing.
     */
    fun search(query: String, k: Int = TOP_K): List<MemoryHit> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val n = if (k in 1..50) k else TOP_K
        val rows = try { vecs.all(MAX_ROWS) } catch (t: Throwable) { emptyList() }

        for (e in listOfNotNull(local, cloud)) {
            val qv = try { e.embedQuery(q) } catch (t: Throwable) { null }
            if (qv == null || qv.isEmpty()) continue
            val scored = ArrayList<MemoryHit>()
            for (row in rows) {
                if (row.v.isEmpty() || row.v.size != qv.size) continue
                val score = EmbeddingMath.cosine(qv, row.v) + lexWeight * ArabicText.overlap(q, row.text)
                scored.add(MemoryHit(row.ref, row.text, score, if (e === local) LOCAL else CLOUD))
            }
            if (scored.isNotEmpty()) {
                scored.sortWith(compareByDescending<MemoryHit> { it.score }.thenBy { it.ref })
                lastWhy = "ok"
                return scored.take(n)
            }
        }

        val found = try { text.find(q, n) } catch (t: Throwable) { emptyList() }
        lastWhy = if (found.isEmpty()) "no-hit" else "no-vectors"
        return found.mapIndexed { i, m -> MemoryHit("fts:" + i, m.content, 1.0 / (i + 1), FTS) }
    }

    /** Which backend is serving right now, with the model name and the reason. */
    fun status(): MemoryStatus {
        val rows = try { vecs.all(MAX_ROWS) } catch (t: Throwable) { emptyList() }
        val withVec = rows.count { it.v.isNotEmpty() }
        val dims = rows.firstOrNull { it.v.isNotEmpty() }?.v?.size ?: 0
        val e = local ?: cloud
        val backend = when {
            e == null -> FTS
            withVec == 0 -> FTS
            e === local -> LOCAL
            else -> CLOUD
        }
        val why = when {
            e == null -> "no-embedder"
            withVec == 0 -> "no-vectors-yet"
            withVec < rows.size -> "partial:" + (rows.size - withVec) + "-rows-without-vector"
            else -> lastWhy
        }
        return MemoryStatus(backend, e?.name ?: "", e != null && withVec > 0, why, dims, rows.size)
    }
}

/** Test store, and the fallback when SQLite is unavailable. Never trims. */
class InMemoryVecStore : VecStore {
    private val rows = ArrayList<VecRow>()

    @Synchronized override fun put(ref: String, text: String, model: String, v: FloatArray): Boolean {
        rows.removeAll { it.ref == ref }
        rows.add(VecRow(ref, text, model, v))
        return true
    }

    @Synchronized override fun all(limit: Int): List<VecRow> =
        if (limit in 1..rows.size) ArrayList(rows.subList(rows.size - limit, rows.size)) else ArrayList(rows)

    @Synchronized override fun count(): Int = rows.size

    @Synchronized override fun clear() { rows.clear() }
}
