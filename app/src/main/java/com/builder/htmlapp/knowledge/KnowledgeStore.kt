package com.builder.htmlapp.knowledge

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.Inflater

/**
 * القراءة من قاعدة سلمى على الجهاز. مفيش كتابة هنا: القاعدة بتتنزّل جاهزة.
 *
 * الشكل: ملف SQLite واحد، وفيه جدول FTS5 لكل علم لوحده (passages_fts_sufism،
 * passages_fts_medicine، ...). البحث في علم بيفتح جدوله بس، فمستحيل نتيجة من
 * الطب تطلع في سؤال تصوف. البحث من غير علم بيدور في الكل وبيخلط بالدرجة.
 *
 * الترتيب مش bm25 لوحده: FTS5 بيجيب ٤٠ مرشح، وبعدين الدرجة بتتحسب هنا من:
 * التغطية (بوزن نُدرة الكلمات)، النُدرة، القرب، العبارة الحرفية، وعدد مقاطع
 * الكتاب اللي فيها الكلمة النادرة. المعادلة نفسها في tools/salma/query.py
 * ونفس الأرقام، والعتبة مضبوطة بالقياس في tools/salma/eval.py.
 */
class KnowledgeStore(private val path: String) {

    @Volatile private var db: Sql? = null
    private val bodies = object : LinkedHashMap<Long, String>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, String>?) = size > 24
    }
    private val supportCache = HashMap<String, Int>()
    private val dfCache = HashMap<String, Int>()

    companion object {
        const val CANDIDATES = 40
        const val W_COVERAGE = 2.5
        const val W_RARITY = 1.5
        const val W_PROX = 1.0
        const val W_PHRASE = 1.5
        const val W_SUPPORT = 1.0
        const val MAX_SCORE = W_COVERAGE + W_RARITY + W_PROX + W_PHRASE + W_SUPPORT
        const val COVERAGE_FLOOR = 0.60
        const val THRESHOLD = 0.62
    }

    /**
     * الفتح بقى بالمحرّك المضمّن (androidx.sqlite)، مش SQLite بتاع أندرويد: ده اللي عنده FTS5،
     * والقاعدة اللي على الجهاز فهرستها FTS5.
     */
    fun open(): Sql? {
        db?.let { return it }
        val f = File(path)
        if (!f.isFile || f.length() < 1024) return null
        val s = Sql.open(f.absolutePath) ?: return null
        db = s
        return s
    }

    fun close() {
        try { db?.close() } catch (t: Throwable) { }
        db = null
        bodies.clear(); supportCache.clear(); dfCache.clear()
    }

    fun status(): JSONObject {
        val o = JSONObject()
        val d = open()
        if (d == null) {
            o.put("ready", false); o.put("state", if (File(path).isFile) "broken" else "absent")
            return o
        }
        return try {
            o.put("ready", true); o.put("state", "ready")
            o.put("bytes", File(path).length())
            o.put("items", d.scalar("select v from meta where k='items'"))
            o.put("passages", d.scalar("select v from meta where k='passages'"))
            o.put("built_at", d.scalar("select v from meta where k='built_at'"))
            o.put("norm_version", d.scalar("select v from meta where k='norm_version'"))
            o.put("chunk", d.scalar("select v from meta where k='chunk'"))
            val arr = JSONArray()
            for (r in d.all("select slug,name_ar,items,passages from disciplines order by passages desc")) {
                arr.put(JSONObject().put("slug", r.text(0)).put("name", r.text(1))
                    .put("items", r.int(2)).put("passages", r.int(3)))
            }
            o.put("disciplines", arr)
            o
        } catch (t: Throwable) {
            o.put("ready", false); o.put("state", "broken"); o.put("error", t.message ?: t.javaClass.simpleName)
            o
        }
    }

    private fun scalar(d: Sql, sql: String): String = d.scalar(sql)

    private fun passagesTotal(): Int {
        val d = open() ?: return 1
        return d.scalar("select v from meta where k='passages'").toIntOrNull() ?: 1
    }

    private fun df(term: String): Int {
        dfCache[term]?.let { return it }
        val d = open() ?: return 1
        val n = try { d.one("select df from df where term=?", term)?.int(0) ?: 1 } catch (t: Throwable) { 1 }
        if (dfCache.size > 4096) dfCache.clear()
        dfCache[term] = n
        return n
    }

    private fun idf(term: String): Double = Math.log(1.0 + passagesTotal().toDouble() / (1.0 + df(term)))

    private fun body(itemId: Long): String {
        bodies[itemId]?.let { return it }
        val d = open() ?: return ""
        val text = try {
            val b = d.one("select body from item_text where item_id=?", itemId.toString())?.blob(0)
            if (b == null) "" else inflate(b)
        } catch (t: Throwable) { "" }
        bodies[itemId] = text
        return text
    }

    private fun inflate(blob: ByteArray): String {
        val inf = Inflater()
        return try {
            inf.setInput(blob)
            val out = java.io.ByteArrayOutputStream(blob.size * 4)
            val buf = ByteArray(16 * 1024)
            while (!inf.finished()) {
                val n = inf.inflate(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
            }
            String(out.toByteArray(), Charsets.UTF_8)
        } catch (t: Throwable) {
            ""
        } finally {
            try { inf.end() } catch (t: Throwable) { }
        }
    }

    private fun support(itemId: Long, disc: String, term: String): Int {
        if (term.isEmpty()) return 0
        val key = itemId.toString() + "|" + disc + "|" + term
        supportCache[key]?.let { return it }
        val d = open() ?: return 0
        val n = try {
            d.one(
                "select count(*) from passages_fts_$disc f join passages p on p.id=f.rowid " +
                    "where passages_fts_$disc match ? and p.item_id=?",
                "\"" + term + "\"", itemId.toString()
            )?.int(0) ?: 0
        } catch (t: Throwable) { 0 }
        if (supportCache.size > 512) supportCache.clear()
        supportCache[key] = n
        return n
    }

    private class Cand(val pid: Long, val disc: String, val mode: String)

    /** آخر سبب فشل للفهرس — بيتقال للمستخدم بدل نتيجة فاضية من غير تفسير. */
    @Volatile var indexWhy: String = ""
        private set

    private fun candidates(d: Sql, groups: List<List<String>>, disc: String?): List<Cand> {
        val tables = if (disc != null) listOf(disc) else disciplines(d)
        val out = ArrayList<Cand>()
        for (and in booleanArrayOf(true, false)) {
            val expr = ArabicText.expression(groups, and)
            if (expr.isEmpty()) return out
            for (slug in tables) {
                try {
                    for (r in d.all(
                        "select f.rowid from passages_fts_$slug f where passages_fts_$slug match ? " +
                            "order by bm25(passages_fts_$slug) limit $CANDIDATES", expr
                    )) out.add(Cand(r.long(0), slug, if (and) "and" else "or"))
                } catch (t: Throwable) {
                    /* مش بنسكت: السبب بيتسجل، ولو ده معناه إن الفهرس مش متاح على الجهاز
                       فالبحث بيرجع سبب صريح بدل نتيجة فاضية (٢٦ ديسمبر). */
                    val m = (t.message ?: "").lowercase()
                    if (m.contains("no such module") || m.contains("no such table") || m.contains("fts")) {
                        indexWhy = "الفهرس مش متاح على الجهاز ده (" + (t.message ?: t.javaClass.simpleName).take(80) + ")"
                    }
                }
            }
            if (out.isNotEmpty()) break
        }
        return out
    }

    private fun disciplines(d: Sql): List<String> = try {
        d.all("select slug from disciplines order by passages desc").map { it.text(0) }
    } catch (t: Throwable) { emptyList() }

    /**
     * بحث واحد. بيرجع {ok, hits:[{passage_id,title,author,disc,ord,conf,snippet,quote,...}], why}.
     * الحالة بتتحدد من conf أول نتيجة، مش من وجود نتيجة: نتيجة تحت العتبة هي
     * «فيه حاجة قريبة» مش إجابة، والصفحة بتقولها كده.
     */
    fun search(request: JSONObject): JSONObject {
        val t0 = System.nanoTime()
        val q = request.optString("q", "")
        val groups = ArabicText.groups(q)
        val limit = request.optInt("limit", 3).coerceIn(1, 10)
        val disc = request.optString("disc", "").ifEmpty { null }
        val threshold = request.optDouble("threshold", THRESHOLD)
        val out = JSONObject()
        out.put("ok", true)
        if (groups.isEmpty()) { out.put("hits", JSONArray()); out.put("why", "no_terms"); return out }
        val d = open() ?: run {
            out.put("ok", false); out.put("error", "not_downloaded"); return out
        }
        val cands = candidates(d, groups, disc)
        out.put("candidates", cands.size)
        /* نتيجة فاضية من غير سبب هي أسوأ من الرفض: لو الفهرس مش متاح، السبب بيتقال. */
        if (cands.isEmpty() && indexWhy.isNotEmpty()) {
            out.put("ok", false)
            out.put("error", "index_unavailable")
            out.put("why", indexWhy)
        }
        out.put("mode", cands.firstOrNull()?.mode ?: "")
        val phrase = ArabicText.normalize(q).split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
        val weightSum = groups.sumOf { g -> g.maxOf { idf(it) } }
        val hits = ArrayList<JSONObject>()
        val seen = HashSet<Long>()
        for (c in cands) {
            if (!seen.add(c.pid)) continue
            val row = try {
                d.one(
                    "select p.item_id,p.ord,p.start,p.stop,p.disc,i.title,i.author,i.category " +
                        "from passages p join items i on i.id=p.item_id where p.id=?",
                    c.pid.toString()
                )
            } catch (t: Throwable) { null } ?: continue
            val itemId = row.long(0)
            val ord = row.int(1)
            val start = row.int(2)
            val stop = row.int(3)
            val rowDisc = row.text(4)
            val title = row.text(5)
            val author = row.text(6)
            val text = body(itemId).let { if (stop <= it.length) it.substring(start, stop) else "" }
            if (text.isEmpty()) continue
            val norm = ArabicText.normalize(title + "\n\n" + text)
            /* ٢٤ ديسمبر: الفلتر المحلي ده كان **حاكم** — أي مقطع FTS لاقاه بيتشال لو
               النص مش فيه التوكن حرفيًا. الحالات اللي كانت بتضيع: مسافة غير فاصلة
               (U+00A0) وسط الكلمتين، وكلمات لاتينية متشكّلة (café) الـFTS بيطابقها
               بـremove_diacritics 2، وأرقام علوية (3²). القرار بقى لـFTS، والفلتر
               بيتحسب للتغطية والتسجيل بس — مش بيشيل نتيجة. */
            val matched = groups.filter { g -> g.any { norm.contains(it) } }
            var matchedWeight = 0.0
            for (g in groups) {
                val w = g.maxOf { idf(it) }
                if (g in matched) matchedWeight += w
            }
            val coverage = matchedWeight / (if (weightSum == 0.0) 1.0 else weightSum)
            val rarityDenom = groups.sumOf { g -> g.maxOf { idf(it) } }.let { if (it == 0.0) 1.0 else it }
            val rarity = matched.sumOf { g -> g.filter { norm.contains(it) }.maxOfOrNull { idf(it) } ?: 0.0 } / rarityDenom
            var lo = Int.MAX_VALUE
            var hi = Int.MIN_VALUE
            var spanOk = true
            for (g in groups) {
                val at = g.map { norm.indexOf(it) }.filter { it >= 0 }.minOrNull()
                if (at == null) { spanOk = false; break }
                if (at < lo) lo = at
                if (at > hi) hi = at
            }
            val span = if (spanOk) hi - lo else 0
            val prox = if (!spanOk) 0.0 else if (span <= 0) 1.0 else 1.0 / (1.0 + span / 160.0)
            val ph = if (phrase.isNotEmpty() && norm.contains(phrase)) 1.0 else 0.0
            val rareMatched = matched.flatMap { g -> g.filter { norm.contains(it) }.map { it to idf(it) } }
                .maxByOrNull { it.second }
            val sup = if (rareMatched == null) 0.0 else Math.min(1.0, support(itemId, rowDisc, rareMatched.first) / 3.0)
            val lenFactor = Math.pow(Math.max(text.length, 200) / 600.0, 0.25)
            val score = (W_COVERAGE * coverage + W_RARITY * rarity + W_PROX * prox + W_PHRASE * ph + W_SUPPORT * sup) / lenFactor
            var conf = score / MAX_SCORE
            val rarest = matched.flatMap { g -> g.filter { norm.contains(it) }.map { idf(it) } }.maxOrNull() ?: 0.0
            conf *= 0.55 + 0.45 * Math.min(1.0, rarest / 4.0)
            conf *= 0.6 + 0.4 * coverage
            if (coverage < COVERAGE_FLOOR) conf = Math.min(conf, 0.35)
            if (groups.size == 1) {
                conf *= 0.75
                if (groups[0].maxOf { idf(it) } < 6.0) conf *= 0.7
            }
            conf = conf.coerceIn(0.0, 1.0)
            hits.add(JSONObject()
                .put("passage_id", c.pid).put("item_id", itemId).put("title", title).put("author", author)
                .put("disc", rowDisc).put("ord", ord).put("chars", stop - start)
                .put("coverage", Math.round(coverage * 1000) / 1000.0)
                .put("rarity", Math.round(rarity * 1000) / 1000.0)
                .put("prox", Math.round(prox * 1000) / 1000.0).put("phrase", ph)
                .put("support", Math.round(sup * 100) / 100.0)
                .put("conf", Math.round(conf * 1000) / 1000.0)
                .put("snippet", snippet(text, matched.flatten()))
                .put("quote", text.take(420)))
        }
        val sorted = hits.sortedByDescending { it.optDouble("conf", 0.0) }.take(limit)
        val arr = JSONArray()
        sorted.forEach { arr.put(it) }
        out.put("hits", arr)
        if (sorted.isEmpty()) out.put("why", "no_match")
        else if (sorted[0].optDouble("conf", 0.0) < threshold) {
            out.put("why", "below_threshold"); out.put("best_conf", sorted[0].optDouble("conf", 0.0))
        }
        out.put("ms", Math.round((System.nanoTime() - t0) / 10000.0) / 100.0)
        return out
    }

    /**
     * مصدر مقطع: اسم الكتاب والمؤلف والمقطع نفسه. بيتقرا من القاعدة وقت العرض،
     * مش من نسخة محفوظة، عشان الاقتباس يفضل نص الكتاب الحقيقي.
     */
    fun source(itemId: Long, ord: Int?): JSONObject? {
        val d = open() ?: return null
        return try {
            val title = d.one("select title,author from items where id=?", itemId.toString())
                ?: return null
            val row = d.one(
                "select start,stop from passages where item_id=? and ord=? limit 1",
                itemId.toString(), (ord ?: 0).toString()
            ) ?: return null
            val text = body(itemId)
            val a = row.int(0)
            val b = row.int(1)
            val quote = if (b <= text.length && a <= b) text.substring(a, b).take(420) else ""
            JSONObject().put("item_id", itemId).put("title", title.text(0)).put("author", title.text(1))
                .put("ord", ord ?: 0).put("quote", quote)
        } catch (t: Throwable) { null }
    }

    /** نافذة من المقطع الأصلي حوالين أول كلمة من السؤال، بالتشكيل زي ما هو. */
    private fun snippet(text: String, terms: List<String>, width: Int = 90): String {
        val norm = ArabicText.normalize(text)
        var at = -1
        var hit = ""
        for (t in terms) { val i = norm.indexOf(t); if (i >= 0) { at = i; hit = t; break } }
        if (at < 0) return text.take(width * 2).trim()
        val lo = Math.max(0, at - width)
        val hi = Math.min(text.length, at + hit.length + width)
        val cut = text.substring(lo, hi).trim()
        return (if (lo > 0) "…" else "") + cut + (if (hi < text.length) "…" else "")
    }
}
