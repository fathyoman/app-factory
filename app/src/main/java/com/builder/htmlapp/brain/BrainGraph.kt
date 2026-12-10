package com.builder.htmlapp.brain

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.util.zip.GZIPInputStream

/**
 * Makes the passage graph usable: the asset ships compressed, SQLite needs a real file, so it is
 * unpacked once into the app's files dir and reopened after that.
 *
 * Nothing here touches the books themselves. The corpus is the pack Fa installs; this is only the
 * links between its passages.
 */
object BrainGraph {

    private const val ASSET = "brain/brain_graph.db.gz"
    private const val NAME = "brain_graph.db"

    private var open: SQLiteDatabase? = null
    private var openPath: String? = null

    /**
     * آخر سبب فشل، بالنص. قبل كده الاستثناء كان متمسوك وبيرجع null، فالتطبيق بيكمل كأن الجراف
     * موجود ومحدش يعرف إنه عمره ما اتفتح. الفشل بقى مرئي في التشخيص بدل ما يكون صامت.
     */
    @JvmField
    var lastError: String? = null
        private set

    fun file(ctx: Context): File = File(ctx.filesDir, NAME)

    /** True when the graph is on disk and non-empty. */
    fun ready(ctx: Context): Boolean = file(ctx).let { it.isFile && it.length() > 0 }

    /** Unpack the shipped graph if it is not there yet. Returns the file, or null if it failed. */
    fun ensure(ctx: Context): File? {
        val out = file(ctx)
        if (out.isFile && out.length() > 0) return out
        val tmp = File(ctx.filesDir, NAME + ".tmp")
        return try {
            ctx.assets.open(ASSET).use { input ->
                GZIPInputStream(input).use { gz ->
                    tmp.outputStream().use { os -> gz.copyTo(os, 1 shl 16) }
                }
            }
            if (out.exists()) out.delete()
            if (!tmp.renameTo(out)) { tmp.copyTo(out, overwrite = true); tmp.delete() }
            if (out.length() > 0) out else null
        } catch (t: Throwable) {
            try { tmp.delete() } catch (_: Throwable) {}
            lastError = describe(ctx, t)
            null
        }
    }

    /** ما الذي فشل بالضبط، وبنص واضح: الأسم المطلوب، واللي موجود فعلاً في الأصول. */
    private fun describe(ctx: Context, t: Throwable): String {
        val have = try { ctx.assets.list("brain")?.joinToString(",") ?: "" } catch (_: Throwable) { "" }
        return "asset " + ASSET + " -> " + (t.message ?: t.javaClass.simpleName) +
            " | assets/brain: " + if (have.isEmpty()) "(none)" else have
    }

    /** حالة الجراف في سطر واحد للتشخيص: open أو السبب. */
    fun status(ctx: Context): String {
        /* الفلاج مقفول = الملف مش بيتلمس، والحالة لازم تقول كده. "absent" هنا كدبة في الاتجاه
           التاني: تخلّي حد يدوّر على أصل موجود وتمام. */
        if (!BrainWalk.GRAPH_HOPS) return "off: disabled by flag"
        if (open?.isOpen == true) return "open"
        val f = ensure(ctx) ?: return "absent: " + (lastError ?: "no file")
        return if (f.length() > 0) "on disk " + f.length() + " bytes" else "absent: empty file"
    }

    /** Open read-only, reusing the handle while the file has not changed. */
    fun open(ctx: Context): SQLiteDatabase? {
        val f = ensure(ctx) ?: return null
        val path = f.absolutePath
        val cur = open
        if (cur != null && cur.isOpen && openPath == path) return cur
        try { cur?.close() } catch (_: Throwable) {}
        return try {
            val db = SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READONLY)
            open = db
            openPath = path
            db
        } catch (t: Throwable) {
            null
        }
    }

    fun close() {
        try { open?.close() } catch (_: Throwable) {}
        open = null
        openPath = null
    }

    fun nodes(ctx: Context): Int = count(ctx, "node")
    fun edges(ctx: Context): Int = count(ctx, "edge")

    private fun count(ctx: Context, table: String): Int {
        val db = open(ctx) ?: return 0
        return try {
            db.rawQuery("select count(*) from $table", null).use { c -> if (c.moveToNext()) c.getInt(0) else 0 }
        } catch (t: Throwable) { 0 }
    }
}
