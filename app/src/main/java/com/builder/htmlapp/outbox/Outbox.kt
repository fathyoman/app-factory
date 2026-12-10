package com.builder.htmlapp.outbox

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.outbox.OutboxSql.CANCELED_ERROR
import com.builder.htmlapp.outbox.OutboxSql.CLAIM
import com.builder.htmlapp.outbox.OutboxSql.COLUMNS
import com.builder.htmlapp.outbox.OutboxSql.CREATE
import com.builder.htmlapp.outbox.OutboxSql.DB_NAME
import com.builder.htmlapp.outbox.OutboxSql.DB_VERSION
import com.builder.htmlapp.outbox.OutboxSql.SELECT_NEXT
import com.builder.htmlapp.outbox.OutboxSql.STATE_CANCELED
import com.builder.htmlapp.outbox.OutboxSql.STATE_DONE
import com.builder.htmlapp.outbox.OutboxSql.STATE_FAILED
import com.builder.htmlapp.outbox.OutboxSql.STATE_INFLIGHT
import com.builder.htmlapp.outbox.OutboxSql.STATE_PENDING
import com.builder.htmlapp.outbox.OutboxSql.STATE_UNKNOWN
import com.builder.htmlapp.outbox.OutboxSql.TABLE
import com.builder.htmlapp.outbox.OutboxSql.UNKNOWN_ERROR
import org.json.JSONArray
import org.json.JSONObject

/**
 * A durable outbox for the three sends the page can ask for: SMS, WhatsApp, email.
 *
 * Before this, the page called a bridge, the bridge opened the composer, and if the app died in
 * between the message was simply gone with no record. Now the row is written first, in SQLite, and the
 * composer is opened from that row: a kill mid-send leaves a row that says what happened instead of
 * silence.
 *
 * States: pending (waiting, maybe for a backoff), inflight (a send is running now), done (handed to the
 * messaging app), failed (out of attempts, last_error says why), unknown (was inflight when the app
 * died: it may or may not have left, and we never claim it did), canceled (the owner or the risk gate
 * stopped it).
 */
class Outbox private constructor(ctx: Context) {

    private val helper = object : SQLiteOpenHelper(ctx.applicationContext, DB_NAME, null, DB_VERSION) {
        override fun onCreate(db: SQLiteDatabase) {
            CREATE.forEach { db.execSQL(it) }
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // v1 is the first version; nothing to migrate yet.
            CREATE.forEach { db.execSQL(it) }
        }
    }

    data class Row(
        val id: Long,
        val kind: String,
        val target: String,
        val payload: String,
        val risk: String,
        val state: String,
        val attempts: Int,
        val notBefore: Long,
        val lastError: String,
        val createdAt: Long
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("id", id)
            .put("kind", kind)
            .put("target", target)
            .put("risk", risk)
            .put("state", state)
            .put("attempts", attempts)
            .put("notBefore", notBefore)
            .put("lastError", lastError)
            .put("createdAt", createdAt)
    }

    private fun db(): SQLiteDatabase = helper.writableDatabase

    /** Writes the row. Returns its id; -1 only if SQLite itself refused, which the caller must report. */
    @JvmOverloads fun enqueue(kind: String, target: String, payload: String, risk: Risk, now: Long = System.currentTimeMillis()): Long {
        val v = ContentValues()
        v.put("kind", kind)
        v.put("target", target)
        v.put("payload", payload)
        v.put("risk", risk.name)
        v.put("state", STATE_PENDING)
        v.put("attempts", 0)
        v.put("not_before", 0L)
        v.put("last_error", "")
        v.put("created_at", now)
        v.put("updated_at", now)
        return try {
            db().insert(TABLE, null, v)
        } catch (_: Throwable) {
            -1L
        }
    }

    /**
     * Claims the oldest due row that has nothing older still open for the same target, so a queue to one
     * recipient keeps its order. The claim is a conditional UPDATE: two workers cannot both win it.
     */
    @JvmOverloads fun claimNext(now: Long = System.currentTimeMillis()): Row? {
        val id = try {
            db().rawQuery(SELECT_NEXT, arrayOf(now.toString(), now.toString())).use { c ->
                if (c.moveToFirst()) c.getLong(0) else -1L
            }
        } catch (_: Throwable) {
            -1L
        }
        if (id < 0) return null
        return claim(id, now)
    }

    /** Fenced claim of one row: only a pending row can become inflight, and only once. */
    @JvmOverloads fun claim(id: Long, now: Long = System.currentTimeMillis()): Row? {
        val changed = try {
            db().compileStatement(CLAIM).use { st ->
                st.bindLong(1, now)
                st.bindLong(2, id)
                st.executeUpdateDelete()
            }
        } catch (_: Throwable) {
            0
        }
        if (changed != 1) return null
        return get(id)
    }

    fun get(id: Long): Row? = try {
        db().rawQuery("SELECT $COLUMNS FROM $TABLE WHERE id = ?", arrayOf(id.toString())).use { c ->
            if (c.moveToFirst()) read(c) else null
        }
    } catch (_: Throwable) {
        null
    }

    @JvmOverloads fun markDone(id: Long, now: Long = System.currentTimeMillis()) {
        update(id, STATE_DONE, "", now, null)
    }

    @JvmOverloads fun markUnknown(id: Long, error: String, now: Long = System.currentTimeMillis()) {
        update(id, STATE_UNKNOWN, error, now, null)
    }

    @JvmOverloads fun markCanceled(id: Long, error: String, now: Long = System.currentTimeMillis()) {
        update(id, STATE_CANCELED, error, now, null)
    }

    /** A failed attempt: back off, or give up when the attempts are spent. */
    @JvmOverloads fun markRetry(id: Long, error: String, now: Long = System.currentTimeMillis()) {
        val row = get(id) ?: return
        if (OutboxPolicy.giveUp(row.attempts)) {
            update(id, STATE_FAILED, error, now, null)
        } else {
            update(id, STATE_PENDING, error, now, OutboxPolicy.nextAttemptAt(now, row.attempts))
        }
    }

    /**
     * Called once when the app starts. A row still marked inflight belongs to a process that is gone; if
     * it is old enough we stop pretending we know and say unknown instead.
     */
    @JvmOverloads fun recover(now: Long = System.currentTimeMillis()): Int {
        val stale = try {
            db().rawQuery(
                "SELECT id, created_at FROM $TABLE WHERE state = ?",
                arrayOf(STATE_INFLIGHT)
            ).use { c ->
                val ids = ArrayList<Long>()
                while (c.moveToNext()) {
                    if (OutboxPolicy.isStaleInflight(c.getLong(1), now)) ids.add(c.getLong(0))
                }
                ids
            }
        } catch (_: Throwable) {
            emptyList<Long>()
        }
        stale.forEach { markUnknown(it, UNKNOWN_ERROR, now) }
        return stale.size
    }

    fun cancel(id: Long): Boolean {
        val changed = try {
            db().compileStatement(
                "UPDATE $TABLE SET state = ?, last_error = ?, updated_at = ? WHERE id = ? AND state IN (?, ?, ?)"
            ).use { st ->
                st.bindString(1, STATE_CANCELED)
                st.bindString(2, CANCELED_ERROR)
                st.bindLong(3, System.currentTimeMillis())
                st.bindLong(4, id)
                st.bindString(5, STATE_PENDING)
                st.bindString(6, STATE_FAILED)
                st.bindString(7, STATE_UNKNOWN)
                st.executeUpdateDelete()
            }
        } catch (_: Throwable) {
            0
        }
        return changed == 1
    }

    fun retryNow(id: Long): Boolean {
        val changed = try {
            db().compileStatement(
                "UPDATE $TABLE SET state = ?, not_before = 0, last_error = '', updated_at = ? WHERE id = ? AND state IN (?, ?, ?)"
            ).use { st ->
                st.bindString(1, STATE_PENDING)
                st.bindLong(2, System.currentTimeMillis())
                st.bindLong(3, id)
                st.bindString(4, STATE_PENDING)
                st.bindString(5, STATE_FAILED)
                st.bindString(6, STATE_UNKNOWN)
                st.executeUpdateDelete()
            }
        } catch (_: Throwable) {
            0
        }
        return changed == 1
    }

    @JvmOverloads fun rows(limit: Int = 20): List<Row> = try {
        db().rawQuery(
            "SELECT $COLUMNS FROM $TABLE WHERE state <> ? ORDER BY id DESC LIMIT ?",
            arrayOf(STATE_DONE, limit.toString())
        ).use { c ->
            val out = ArrayList<Row>()
            while (c.moveToNext()) out.add(read(c))
            out
        }
    } catch (_: Throwable) {
        emptyList()
    }

    fun openCount(): Int = try {
        db().rawQuery(
            "SELECT COUNT(*) FROM $TABLE WHERE state IN (?, ?, ?, ?)",
            arrayOf(STATE_PENDING, STATE_INFLIGHT, STATE_FAILED, STATE_UNKNOWN)
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
    } catch (_: Throwable) {
        0
    }

    /** The whole outbox as JSON for the settings screen, newest first. */
    fun json(): String {
        val arr = JSONArray()
        rows(30).forEach { arr.put(it.toJson()) }
        return JSONObject()
            .put("rows", arr)
            .put("open", openCount())
            .toString()
    }

    private fun update(id: Long, state: String, error: String, now: Long, notBefore: Long?) {
        try {
            val sql = if (notBefore == null) {
                "UPDATE $TABLE SET state = ?, last_error = ?, updated_at = ? WHERE id = ?"
            } else {
                "UPDATE $TABLE SET state = ?, last_error = ?, updated_at = ?, not_before = ? WHERE id = ?"
            }
            db().compileStatement(sql).use { st ->
                st.bindString(1, state)
                st.bindString(2, error)
                st.bindLong(3, now)
                if (notBefore == null) {
                    st.bindLong(4, id)
                } else {
                    st.bindLong(4, notBefore)
                    st.bindLong(5, id)
                }
                st.executeUpdateDelete()
            }
        } catch (_: Throwable) {
            // A failed bookkeeping write must not crash a send that already happened.
        }
    }

    private fun read(c: android.database.Cursor): Row = Row(
        id = c.getLong(0),
        kind = c.getString(1),
        target = c.getString(2) ?: "",
        payload = c.getString(3) ?: "",
        risk = c.getString(4) ?: "SEND",
        state = c.getString(5) ?: STATE_PENDING,
        attempts = c.getInt(6),
        notBefore = c.getLong(7),
        lastError = c.getString(8) ?: "",
        createdAt = c.getLong(9)
    )

    companion object {
        @Volatile private var instance: Outbox? = null

        fun get(ctx: Context): Outbox = instance ?: synchronized(this) {
            instance ?: Outbox(ctx).also { instance = it }
        }
    }
}
