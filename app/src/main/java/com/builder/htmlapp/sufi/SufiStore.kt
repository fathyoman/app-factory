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
    fun ready(ctx: Context): Boolean = SufiPackInstaller.verify(dbFile(ctx))

    fun open(ctx: Context): SQLiteDatabase? =
        try {
            SQLiteDatabase.openDatabase(dbFile(ctx).absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        } catch (t: Throwable) {
            null
        }

    fun search(ctx: Context, query: String, limit: Int = 5, phrase: Boolean = false): NawahSufiIndex.SearchResult {
        if (query.isBlank()) return NawahSufiIndex.SearchResult("search", emptyList())
        val db = open(ctx) ?: return NawahSufiIndex.SearchResult("search", emptyList())
        return try {
            NawahSufiIndex.search(db, query, limit.coerceIn(1, 20), phrase)
        } catch (t: Throwable) {
            NawahSufiIndex.SearchResult("search", emptyList())
        } finally {
            try { db.close() } catch (_: Throwable) {}
        }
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
    @JvmStatic
    fun searchJson(ctx: Context, query: String, limit: Int, phrase: Boolean): String {
        if (!ready(ctx)) return "{\"ready\":false,\"kind\":\"none\",\"hits\":[]}"
        val result = search(ctx, query, limit, phrase)
        return "{\"ready\":true,\"kind\":" + jsonString(result.kind) + ",\"hits\":" + toJson(result.hits) + "}"
    }
}
