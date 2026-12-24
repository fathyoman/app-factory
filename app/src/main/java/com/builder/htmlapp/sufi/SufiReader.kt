package com.builder.htmlapp.sufi

import android.content.Context
import android.database.sqlite.SQLiteDatabase

/**
 * قارئ كتب التصوف: قايمة الكتب، وصفحة واحدة من الكتاب، وبحث جوه كتاب واحد.
 *
 * ده قارئ فوق نفس الفهرس اللي البحث بيقرا منه، مش فهرس تاني: نفس القاعدة، ونفس تعبير MATCH
 * بالظبط ([NawahSufiIndex.matchQuery])، فالمقطع اللي بيتلاقى في الرد هو نفسه اللي بيتلاقى في
 * القارئ. البيان والحزمة زي ما هما، مفيش أي تغيير في شكل الحزمة.
 *
 * قاعدة الأداء: صفحة واحدة بتتقرا من القاعدة في كل مرة (LIMIT)، ومفيش تحميل كتاب كامل في الذاكرة،
 * ومفيش حاجة بتتبني وقت الفتح — الفهرس والـFTS جاهزين من وقت بناء الحزمة.
 */
object SufiReader {

    /** عدد المقاطع في الصفحة الواحدة. المقطع عادة بضعة أسطر، ف١٢ صفحة تقريبًا شاشة ونص. */
    const val PAGE = 12

    /** أقصى عدد نتايج في بحث جوه الكتاب. */
    const val FIND_LIMIT = 40

    /** أعمدة قايمة الكتب: العنوان والمؤلف وسنة الوفاة وعدد المقاطع. */
    fun booksSql(): String =
        "SELECT id, short_title, title, author, author_death_hijri, author_note, passages, chars_clean " +
            "FROM books ORDER BY short_title"

    /** صفحة من كتاب: من مقطع معيّن وبعده، بترتيب الأصل. مفيش OFFSET عشان القفز يبقى بمعرّف المقطع. */
    fun bookSql(): String =
        "SELECT ord, heading, text FROM passages WHERE book_id = ? AND ord >= ? ORDER BY ord LIMIT ?"

    /**
     * بحث جوه كتاب واحد: نفس تعبير MATCH بتاع البحث، مقصور على book_id.
     * الترتيب بـrank بتاع FTS5، والنتايج بتيجي بالنص الأصلي عشان القارئ يعرضه زي ما هو.
     */
    fun findSql(): String =
        "SELECT p.ord, p.heading, p.text FROM passages_fts f JOIN passages p ON p.id = f.rowid " +
            "WHERE passages_fts MATCH ? AND p.book_id = ? ORDER BY rank LIMIT ?"

    /** تعبير البحث الوحيد المستخدم في الاتنين — ده اللي بيضمن إن نفس المقطع بيتلاقى في القارئ والرد. */
    fun matchExpr(query: String): String? = NawahSufiIndex.matchQuery(query)

    // ---------------------------------------------------------------- JSON

    /**
     * A handle can die under a query: the pack is replaced, memory pressure closes the shared
     * connection, or another thread drops it while this one reads. That is not "the books are
     * gone": the answer used to come back ready:false and the search used to answer with
     * "attempt to re-open an already-closed object" for the rest of the session. One reopen and
     * one retry is the whole repair, and it is done here for every reader path.
     */
    private inline fun retryOnce(body: () -> String): String {
        /* الاتصال ممكن يتقفل تحت الإيد (استبدال الفهرس، ضغط ذاكرة، drop من خيط تاني). قبل كده
           الاستثناء كان بيطلع للصفحة كـFAIL؛ دلوقتي بيتعامل زي "مش جاهز": اتصال جديد ومحاولة
           واحدة تانية. العدّاد في SingleConnection بيمنع معظم الحالات دي من الأصل. */
        val first = try {
            body()
        } catch (t: Throwable) {
            if (!closedHandle(t)) throw t
            SufiStore.dropConnection()
            return body()
        }
        if (first.indexOf("\"ready\":false") < 0) return first
        SufiStore.dropConnection()
        return body()
    }

    /** هل ده اتصال مقفول (مش عطل في البيانات)؟ */
    private fun closedHandle(t: Throwable): Boolean {
        val m = t.message ?: return t is IllegalStateException
        return m.contains("already-closed") || m.contains("already closed") || t is IllegalStateException
    }

    fun booksJson(ctx: Context): String = retryOnce { booksJsonOnce(ctx) }

    private fun booksJsonOnce(ctx: Context): String {
        if (!SufiStore.ready(ctx)) return "{\"ready\":false,\"books\":[]}"
        val db = SufiStore.open(ctx) ?: return "{\"ready\":false,\"books\":[]}"
        val sb = StringBuilder("{\"ready\":true,\"books\":[")
        var n = 0
        try {
            db.rawQuery(booksSql(), null).use { c ->
                while (c.moveToNext()) {
                    if (n > 0) sb.append(',')
                    n++
                    sb.append('{')
                    sb.append("\"id\":").append(c.getLong(0)).append(',')
                    sb.append("\"title\":").append(SufiStore.jsonString(text(c, 1))).append(',')
                    sb.append("\"full\":").append(SufiStore.jsonString(text(c, 2))).append(',')
                    sb.append("\"author\":").append(c.getString(3)?.let { SufiStore.jsonString(it) } ?: "null").append(',')
                    sb.append("\"death\":").append(if (c.isNull(4)) "null" else c.getInt(4).toString()).append(',')
                    sb.append("\"note\":").append(c.getString(5)?.let { SufiStore.jsonString(it) } ?: "null").append(',')
                    sb.append("\"passages\":").append(c.getLong(6)).append(',')
                    sb.append("\"chars\":").append(c.getLong(7))
                    sb.append('}')
                }
            }
        } catch (_: Throwable) {
            return "{\"ready\":false,\"books\":[]}"
        }
        sb.append("]}")
        return sb.toString()
    }

    /** بيانات الكتاب لوحده (لعنوان الشاشة) — استعلام واحد على جدول books بس. */
    private fun bookMeta(db: SQLiteDatabase, id: Long): String? {
        db.rawQuery(
            "SELECT id, short_title, title, author, author_death_hijri, passages FROM books WHERE id = ?",
            arrayOf(id.toString())
        ).use { c ->
            if (!c.moveToNext()) return null
            return StringBuilder().apply {
                append('{')
                append("\"id\":").append(c.getLong(0)).append(',')
                append("\"title\":").append(SufiStore.jsonString(text(c, 1))).append(',')
                append("\"full\":").append(SufiStore.jsonString(text(c, 2))).append(',')
                append("\"author\":").append(c.getString(3)?.let { SufiStore.jsonString(it) } ?: "null").append(',')
                append("\"death\":").append(if (c.isNull(4)) "null" else c.getInt(4).toString()).append(',')
                append("\"passages\":").append(c.getLong(5))
                append('}')
            }.toString()
        }
    }

    /**
     * صفحة من الكتاب. [fromOrd] هو المقطع اللي تبدأ منه (صفر = أول الكتاب، أو مقطع من نتيجة بحث).
     * الرد فيه [nextOrd] لو فيه كمان، وnull لو خلص الكتاب.
     */
    fun bookJson(ctx: Context, id: Long, fromOrd: Int, limit: Int): String =
        retryOnce { bookJsonOnce(ctx, id, fromOrd, limit) }

    private fun bookJsonOnce(ctx: Context, id: Long, fromOrd: Int, limit: Int): String {
        if (!SufiStore.ready(ctx)) return "{\"ready\":false}"
        val db = SufiStore.open(ctx) ?: return "{\"ready\":false}"
        val take = limit.coerceIn(1, 40)
        val meta = bookMeta(db, id) ?: return "{\"ready\":false}"
        val sb = StringBuilder("{\"ready\":true,\"book\":").append(meta)
        sb.append(",\"fromOrd\":").append(fromOrd).append(",\"items\":[")
        var n = 0
        var last = -1
        try {
            db.rawQuery(bookSql(), arrayOf(id.toString(), fromOrd.toString(), (take + 1).toString())).use { c ->
                while (c.moveToNext()) {
                    if (n >= take) break
                    if (n > 0) sb.append(',')
                    n++
                    last = c.getInt(0)
                    sb.append('{')
                    sb.append("\"ord\":").append(last).append(',')
                    sb.append("\"heading\":").append(c.getString(1)?.let { SufiStore.jsonString(it) } ?: "null").append(',')
                    sb.append("\"text\":").append(SufiStore.jsonString(text(c, 2)))
                    sb.append('}')
                }
            }
        } catch (_: Throwable) {
            return "{\"ready\":false}"
        }
        sb.append(']')
        sb.append(",\"nextOrd\":").append(if (n >= take) (last + 1).toString() else "null")
        sb.append('}')
        return sb.toString()
    }

    /**
     * بحث جوه كتاب. نفس تعبير البحث، ومحدود بالكتاب، وبمسح لما FTS5 يغيب.
     *
     * Before this, a build without FTS5 answered every in-book search with an empty list and no
     * reason at all, which reads exactly like "the word is not in this book" on a book that holds it.
     * The reply now carries the mode it used and, when the index was unusable, the index's own words.
     */
    fun findJson(ctx: Context, id: Long, query: String, limit: Int): String =
        retryOnce { findJsonOnce(ctx, id, query, limit) }

    private fun findJsonOnce(ctx: Context, id: Long, query: String, limit: Int): String {
        if (!SufiStore.ready(ctx)) return "{\"ready\":false,\"hits\":[]}"
        val db = SufiStore.open(ctx) ?: return "{\"ready\":false,\"hits\":[]}"
        val take = limit.coerceIn(1, FIND_LIMIT)
        val expr = matchExpr(query) ?: return "{\"ready\":true,\"mode\":\"none\",\"hits\":[]}"
        var rows = ArrayList<Triple<Int, String?, String>>()
        var mode = "fts"
        var reason = ""
        try {
            db.rawQuery(findSql(), arrayOf(expr, id.toString(), take.toString())).use { c ->
                while (c.moveToNext()) rows.add(Triple(c.getInt(0), c.getString(1), text(c, 2)))
            }
        } catch (t: Throwable) {
            /* A closed handle is not a missing FTS5: the same dead object cannot be scanned
               either, and the old fallback reported "search-failed | scan: search-failed" as if
               the index had refused the word. Drop it, take a fresh one, and only then fall back. */
            val closed = t is IllegalStateException && (t.message ?: "").contains("already-closed")
            val retry = if (closed) { SufiStore.dropConnection(); SufiStore.open(ctx) } else null
            val use = retry ?: db
            mode = "scan"
            reason = t.message ?: t.javaClass.simpleName
            rows = ArrayList()
            val terms = SufiScan.termsOf(query)
            try {
                if (terms.isNotEmpty()) {
                    val g = SufiScan.groups(terms)
                    val sql = "SELECT p.ord, p.heading, p.text FROM passages p WHERE p.book_id = ? AND (" +
                        SufiScan.clause(g) + ") ORDER BY " + SufiScan.rank(g) + " DESC, p.ord LIMIT ?"
                    val args = arrayOf(id.toString()) + SufiScan.clauseArgs(g) + arrayOf(take.toString())
                    use.rawQuery(sql, args).use { c ->
                        while (c.moveToNext()) rows.add(Triple(c.getInt(0), c.getString(1), text(c, 2)))
                    }
                }
            } catch (t2: Throwable) {
                reason = reason + " | scan: " + (t2.message ?: t2.javaClass.simpleName)
            }
        }
        val sb = StringBuilder("{\"ready\":true,\"mode\":\"" + mode + "\"")
        if (reason.isNotEmpty()) sb.append(",\"reason\":").append(SufiStore.jsonString(reason))
        sb.append(",\"hits\":[")
        var n = 0
        for (r in rows) {
            if (n > 0) sb.append(',')
            n++
            sb.append('{')
            sb.append("\"ord\":").append(r.first).append(',')
            sb.append("\"heading\":").append(r.second?.let { SufiStore.jsonString(it) } ?: "null").append(',')
            sb.append("\"text\":").append(SufiStore.jsonString(r.third))
            sb.append('}')
        }
        sb.append("]}")
        return sb.toString()
    }

    private fun text(c: android.database.Cursor, i: Int): String =
        if (c.isNull(i)) "" else c.getString(i) ?: ""
}
