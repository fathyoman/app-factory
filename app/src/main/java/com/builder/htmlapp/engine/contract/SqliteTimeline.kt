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
                    "call_id TEXT NOT NULL, handle TEXT NOT NULL, kind TEXT NOT NULL, " +
                    "deadline_at INTEGER NOT NULL, state TEXT NOT NULL, opened_at INTEGER NOT NULL, " +
                    "note TEXT NOT NULL DEFAULT '', PRIMARY KEY (call_id, handle))"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_events_call ON events(call_id)")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_events_at ON events(at)")
            /* One small row per call, kept longer than the raw event, so an older call can still be
               answered by name after its detail has been summarised away. */
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS calls (" +
                    "call_id TEXT PRIMARY KEY, tool TEXT NOT NULL, state TEXT NOT NULL, at INTEGER NOT NULL)"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_calls_at ON calls(at)")
            /* Old raw events are compacted into these, so a call that has aged out can still be
               answered: it happened, this many times, and how it ended. */
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS events_daily (" +
                    "day INTEGER NOT NULL, tool TEXT NOT NULL, state TEXT NOT NULL, " +
                    "count INTEGER NOT NULL, PRIMARY KEY (day, tool, state))"
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            /* Additive only: an older file keeps its rows. */
            if (oldVersion < 2) {
                try { db.execSQL("ALTER TABLE handles ADD COLUMN note TEXT NOT NULL DEFAULT ''") } catch (t: Throwable) { }
            }
            /* v2 keyed a promise by its handle alone, so two calls for the same app overwrote each
               other. The table is rebuilt with both, and every row is carried across. */
            if (oldVersion < 5) {
                try {
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS calls (" +
                            "call_id TEXT PRIMARY KEY, tool TEXT NOT NULL, state TEXT NOT NULL, at INTEGER NOT NULL)"
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS idx_calls_at ON calls(at)")
                } catch (t: Throwable) { }
            }
            if (oldVersion < 4) {
                try { db.execSQL("CREATE INDEX IF NOT EXISTS idx_events_at ON events(at)") } catch (t: Throwable) { }
                try {
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS events_daily (" +
                            "day INTEGER NOT NULL, tool TEXT NOT NULL, state TEXT NOT NULL, " +
                            "count INTEGER NOT NULL, PRIMARY KEY (day, tool, state))"
                    )
                } catch (t: Throwable) { }
            }
            if (oldVersion < 3) {
                try {
                    db.execSQL(
                        "CREATE TABLE handles_v3 (" +
                            "call_id TEXT NOT NULL, handle TEXT NOT NULL, kind TEXT NOT NULL, " +
                            "deadline_at INTEGER NOT NULL, state TEXT NOT NULL, opened_at INTEGER NOT NULL, " +
                            "note TEXT NOT NULL DEFAULT '', PRIMARY KEY (call_id, handle))"
                    )
                    db.execSQL(
                        "INSERT OR IGNORE INTO handles_v3 (call_id, handle, kind, deadline_at, state, opened_at, note) " +
                            "SELECT call_id, handle, kind, deadline_at, state, opened_at, note FROM handles"
                    )
                    db.execSQL("DROP TABLE handles")
                    db.execSQL("ALTER TABLE handles_v3 RENAME TO handles")
                } catch (t: Throwable) { }
            }
        }
    }

    /** The last reason a write failed, for diagnostics. A silent failure is a lie by omission. */
    @Volatile var lastWriteError: String? = null
        private set

    private fun note(t: Throwable) { lastWriteError = (t.message ?: t.javaClass.simpleName).take(200) }

    /** Reads the reason and clears it, so it belongs to the write that produced it. */
    override fun takeWriteError(): String? {
        val e = lastWriteError
        lastWriteError = null
        return e
    }

    /**
     * Synchronous on purpose: the caller has to be able to see that the write failed, and a
     * background thread hides the answer from the result it belongs to. One row insert is cheap.
     */
    override fun append(event: TimelineEvent) {
        try {
                val v = ContentValues()
                v.put("call_id", event.callId)
                v.put("tool", event.tool)
                v.put("state", event.state.name.lowercase())
                v.put("at", event.at)
                v.put("note", event.note.take(300))
            val row = helper.writableDatabase.insert("events", null, v)
            /* insert() answers -1 when it could not write. A stored -1 is not a stored event. */
            if (row < 0L) { lastWriteError = "insert returned -1"; return }
        } catch (t: Throwable) {
            /* A timeline write must never break the turn that produced it, but it must not vanish
               either: the reason is kept and reaches the result through accept(). */
            note(t)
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
        } catch (t: Throwable) { note(t) }
    }

    override fun close(callId: String, handle: String, state: ToolState, at: Long, evidenceRef: String) {
        try {
            helper.writableDatabase.delete("handles", "call_id = ? AND handle = ?", arrayOf(callId, handle))
        } catch (t: Throwable) { note(t) }
    }

    /**
     * Ages raw events out into daily summaries. A record an open promise points at is never touched,
     * however old: an open task's own history has to stay readable while the task is open.
     */
    fun compact(now: Long, keepDays: Int = TimelineRetention.KEEP_DAYS) {
        val cutoff = TimelineRetention.cutoff(now, keepDays)
        val callCutoff = TimelineRetention.callCutoff(now)
        try {
            val db = helper.writableDatabase
            /* One transaction for the whole pass. A summary written and a raw row left behind would
               double-count on the next attempt, which is worse than not compacting at all. */
            db.beginTransaction()
            try {
                val open = "call_id NOT IN (SELECT call_id FROM handles)"
                /* The per-call index first: the last state each call reached, kept for a year. */
                db.execSQL(
                    "INSERT OR IGNORE INTO calls (call_id, tool, state, at) " +
                        "SELECT e.call_id, e.tool, e.state, e.at FROM events e " +
                        "WHERE e.at < ? AND e.$open " +
                        /* Write order, not the timestamp: a dispatch and its outcome can land in
                           the same millisecond, and the later fact has to win the tie. */
                        "AND e.id = (SELECT MAX(x.id) FROM events x WHERE x.call_id = e.call_id)",
                    arrayOf(cutoff.toString())
                )
                val c = db.rawQuery(
                    "SELECT (at/${TimelineRetention.DAY_MS})*${TimelineRetention.DAY_MS} AS day, tool, state, COUNT(*) " +
                        "FROM events WHERE at < ? AND $open GROUP BY day, tool, state",
                    arrayOf(cutoff.toString())
                )
                val days = ArrayList<Long>(); val tools = ArrayList<String>()
                val states = ArrayList<String>(); val counts = ArrayList<Int>()
                try {
                    while (c.moveToNext()) {
                        days.add(c.getLong(0)); tools.add(c.getString(1) ?: "")
                        states.add(c.getString(2) ?: ""); counts.add(c.getInt(3))
                    }
                } finally { c.close() }
                for (i in days.indices) {
                    var had = 0
                    val q = db.rawQuery(
                        "SELECT count FROM events_daily WHERE day = ? AND tool = ? AND state = ?",
                        arrayOf(days[i].toString(), tools[i], states[i])
                    )
                    try { if (q.moveToNext()) had = q.getInt(0) } finally { q.close() }
                    val v = ContentValues()
                    v.put("day", days[i]); v.put("tool", tools[i]); v.put("state", states[i]); v.put("count", had + counts[i])
                    db.insertWithOnConflict("events_daily", null, v, SQLiteDatabase.CONFLICT_REPLACE)
                }
                db.execSQL("DELETE FROM events WHERE at < ? AND $open", arrayOf(cutoff.toString()))
                /* Past the index horizon a call is only counted, never named. Open promises keep
                   their row whatever its age. */
                db.execSQL("DELETE FROM calls WHERE at < ? AND $open", arrayOf(callCutoff.toString()))
                /* The ceiling is not a licence to delete history that has not been summarised. Only
                   rows already folded into the daily counts and indexed above may go; a burst of
                   recent activity can therefore leave the store above the ceiling until those rows
                   age past the horizon. That is reported, never hidden, and never resolved by
                   deleting a row a reader might still want. */
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } catch (t: Throwable) { note(t) }
    }

    /** How many raw rows and per-call rows are stored right now. */
    fun counts(): Pair<Int, Int> {
        var raw = 0
        var calls = 0
        try {
            val a = helper.readableDatabase.rawQuery("SELECT COUNT(*) FROM events", null)
            try { if (a.moveToNext()) raw = a.getInt(0) } finally { a.close() }
            val b = helper.readableDatabase.rawQuery("SELECT COUNT(*) FROM calls", null)
            try { if (b.moveToNext()) calls = b.getInt(0) } finally { b.close() }
        } catch (t: Throwable) { note(t) }
        return raw to calls
    }

    /** Everything still stored, in one document. Compaction summaries included: they are records too. */
    fun export(): String {
        val b = StringBuilder(4096)
        b.append("{\"handles\":[")
        try {
            val c = helper.readableDatabase.rawQuery(
                "SELECT call_id, handle, kind, deadline_at, state, opened_at, note FROM handles", null
            )
            var first = true
            try {
                while (c.moveToNext()) {
                    if (!first) b.append(',')
                    first = false
                    b.append("{\"call_id\":").append(js(c.getString(0))).append(",\"handle\":").append(js(c.getString(1)))
                        .append(",\"kind\":").append(js(c.getString(2))).append(",\"deadline_at\":").append(c.getLong(3))
                        .append(",\"state\":").append(js(c.getString(4))).append(",\"opened_at\":").append(c.getLong(5))
                        .append(",\"note\":").append(js(c.getString(6))).append('}')
                }
            } finally { c.close() }
        } catch (t: Throwable) { note(t) }
        b.append("],\"events\":[")
        try {
            val c = helper.readableDatabase.rawQuery("SELECT call_id, tool, state, at, note FROM events ORDER BY at", null)
            var first = true
            try {
                while (c.moveToNext()) {
                    if (!first) b.append(',')
                    first = false
                    b.append("{\"call_id\":").append(js(c.getString(0))).append(",\"tool\":").append(js(c.getString(1)))
                        .append(",\"state\":").append(js(c.getString(2))).append(",\"at\":").append(c.getLong(3))
                        .append(",\"note\":").append(js(c.getString(4))).append('}')
                }
            } finally { c.close() }
        } catch (t: Throwable) { note(t) }
        b.append("],\"calls\":[")
        try {
            val c = helper.readableDatabase.rawQuery("SELECT call_id, tool, state, at FROM calls ORDER BY at", null)
            var first = true
            try {
                while (c.moveToNext()) {
                    if (!first) b.append(',')
                    first = false
                    b.append("{\"call_id\":").append(js(c.getString(0))).append(",\"tool\":").append(js(c.getString(1)))
                        .append(",\"state\":").append(js(c.getString(2))).append(",\"at\":").append(c.getLong(3)).append('}')
                }
            } finally { c.close() }
        } catch (t: Throwable) { note(t) }
        b.append("],\"daily\":[")
        try {
            val c = helper.readableDatabase.rawQuery("SELECT day, tool, state, count FROM events_daily ORDER BY day", null)
            var first = true
            try {
                while (c.moveToNext()) {
                    if (!first) b.append(',')
                    first = false
                    b.append("{\"day\":").append(c.getLong(0)).append(",\"tool\":").append(js(c.getString(1)))
                        .append(",\"state\":").append(js(c.getString(2))).append(",\"count\":").append(c.getInt(3)).append('}')
                }
            } finally { c.close() }
        } catch (t: Throwable) { note(t) }
        val (rawRows, callRows) = counts()
        b.append("],\"ceiling\":{\"raw_events\":").append(rawRows)
            .append(",\"max_raw_events\":").append(TimelineRetention.MAX_RAW_EVENTS)
            .append(",\"call_rows\":").append(callRows)
            .append(",\"max_call_rows\":").append(TimelineRetention.MAX_CALL_ROWS)
            .append(",\"max_open_promises\":").append(TimelineRetention.MAX_OPEN_PROMISES)
            .append(",\"over\":").append(rawRows > TimelineRetention.MAX_RAW_EVENTS || callRows > TimelineRetention.MAX_CALL_ROWS)
            .append('}')
        b.append(",\"horizon\":{\"raw_event_days\":").append(TimelineRetention.KEEP_DAYS)
            .append(",\"per_call_index_days\":").append(TimelineRetention.CALL_KEEP_DAYS)
            .append(",\"note\":").append(js(TimelineRetention.horizonNote())).append('}')
        b.append(",\"last_write_error\":").append(if (lastWriteError == null) "null" else js(lastWriteError)).append('}')
        return b.toString()
    }

    private fun js(s: String?): String {
        if (s == null) return "null"
        val b = StringBuilder(s.length + 2)
        b.append('"')
        for (ch in s) when {
            ch == '"' -> b.append("\\\"")
            ch == '\\' -> b.append("\\\\")
            ch == '\n' -> b.append("\\n")
            ch == '\r' -> b.append("\\r")
            ch == '\t' -> b.append("\\t")
            ch < ' ' -> b.append(" ")
            else -> b.append(ch)
        }
        return b.append('"').toString()
    }

    /** A row written by an older build must not crash the read: an unknown name is skipped. */
    private inline fun <reified T : Enum<T>> enumOrNull(s: String?): T? =
        try { if (s == null) null else enumValueOf<T>(s.uppercase()) } catch (t: Throwable) { null }

    companion object {
        const val DB_NAME = "nova-timeline.db"
        const val DB_VERSION = 5
    }
}
