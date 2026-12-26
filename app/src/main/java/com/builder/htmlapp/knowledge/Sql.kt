package com.builder.htmlapp.knowledge

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver

/**
 * اتصال SQLite من النسخة **المضمّنة** مع التطبيق (androidx.sqlite:sqlite-bundled).
 *
 * ليه: SQLite اللي جوه أندرويد مبني من غير `SQLITE_ENABLE_FTS5` — FTS3/FTS4 موجودين، FTS5 لأ
 * (platform_external_sqlite/Android.bp، وأندرويد ١٤/١٥/١٦). وقاعدة سلمى فهرستها FTS5، ففتحها
 * بـSQLite بتاع النظام بيرمي `no such module: fts5`. النسخة المضمّنة بتبني SQLite بـFTS5،
 * فنفس الملف اللي على الجهاز بيشتغل من غير أي تنزيل ولا إعادة بناء.
 *
 * الملف ده هو المكان الوحيد اللي بيعرف الـAPI: الاستعلامات في [KnowledgeStore] و[KnowledgeBridge]
 * بتتكلم مع [Sql] و[Row] بس. لو الـAPI اتغير، بيتصلح هنا لوحده.
 *
 * الاستعلامات بتتنفّذ بـprepare/step، والنتايج بتتجمع في قايمة صفوف — كل استعلام هنا صغير
 * (٧ أعلام، ٤٠ مرشح، صف واحد للمقطع)، فالتجميع مش تكلفة.
 */
class Sql private constructor(private val conn: SQLiteConnection) {

    companion object {
        /** المحرّك واحد للتطبيق كله: بيفتح ملف SQLite بالمكتبة المضمّنة، مش مكتبة النظام. */
        private val driver by lazy { BundledSQLiteDriver() }

        fun open(path: String): Sql? = try {
            Sql(driver.open(path))
        } catch (t: Throwable) {
            try { android.util.Log.i("NovaKnowledge", "bundled sqlite open failed: " + (t.message ?: t.javaClass.simpleName)) } catch (_: Throwable) {}
            null
        }

        /** فحص FTS5 على الاتصال المضمّن: جدول افتراضي مؤقت، ولو الموديول غايب بيرمي. */
        fun probeFts5(s: Sql): Pair<Boolean, String> = try {
            s.exec("CREATE VIRTUAL TABLE IF NOT EXISTS temp.fts_probe USING fts5(x)")
            try { s.exec("DROP TABLE IF EXISTS temp.fts_probe") } catch (_: Throwable) {}
            true to ""
        } catch (t: Throwable) {
            false to ((t.message ?: t.javaClass.simpleName).take(120))
        }
    }

    fun close() {
        try { conn.close() } catch (_: Throwable) {}
    }

    /** أمر من غير نتيجة (إنشاء/حذف جدول مؤقت). */
    fun exec(sql: String) {
        val st = conn.prepare(sql)
        try { st.step() } finally { try { st.close() } catch (_: Throwable) {} }
    }

    /** صف واحد أو null. */
    fun one(sql: String, vararg args: String): Row? = all(sql, *args).firstOrNull()

    /** كل الصفوف. الأخطاء بترجع للنداء عشان يتقال سببها، مش تتخفي هنا. */
    fun all(sql: String, vararg args: String): List<Row> {
        val st = conn.prepare(sql)
        try {
            args.forEachIndexed { i, v -> st.bindText(i + 1, v) }
            val out = ArrayList<Row>()
            while (st.step()) {
                val cols = st.getColumnCount()
                val vals = arrayOfNulls<Any?>(cols)
                for (i in 0 until cols) vals[i] = read(st, i)
                @Suppress("UNCHECKED_CAST")
                out.add(Row(vals as List<Any?>))
            }
            return out
        } finally {
            try { st.close() } catch (_: Throwable) {}
        }
    }

    /** قيمة واحدة كنص (فاضي لو مفيش صف). */
    fun scalar(sql: String, vararg args: String): String =
        try { one(sql, *args)?.text(0) ?: "" } catch (t: Throwable) { "" }

    /**
     * قراية عمود من غير معرفة نوعه مقدمًا: بنجرّب النص، وبعدها الرقم، وبعدها الـblob.
     * الترتيب مقصود: أغلب الأعمدة نص، والاستثناء هنا رخيص (صف واحد للمقطع، ٤٠ مرشح).
     * الـAPI في النسخة المثبّتة (2.5.0-alpha08) مش فيه getColumnType، فمفيش طريقة أنضف.
     */
    private fun read(st: SQLiteStatement, i: Int): Any? {
        try { return st.getText(i) } catch (_: Throwable) {}
        try { return st.getLong(i) } catch (_: Throwable) {}
        try { return st.getBlob(i) } catch (_: Throwable) {}
        return null
    }
}

/** صف مقروء: نفس الوصول اللي الكود كان بيستخدمه مع Cursor، بأسماء واضحة. */
class Row(private val values: List<Any?>) {
    fun text(i: Int): String = when (val v = values.getOrNull(i)) {
        null -> ""
        is ByteArray -> String(v)
        else -> v.toString()
    }

    fun long(i: Int): Long = when (val v = values.getOrNull(i)) {
        is Long -> v
        is Number -> v.toLong()
        is String -> v.toLongOrNull() ?: 0L
        else -> 0L
    }

    fun int(i: Int): Int = long(i).toInt()

    fun blob(i: Int): ByteArray? = values.getOrNull(i) as? ByteArray
}
