package com.builder.htmlapp.nativeui

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * المخزن الأصلي: قاعدة `nova_store.db` لوحدها. مابتلمسش `nova_local_brain.db` ولا تخزين الصفحة.
 *
 * الملف ده رقيق بقصد: كل القرارات (إيه يتكتب، وإيه يعتبر نجاح) في [VerifiedWrite]. هنا SQL بس.
 */
class SqliteNovaStore(context: Context) :
    SQLiteOpenHelper(context.applicationContext, NovaStoreSchema.DB_NAME, null, NovaStoreSchema.VERSION),
    NovaStore {

    override fun onCreate(db: SQLiteDatabase) {
        for (t in NovaStoreSchema.tables) {
            db.execSQL(createSql(t))
        }
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_tasks_done ON tasks(done)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_time_log_day ON time_log(day)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_wird_day ON wird(day)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_cards_due ON cards(due_ts)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_project_tasks_pid ON project_tasks(project_id)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_health_kind ON health(kind)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_projects_name ON projects(name)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_skills_name ON skills(name)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_muhasaba_day ON muhasaba(day)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_tasbeeh_day_name ON tasbeeh(day, name)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        /* إصدار ١ بس لحد الآن. أي جدول جديد بيتضاف بـIF NOT EXISTS عشان مايلمسش صف موجود. */
        onCreate(db)
    }

    private fun createSql(t: StoreTable): String {
        val cols = t.columns.joinToString(", ") { c ->
            when (c) {
                NovaStoreSchema.ID -> "id INTEGER PRIMARY KEY AUTOINCREMENT"
                "ts", "created_ts", "done_ts", "due_ts", "project_id", "count", "minutes", "value", "score", "done", "priority", "iv" ->
                    c + " NUMERIC"
                else -> c + " TEXT"
            }
        }
        return "CREATE TABLE IF NOT EXISTS " + t.name + " (" + cols + ")"
    }

    override fun insert(table: String, values: Map<String, Any?>): Long = try {
        val cv = ContentValues()
        for ((k, v) in values) put(cv, k, v)
        writableDatabase.insert(table, null, cv)
    } catch (e: Throwable) {
        -1L
    }

    override fun update(table: String, id: Long, changes: Map<String, Any?>): Int = try {
        val cv = ContentValues()
        for ((k, v) in changes) put(cv, k, v)
        writableDatabase.update(table, cv, "id = ?", arrayOf(id.toString()))
    } catch (e: Throwable) {
        -1
    }

    override fun read(table: String, id: Long): StoreRecord? = try {
        writableDatabase.rawQuery("SELECT * FROM " + table + " WHERE id = ? LIMIT 1", arrayOf(id.toString()))
            .use { c -> if (c.moveToFirst()) row(table, c) else null }
    } catch (e: Throwable) {
        null
    }

    override fun readAll(table: String): List<StoreRecord> = try {
        writableDatabase.rawQuery("SELECT * FROM " + table + " ORDER BY id", null).use { c ->
            val out = ArrayList<StoreRecord>()
            while (c.moveToNext()) out.add(row(table, c))
            out
        }
    } catch (e: Throwable) {
        emptyList()
    }

    override fun count(table: String): Int = try {
        writableDatabase.rawQuery("SELECT COUNT(*) FROM " + table, null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    } catch (e: Throwable) {
        0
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

    private fun row(table: String, c: Cursor): StoreRecord {
        val names = c.columnNames
        val f = LinkedHashMap<String, String?>()
        for (i in names.indices) {
            f[names[i]] = when (c.getType(i)) {
                Cursor.FIELD_TYPE_NULL -> null
                Cursor.FIELD_TYPE_INTEGER -> c.getLong(i).toString()
                Cursor.FIELD_TYPE_FLOAT -> canon(c.getDouble(i))
                else -> c.getString(i)
            }
        }
        return StoreRecord(table, f[NovaStoreSchema.ID]?.toLongOrNull() ?: -1L, f)
    }
}
