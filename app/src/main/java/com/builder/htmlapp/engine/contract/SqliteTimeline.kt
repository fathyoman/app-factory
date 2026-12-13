package com.builder.htmlapp.engine.contract

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The timeline on disk: every result, every transition, and the handles still open.
 *
 * Its own database file. No existing database, table or column is touched, and nothing is migrated:
 * a missing file is created empty, and losing it costs history, never behaviour.
 *
 * Writes of results go through one background thread so a chat turn never waits on SQLite. Opening
 * and closing a handle is synchronous and small, because the verifier reads it immediately after.
 */
class SqliteTimeline(ctx: Context) : Timeline {

    private val helper = object : SQLiteOpenHelper(ctx.applicationContext, DB_NAME, null, DB_VERSION) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS events (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, call_id TEXT NOT NULL, tool TEXT NOT NULL, " +
                    "state TEXT NOT NULL, at INTEGER NOT NULL, note TEXT NOT NULL DEFAULT '')"
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS handles (" +
                    "handle TEXT PRIMARY KEY, call_id TEXT NOT NULL, kind TEXT NOT NULL, " +
                    "deadline_at INTEGER NOT NULL, state TEXT NOT NULL, opened_at INTEGER NOT NULL, " +
                    "note TEXT NOT NULL DEFAULT '')"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_events_call ON events(call_id)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            /* Additive only: an older file keeps its rows, it just gains the column. */
            if (oldVersion < 2) {
                try { db.execSQL("ALTER TABLE handles ADD COLUMN note TEXT NOT NULL DEFAULT ''") } catch (t: Throwable) { }
            }
        }
    }

    private val writer: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "nova-timeline").apply { isDaemon = true }
    }

    override fun append(event: TimelineEvent) {
        writer.execute {
            try {
                val v = ContentValues()
                v.put("call_id", event.callId)
                v.put("tool", event.tool)
                v.put("state", event.state.name.lowercase())
                v.put("at", event.at)
                v.put("note", event.note.take(300))
                helper.writableDatabase.insert("events", null, v)
                /* No row cap here. Only outcomes, promises and transitions reach this table (a read
                   that answered itself never does), so its growth follows what the user asked for,
                   not how much the app read. A cap here would quietly drop the record that matters. */
            } catch (t: Throwable) {
                /* A timeline write must never break the turn that produced it. */
            }
        }
    }

    override fun open(): List<OpenHandle> {
        val out = ArrayList<OpenHandle>()
        try {
            val c = helper.readableDatabase.rawQuery(
                "SELECT call_id, handle, kind, deadline_at, state, opened_at, note FROM handles", null
            )
            try {
                while (c.moveToNext()) {
                    val callId = c.getString(0) ?: continue
                    val handle = c.getString(1) ?: continue
                    val kind = enumOrNull<HandleKind>(c.getString(2)) ?: continue
                    val state = enumOrNull<ToolState>(c.getString(4)) ?: continue
                    out.add(OpenHandle(callId, handle, kind, c.getLong(3), state, c.getLong(5), c.getString(6) ?: ""))
                }
            } finally { c.close() }
        } catch (t: Throwable) { }
        return out
    }

    override fun openHandle(h: OpenHandle) {
        try {
            val v = ContentValues()
            v.put("handle", h.handle)
            v.put("call_id", h.callId)
            v.put("kind", h.kind.name.lowercase())
            v.put("deadline_at", h.deadlineAt)
            v.put("state", h.state.name.lowercase())
            v.put("opened_at", if (h.openedAt > 0L) h.openedAt else System.currentTimeMillis())
            v.put("note", h.note.take(200))
            helper.writableDatabase.insertWithOnConflict("handles", null, v, SQLiteDatabase.CONFLICT_REPLACE)
        } catch (t: Throwable) { }
    }

    override fun close(handle: String, state: ToolState, at: Long, evidenceRef: String) {
        try {
            helper.writableDatabase.delete("handles", "handle = ?", arrayOf(handle))
        } catch (t: Throwable) { }
    }

    /** A row written by an older build must not crash the read: an unknown name is skipped. */
    private inline fun <reified T : Enum<T>> enumOrNull(s: String?): T? =
        try { if (s == null) null else enumValueOf<T>(s.uppercase()) } catch (t: Throwable) { null }

    companion object {
        const val DB_NAME = "nova-timeline.db"
        const val DB_VERSION = 2
    }
}
