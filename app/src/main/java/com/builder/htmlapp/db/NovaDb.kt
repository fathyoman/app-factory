package com.builder.htmlapp.db

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * قاعدة نوفا: المحادثات والرسائل، في ملف واحد خاص بيها (`nova.db`).
 *
 * القرارات المتفق عليها، وكلها من أول يوم مش تحسين لاحق:
 *   - WAL: قارئ ما يقفلش كاتب، والعكس.
 *   - busy_timeout ٣ ثواني: بدل ما نرجع فشل فورًا لما حد تاني بيكتب.
 *   - كاتب واحد: كل كتابة على executor واحد بالترتيب، فالـWebView والخدمة ما يتخانقوش.
 *   - عدّاد busy في `meta`: كل مرة نستنى أو نرجع BUSY بتتسجل، عشان الخطر يبقى مقاس مش مظنون.
 *
 * اللي مش هنا، عن قصد: فهرس الكتب (`sufi_corpus.db`)، الـoutbox، والـTimeline. ملفات منفصلة،
 * بوابة واحدة.
 *
 * مفيش منطق أعمال هنا: دي طبقة تخزين. شكل الرسائل وقرار إيه اللي يتخزن بيتقرروا في
 * `ai-agent/nova-db.js` المختبر، والترحيل في [NovaDbMigrate].
 */
class NovaDb(context: Context) {

    private val helper = object : SQLiteOpenHelper(context.applicationContext, NAME, null, VERSION) {
        init {
            /* الطريقة المدعومة لتفعيل WAL على المستوى الـhelper (API 16). النداء على
               `db.enableWriteAheadLogging()` جوّه onConfigure مش مضمون على كل جهاز. */
            try {
                setWriteAheadLoggingEnabled(true)
            } catch (t: Throwable) {
            }
        }

        override fun onConfigure(db: SQLiteDatabase) {
            db.setForeignKeyConstraintsEnabled(true)
            /* محاولة تانية على مستوى الاتصال، لو الـhelper ما قدرش. مش سبب لتوقف التطبيق. */
            try {
                db.enableWriteAheadLogging()
            } catch (t: Throwable) {
            }
            /* busy_timeout مفيش له setter في الـSDK العام (setBusyTimeout @hide)، فبنستخدم
               الـPRAGMA المدعوم. لو فشل، مش هنوقف التطبيق: الـretry في الكاتب بيغطي. */
            try {
                db.execSQL("PRAGMA busy_timeout = $BUSY_TIMEOUT_MS")
            } catch (t: Throwable) {
            }
        }

        override fun onCreate(db: SQLiteDatabase) {
            for (sql in SCHEMA) db.execSQL(sql)
        }

        override fun onOpen(db: SQLiteDatabase) {
            /* تاني مرة: بعض الأجهزة بتفتح القاعدة قبل onConfigure. نفس الـPRAGMA، وقيمته
               بتتظبط على الاتصال الحالي. */
            try {
                db.execSQL("PRAGMA busy_timeout = $BUSY_TIMEOUT_MS")
            } catch (t: Throwable) {
            }
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            /* v1 لسه أول نسخة. أي ترقية جاية بتتكتب هنا كخطوة مرقّمة في معاملة. */
        }
    }

    /** كاتب واحد. كل insert/update بيمر من هنا بالترتيب. */
    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "nova-db-writer").apply { isDaemon = true } }

    fun db(): SQLiteDatabase = helper.writableDatabase

    /**
     * إعادة محاولة لما القاعدة تكون مقفولة. `SQLiteDatabaseLockedException` عامة ومتاحة،
     * والانتظار تصاعدي بسيط (٢٥، ٥٠، ٧٥، ١٠٠ مللي) — أقصى تأخير إجمالي ٢٥٠ مللي.
     */
    private fun <T> retryOnLocked(attempts: Int = 4, block: () -> T): T {
        var last: Throwable? = null
        for (i in 0 until attempts) {
            try {
                return block()
            } catch (t: Throwable) {
                last = t
                val msg = (t.message ?: "").lowercase()
                val locked = t is android.database.sqlite.SQLiteDatabaseLockedException ||
                    msg.contains("locked") || msg.contains("busy")
                if (!locked) throw t
                noteBusy(t)
                try {
                    Thread.sleep(25L * (i + 1))
                } catch (ignored: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
            }
        }
        throw last ?: IllegalStateException("nova-db: write failed")
    }

    /** كتابة في الخلفية. اللي بيستدعي ما بيستناش القرص. */
    fun write(block: (SQLiteDatabase) -> Unit) {
        writer.execute {
            try {
                retryOnLocked {
                    db().beginTransaction()
                    try {
                        block(db())
                        db().setTransactionSuccessful()
                    } finally {
                        db().endTransaction()
                    }
                }
            } catch (t: Throwable) {
                noteBusy(t)
            }
        }
    }

    /** كتابة متزامنة، للترحيل بس: لازم نعرف النتيجة قبل ما نعلن العدّ. */
    @Synchronized
    fun writeNow(block: (SQLiteDatabase) -> Boolean): Boolean = try {
        retryOnLocked {
            val d = db()
            d.beginTransaction()
            try {
                val ok = block(d)
                d.setTransactionSuccessful()
                ok
            } finally {
                d.endTransaction()
            }
        }
    } catch (t: Throwable) {
        noteBusy(t)
        false
    }

    /* ---------- قراءة ---------- */

    fun conversations(limit: Int = 50): String {
        val out = JSONArray()
        db().rawQuery(NovaDbSql.CONVERSATIONS, arrayOf(limit.toString())).use { c ->
            while (c.moveToNext()) {
                out.put(JSONObject().put("id", c.getLong(0)).put("title", c.getString(1) ?: "")
                    .put("updated_at", c.getLong(2)).put("source", c.getString(3) ?: "")
                    .put("count", c.getLong(4)))
            }
        }
        return out.toString()
    }

    /** رسائل محادثة بمفتاحها القديم (c0…). ده اللي الصفحة بتقرا بيه بعد ما تحوّل المصدر. */
    fun messagesBySource(source: String, limit: Int = 500): String {
        val out = JSONArray()
        db().rawQuery(NovaDbSql.MESSAGES_BY_SOURCE, arrayOf(source, limit.toString())).use { c ->
            while (c.moveToNext()) {
                out.put(JSONObject().put("id", c.getLong(0)).put("role", c.getString(1))
                    .put("text", c.getString(2)).put("ts", c.getLong(3)))
            }
        }
        return out.toString()
    }

    fun messages(convId: Long, limit: Int = 200, beforeTs: Long = Long.MAX_VALUE): String {
        val out = JSONArray()
        db().rawQuery(NovaDbSql.MESSAGES, arrayOf(convId.toString(), beforeTs.toString(), limit.toString())).use { c ->
            while (c.moveToNext()) {
                out.put(JSONObject().put("id", c.getLong(0)).put("role", c.getString(1))
                    .put("text", c.getString(2)).put("ts", c.getLong(3)))
            }
        }
        return out.toString()
    }

    /**
     * بحث على النص المطبَّع. مفيش FTS5 على الجهاز، فالطريق ده هو المسار الأساسي:
     * `norm LIKE ?` على كلمة أو كلمتين، والنتيجة بالأحدث.
     */
    fun search(query: String, limit: Int = 30): String {
        val terms = NovaText.norm(query).split(' ').filter { it.length >= 2 }.take(4)
        if (terms.isEmpty()) return "[]"
        val args = (terms.map { "%$it%" } + listOf(limit.toString())).toTypedArray()
        val out = JSONArray()
        db().rawQuery(NovaDbSql.searchSql(terms), args).use { c ->
            while (c.moveToNext()) {
                out.put(JSONObject().put("id", c.getLong(0)).put("conv_id", c.getLong(1)).put("role", c.getString(2))
                    .put("text", c.getString(3)).put("ts", c.getLong(4)))
            }
        }
        return out.toString()
    }

    fun meta(): String {
        val out = JSONObject()
        db().rawQuery("SELECT key, value FROM meta", null).use { c ->
            while (c.moveToNext()) out.put(c.getString(0), c.getString(1))
        }
        return out.toString()
    }

    fun countMessages(): Long = db().rawQuery(NovaDbSql.COUNT_MESSAGES, null).use { c ->
        if (c.moveToFirst()) c.getLong(0) else 0L
    }

    fun countConversations(): Long = db().rawQuery(NovaDbSql.COUNT_CONVERSATIONS, null).use { c ->
        if (c.moveToFirst()) c.getLong(0) else 0L
    }

    /** قراءة نص من meta، أو null. */
    fun metaValue(key: String): String? = db().rawQuery("SELECT value FROM meta WHERE key = ?", arrayOf(key)).use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }

    fun putMeta(key: String, value: String) {
        val v = ContentValues()
        v.put("key", key)
        v.put("value", value)
        db().insertWithOnConflict("meta", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** كل فشل/انتظار على القاعدة بيتسجل. العدد ده هو اللي بيتقاس، مش الإحساس. */
    private fun noteBusy(t: Throwable) {
        try {
            val msg = (t.message ?: "").lowercase()
            val key = if (msg.contains("busy") || msg.contains("locked")) "busy" else "errors"
            val now = metaValue(key)?.toIntOrNull() ?: 0
            putMeta(key, (now + 1).toString())
            putMeta("last_$key", (t.javaClass.simpleName + ": " + (t.message ?: "")).take(200))
        } catch (ignored: Throwable) {
        }
    }

    companion object {
        const val NAME = "nova.db"
        const val VERSION = 1
        const val BUSY_TIMEOUT_MS = NovaDbSql.BUSY_TIMEOUT_MS

        /** الـSQL نفسه في [NovaDbSql] عشان الاختبار على الـJVM يشغّل نفس اللي بيشتغل هنا. */
        val SCHEMA = NovaDbSql.SCHEMA

        /** بصمة الرسالة في [NovaText] عشان تتختبر على الـJVM من غير أندرويد. */
        fun hash(convId: String, role: String, ts: Long, text: String): String = NovaText.hash(convId, role, ts, text)
    }
}
