package com.builder.htmlapp.nativeui

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * المخزن على الموبايل: قاعدة `nova_store.db` لوحدها. مابتلمسش `nova_local_brain.db` ولا تخزين الصفحة.
 *
 * الملف ده محوّل بس: بيمرّر الـSQL لـ[SQLiteDatabase]، وكل الشغل (الـDDL والاستعلامات) في
 * [NovaStoreCore] — عشان نفس الكود يتقاس على SQLite حقيقي في التست.
 */
class SqliteNovaStore(context: Context) :
    SQLiteOpenHelper(context.applicationContext, NovaStoreSchema.DB_NAME, null, NovaStoreSchema.VERSION),
    NovaStore {

    private val core: NovaStoreCore by lazy { NovaStoreCore(AndroidNovaSql(writableDatabase)) }

    override fun onCreate(db: SQLiteDatabase) {
        NovaStoreCore(AndroidNovaSql(db)).ensureSchema()
    }

    /**
     * نسخة من الملف قبل أي ترقية. الترقية اللي بتفشل في نصها بتسيب قاعدة مش قابلة للفتح،
     * ووقتها النسخة دي هي اللي بترجّع له بياناته.
     */
    private fun backupBefore(db: SQLiteDatabase, oldVersion: Int): java.io.File? = try {
        val src = java.io.File(db.path)
        if (!src.isFile) null else {
            val dst = java.io.File(src.parentFile, src.name + ".bak-v" + oldVersion)
            src.copyTo(dst, overwrite = true)
            dst
        }
    } catch (t: Throwable) {
        android.util.Log.e("NOVA_STORE", "backup before upgrade failed", t)
        null
    }

    /**
     * قاعدة أقدم من الكود: SQLiteOpenHelper بيرمي استثناء افتراضيًا، والقاعدة تبقى مش قابلة للفتح
     * وكل أدوات المخزن تختفي. بدل كده بنسجّل ونكمّل: الجداول الناقصة بتتعمل، والزيادة بتفضل مكانها.
     */
    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        android.util.Log.w("NOVA_STORE", "downgrade " + oldVersion + " -> " + newVersion + ": keeping the file, adding what is missing")
        try { NovaStoreCore(AndroidNovaSql(db)).ensureSchema() } catch (t: Throwable) {
            android.util.Log.e("NOVA_STORE", "downgrade ensureSchema failed", t)
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        backupBefore(db, oldVersion)
        /* كل جملة ترقية من [NovaStoreCore.upgrades] — يعني نفس اللي التست بيعمل عليه على SQLite
           حقيقي، مش نسخة تانية هنا. الفشل بيتشال لو الجملة متطبّقة أصلًا (العمود موجود). */
        val core = NovaStoreCore(AndroidNovaSql(db))
        for (statement in core.upgrades(oldVersion)) {
            try {
                db.execSQL(statement)
            } catch (_: Throwable) {
                /* موجود بالفعل: قاعدة اتعملت بالشكل الجديد. */
            }
        }
        /* كل جملة تانية بـIF NOT EXISTS، فمافيش صف موجود بيتمسح. */
        core.ensureSchema()
    }

    override fun insert(table: String, values: Map<String, Any?>): Long = core.insert(table, values)

    override fun update(table: String, id: Long, changes: Map<String, Any?>): Int = core.update(table, id, changes)

    override fun read(table: String, id: Long): StoreRecord? = core.read(table, id)

    override fun readAll(table: String): List<StoreRecord> = core.readAll(table)

    override fun count(table: String): Int = core.count(table)
}

/** الترجمة الحرفية لـ[NovaSql] على أندرويد. */
class AndroidNovaSql(private val db: SQLiteDatabase) : NovaSql {

    override fun exec(sql: String) {
        db.execSQL(sql)
    }

    override fun insert(table: String, values: Map<String, Any?>): Long = try {
        val cv = ContentValues()
        for ((k, v) in values) put(cv, k, v)
        db.insert(table, null, cv)
    } catch (e: Throwable) {
        -1L
    }

    override fun update(table: String, id: Long, changes: Map<String, Any?>): Int = try {
        val cv = ContentValues()
        for ((k, v) in changes) put(cv, k, v)
        db.update(table, cv, "id = ?", arrayOf(id.toString()))
    } catch (e: Throwable) {
        -1
    }

    override fun rows(sql: String, args: List<String>): List<Map<String, String?>> = try {
        db.rawQuery(sql, if (args.isEmpty()) null else args.toTypedArray()).use { c ->
            val names = c.columnNames
            val out = ArrayList<Map<String, String?>>()
            while (c.moveToNext()) {
                val m = LinkedHashMap<String, String?>()
                for (i in names.indices) {
                    m[names[i]] = when (c.getType(i)) {
                        Cursor.FIELD_TYPE_NULL -> null
                        Cursor.FIELD_TYPE_INTEGER -> c.getLong(i).toString()
                        Cursor.FIELD_TYPE_FLOAT -> canon(c.getDouble(i))
                        else -> c.getString(i)
                    }
                }
                out.add(m)
            }
            out
        }
    } catch (e: Throwable) {
        emptyList()
    }

    private fun put(cv: ContentValues, key: String, v: Any?) {
        when (v) {
            null -> cv.putNull(key)
            is Boolean -> cv.put(key, if (v) 1 else 0)
            is Int -> cv.put(key, v)
            is Long -> cv.put(key, v)
            is Double -> cv.put(key, v)
            is Float -> cv.put(key, v.toDouble())
            else -> cv.put(key, v.toString())
        }
    }
}
