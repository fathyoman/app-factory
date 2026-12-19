package com.builder.htmlapp.localbrain

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** SQLite-backed [MemoryStore]. Own database file; does not touch any existing storage. */
class SqliteMemoryStore(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "nova_local_brain.db", null, 2), MemoryStore {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE messages (id INTEGER PRIMARY KEY AUTOINCREMENT, conv TEXT NOT NULL, hash TEXT NOT NULL, " +
                "role TEXT NOT NULL, content TEXT NOT NULL, ts INTEGER NOT NULL, UNIQUE(conv, hash))"
        )
        db.execSQL("CREATE INDEX idx_messages_conv ON messages(conv, id)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS days (day TEXT PRIMARY KEY, summary TEXT NOT NULL, updated INTEGER NOT NULL)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        /* 1 -> 2: يوميات. الجدول بيتضاف من غير أي لمس لجدول الرسايل. */
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS days (day TEXT PRIMARY KEY, summary TEXT NOT NULL, updated INTEGER NOT NULL)"
        )
    }

    override fun insert(convId: String, msgId: String?, hash: String, role: String, content: String, ts: Long): Boolean {
        val v = ContentValues()
        v.put("conv", convId); v.put("hash", hash); v.put("role", role); v.put("content", content); v.put("ts", ts)
        return writableDatabase.insertWithOnConflict("messages", null, v, SQLiteDatabase.CONFLICT_IGNORE) != -1L
    }

    override fun last(convId: String, n: Int): List<StoredMessage> {
        val out = ArrayList<StoredMessage>()
        readableDatabase.rawQuery(
            "SELECT role, content, ts FROM messages WHERE conv=? ORDER BY id DESC LIMIT ?", arrayOf(convId, n.toString())
        ).use { c -> while (c.moveToNext()) out.add(StoredMessage(c.getString(0), c.getString(1), c.getLong(2))) }
        out.reverse()
        return out
    }

    override fun trim(convId: String, keep: Int) {
        writableDatabase.execSQL(
            "DELETE FROM messages WHERE conv=? AND id NOT IN (SELECT id FROM messages WHERE conv=? ORDER BY id DESC LIMIT ?)",
            arrayOf<Any>(convId, convId, keep)
        )
    }

    override fun trimConversations(keep: Int) {
        writableDatabase.execSQL(
            "DELETE FROM messages WHERE conv NOT IN (SELECT conv FROM messages GROUP BY conv ORDER BY MAX(id) DESC LIMIT ?)",
            arrayOf<Any>(keep)
        )
    }

    override fun deleteOlderThan(ts: Long) { writableDatabase.execSQL("DELETE FROM messages WHERE ts < ?", arrayOf<Any>(ts)) }
    override fun clear(convId: String) { writableDatabase.execSQL("DELETE FROM messages WHERE conv=?", arrayOf<Any>(convId)) }
    override fun clearAll() { writableDatabase.execSQL("DELETE FROM messages") }

    override fun count(convId: String): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM messages WHERE conv=?", arrayOf(convId)).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    /** ملخص يوم واحد. الكتابة بتستبدل ملخص نفس اليوم، مش بتضيف سطر جديد. */
    fun putDay(day: String, summary: String, updated: Long): Boolean {
        val v = ContentValues()
        v.put("day", day); v.put("summary", summary); v.put("updated", updated)
        return writableDatabase.insertWithOnConflict("days", null, v, SQLiteDatabase.CONFLICT_REPLACE) != -1L
    }

    fun day(day: String): String =
        readableDatabase.rawQuery("SELECT summary FROM days WHERE day=?", arrayOf(day)).use { c ->
            if (c.moveToFirst()) c.getString(0) else ""
        }

    fun daysCount(): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM days", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    /** كل الرسائل في القاعدة، من أي محادثة: اللي بيتعرض في التشخيص. */
    fun countAll(): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM messages", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
}
