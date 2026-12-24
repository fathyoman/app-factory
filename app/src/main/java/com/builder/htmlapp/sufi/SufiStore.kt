package com.builder.htmlapp.sufi

import android.content.Context
import android.database.sqlite.SQLiteDatabase

/**
 * Read-only access to the imported pack, and the JSON the web layer gets back.
 *
 * Every quotation leaves here with its book, its author, its heading and its passage position, and
 * never with a page number: the source files carry no printed pagination. A passage that came
 * through OCR may hold a broken word, so the caller is told the text is verbatim and uncorrected.
 */
object SufiStore {

    fun dbFile(ctx: Context): java.io.File = SufiPackInstaller.target(ctx)

    @JvmStatic
    fun ready(ctx: Context): Boolean = SufiPackInstaller.isReady(ctx)

    /**
     * الاتصال الوحيد بقاعدة الكتب. بيفضل مفتوح طول عمر العملية: فتح الفهرس كان رخيص على ١٢١ ميجا،
     * وعلى ١ جيجا بقى أغلى من البحث نفسه، فمفيش فتح ولا قفل في كل نداء.
     */
    private val link = SingleConnection<SQLiteDatabase>(
        { db -> db.isOpen },
        { path -> SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READONLY) }
    )

    /** الاتصال الحالي، وبيفتح واحد لو مفيش. */
    fun open(ctx: Context): SQLiteDatabase? = link.get(dbFile(ctx).absolutePath)

    /** الذاكرة قلت: بنقفل الاتصال، والبحث الجاي بيفتح واحد جديد. */
    @JvmStatic
    fun closeIdle() = link.close()

    /** عدد مرات فتح القاعدة فعليًا من أول ما التطبيق قام. */
    @JvmStatic
    fun openCount(): Int = link.opens

    /** يشيل اتصال بايظ عشان النداء الجاي يفتح واحد جديد. */
    fun dropConnection() = link.drop()

    /**
     * بيعمل الاستعلام على الاتصال المشترك، ولو الاتصال طلع بايظ بيقفله ويجرب مرة واحدة كمان.
     * رجوع null معناه إن القاعدة نفسها مش متاحة.
     */
    /**
     * استعارة محسوبة للقاعدة: القفل بيستنى لحد ما الاستعلام يخلص، ولو الاتصال طلع مقفول
     * (سبق القفل القراءة) بنفتح واحد جديد ونجرب مرة. ده اللي بيمنع
     * `attempt to re-open an already-closed object` من إنه يوصل للصفحة.
     */
    fun <T> borrow(ctx: Context, block: (SQLiteDatabase) -> T): T? {
        val first = try {
            link.borrow(dbFile(ctx).absolutePath, block)
        } catch (t: Throwable) {
            if (!isClosedError(t)) return null
            dropConnection()
            try { link.borrow(dbFile(ctx).absolutePath, block) } catch (t2: Throwable) { null }
        }
        return first
    }

    private fun isClosedError(t: Throwable): Boolean {
        val m = t.message ?: return false
        return m.contains("already-closed") || m.contains("already closed") || t is IllegalStateException
    }

    private inline fun <T> withDb(ctx: Context, block: (SQLiteDatabase) -> T): T? {
        val first = open(ctx) ?: return null
        return try {
            block(first)
        } catch (t: Throwable) {
            dropConnection()
            val second = open(ctx) ?: return null
            try { block(second) } catch (t2: Throwable) { null }
        }
    }

    fun search(ctx: Context, query: String, limit: Int = 5, phrase: Boolean = false): NawahSufiIndex.SearchResult {
        if (query.isBlank()) return NawahSufiIndex.SearchResult("search", emptyList())
        return withDb(ctx) { db -> NawahSufiIndex.search(db, query, limit.coerceIn(1, 20), phrase) }
            ?: NawahSufiIndex.SearchResult("search", emptyList())
    }

    /** Escapes one JSON string value. Hand-rolled so the same code is unit tested on the JVM. */
    fun jsonString(s: String): String {
        val sb = StringBuilder(s.length + 2)
        sb.append('"')
        for (ch in s) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch < ' ') sb.append("\\u%04x".format(ch.code)) else sb.append(ch)
            }
        }
        sb.append('"')
        return sb.toString()
    }

    /** [{"book":..,"author":..,"heading":..,"passage":..,"chunkStart":..,"chunkEnd":..,"text":..,"citation":..,"score":..}] */
    fun toJson(hits: List<NawahSufiIndex.Hit>): String {
        val sb = StringBuilder("[")
        hits.forEachIndexed { i, h ->
            if (i > 0) sb.append(',')
            sb.append('{')
            sb.append("\"book\":").append(jsonString(h.book)).append(',')
            sb.append("\"author\":").append(h.author?.let { jsonString(it) } ?: "null").append(',')
            sb.append("\"heading\":").append(h.heading?.let { jsonString(it) } ?: "null").append(',')
            sb.append("\"passage\":").append(h.passageOrd).append(',')
            sb.append("\"headingOrd\":").append(h.headingOrd?.toString() ?: "null").append(',')
            sb.append("\"chunkStart\":").append(h.chunkStart).append(',')
            sb.append("\"chunkEnd\":").append(h.chunkEnd).append(',')
            sb.append("\"text\":").append(jsonString(h.text)).append(',')
            sb.append("\"citation\":").append(jsonString(NawahSufiIndex.citation(h))).append(',')
            sb.append("\"score\":").append(h.score)
            sb.append('}')
        }
        sb.append(']')
        return sb.toString()
    }

    /**
     * What the bridge returns: the kind, the hits, and the two limits the reader must see.
     *
     * kind "browse" means the question named a book and nothing else was left, so the passages come
     * in book order rather than by rank. The web layer must say so instead of calling it a search.
     */
    /**
     * نفس شكل searchJson بالظبط، بس بنداء واحد وفتح واحد للقاعدة، وبمسار recall() اللي بيوسّع
     * السؤال لما كل كلماته مع بعض ما تلاقيش حاجة. الواجهة بتستدعيها لو موجودة، وبترجع لـsearchJson
     * لو النسخة المثبتة عند فتحي أقدم من كده.
     */
    @JvmStatic
    fun recallJson(ctx: Context, query: String, limit: Int): String {
        if (!ready(ctx)) return "{\"ready\":false,\"kind\":\"none\",\"hits\":[]}"
        val result = withDb(ctx) { db -> NawahSufiIndex.recall(db, query, limit.coerceIn(1, 10)) }
            ?: NawahSufiIndex.SearchResult("none", emptyList())
        return "{\"ready\":true,\"kind\":" + jsonString(result.kind) + ",\"hits\":" + toJson(result.hits) + "}"
    }

    @JvmStatic
    fun searchJson(ctx: Context, query: String, limit: Int, phrase: Boolean): String {
        if (!ready(ctx)) return "{\"ready\":false,\"kind\":\"none\",\"hits\":[]}"
        val result = search(ctx, query, limit, phrase)
        return "{\"ready\":true,\"kind\":" + jsonString(result.kind) + ",\"hits\":" + toJson(result.hits) + "}"
    }
}
