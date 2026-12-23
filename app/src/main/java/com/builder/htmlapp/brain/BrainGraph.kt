package com.builder.htmlapp.brain

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.builder.htmlapp.sufi.SufiFetch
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

    /**
     * الجراف مبني من نفس فهرس الكتب، فبقى بينزل معاه بدل ما يقعد في الـAPK (٦.٤٩ ميجا كانت
     * بتتحمّل مع كل نسخة). نفس أصل حزمة الكتب، والحجم والبصمة بيقفلوا الملف: ملف غلط بيترفض
     * قبل ما يتفتح، مش بعد ما يدّي إجابة غلط.
     */
    const val URL = "https://github.com/fathyoman/app-factory/releases/download/sufi-pack/brain_graph.db.gz"
    const val GZ_BYTES = 6_486_823L
    const val GZ_SHA256 = "e5eb1f22eb81acd36c133a787286814de42a7a7a25500d6bc97c706841faf2d2"
    const val DB_BYTES = 32_202_752L
    const val DB_SHA256 = "7d2c76dc14df00037b2624194341d2973c7141b9f26a02f3cb5b2224642ea9c2"

    /** تنزيل جارٍ دلوقتي: من غير الفلاج ده كل نداء كان هيفتح تنزيل تاني. */
    @Volatile private var fetching = false

    private var open: SQLiteDatabase? = null
    private var openPath: String? = null

    /**
     * آخر سبب فشل، بالنص. قبل كده الاستثناء كان متمسوك وبيرجع null، فالتطبيق بيكمل كأن الجراف
     * موجود ومحدش يعرف إنه عمره ما اتفتح. الفشل بقى مرئي في التشخيص بدل ما يكون صامت.
     */
    var lastError: String? = null
        private set

    fun file(ctx: Context): File = File(ctx.filesDir, NAME)

    /** True when the graph is on disk and non-empty. */
    fun ready(ctx: Context): Boolean = file(ctx).let { it.isFile && it.length() > 0 }

    /**
     * الجراف جاهز على الديسك، أو راجع null والتنزيل ماشي في الخلفية.
     *
     * الترتيب: الملف اللي على الديسك، وبعده النسخة اللي جوّه الـAPK (نسخة قديمة أو بناء تجريبي)،
     * وبعده التنزيل. التنزيل **مابيستناش** هنا: الجراف اختياري (المشي بيرجع للبذور لو مش موجود)،
     * فمينفعش يوقف الرد أو يعلّق الخيط اللي الشات بيقرا منه.
     */
    fun ensure(ctx: Context): File? {
        val out = file(ctx)
        if (out.isFile && out.length() > 0) return out
        fromAsset(ctx, out)?.let { return it }
        kick(ctx)
        return null
    }

    /** فك النسخة اللي جوّه الـAPK لو لسه موجودة. مفيش شبكة هنا. */
    private fun fromAsset(ctx: Context, out: File): File? {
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
            null
        }
    }

    /** ينزّل الجراف مرة واحدة في الخلفية. الفشل بيتسجل في [lastError] والنداء الجاي بيحاول تاني. */
    private fun kick(ctx: Context) {
        if (fetching) return
        fetching = true
        val app = ctx.applicationContext
        Thread({
            try { download(app) } catch (t: Throwable) {
                lastError = t.message ?: t.javaClass.simpleName
            } finally { fetching = false }
        }, "nova-brain-graph-fetch").start()
    }

    /** التنزيل نفسه: gz بيتحقق منه، وبعدين بيتفك ويتحقق تاني كقاعدة. */
    private fun download(ctx: Context): File? {
        val out = file(ctx)
        val part = File(ctx.filesDir, NAME + ".gz.part")
        val dl = SufiFetch.download(URL, part, GZ_BYTES, GZ_SHA256) { _, _ -> }
        if (!dl.ok) { lastError = "graph: " + dl.error; return null }
        val tmp = File(ctx.filesDir, NAME + ".tmp")
        val un = SufiFetch.gunzip(part, tmp, DB_BYTES, DB_SHA256) { _, _ -> }
        try { part.delete() } catch (_: Throwable) {}
        if (!un.ok) { lastError = "graph: " + un.error; try { tmp.delete() } catch (_: Throwable) {}; return null }
        if (out.exists()) out.delete()
        if (!tmp.renameTo(out)) { tmp.copyTo(out, overwrite = true); tmp.delete() }
        return if (out.length() > 0) out else null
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
