package com.builder.htmlapp.outbox

/**
 * Schema and statements of the outbox, kept free of Android types so the real SQL can be run against a
 * real SQLite file in a JVM test. The Android store ([Outbox]) uses these exact strings.
 */
object OutboxSql {
    const val DB_NAME = "nova_outbox.db"
    const val DB_VERSION = 1
    const val TABLE = "pending_actions"

    const val STATE_PENDING = "pending"
    const val STATE_INFLIGHT = "inflight"
    const val STATE_DONE = "done"
    const val STATE_FAILED = "failed"
    const val STATE_UNKNOWN = "unknown"
    const val STATE_CANCELED = "canceled"

    const val UNKNOWN_ERROR = "التطبيق اتقفل وسط الإرسال، مش متأكد إنه خرج"
    const val CANCELED_ERROR = "اتلغى"

    const val COLUMNS = "id, kind, target, payload, risk, state, attempts, not_before, last_error, created_at"

    val CREATE = listOf(
        """
        CREATE TABLE IF NOT EXISTS pending_actions (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            kind TEXT NOT NULL,
            target TEXT NOT NULL DEFAULT '',
            payload TEXT NOT NULL DEFAULT '',
            risk TEXT NOT NULL DEFAULT 'SEND',
            state TEXT NOT NULL DEFAULT 'pending',
            attempts INTEGER NOT NULL DEFAULT 0,
            not_before INTEGER NOT NULL DEFAULT 0,
            last_error TEXT NOT NULL DEFAULT '',
            created_at INTEGER NOT NULL,
            updated_at INTEGER NOT NULL
        )
        """.trimIndent(),
        "CREATE INDEX IF NOT EXISTS idx_pending_state ON pending_actions(state, not_before)",
        "CREATE INDEX IF NOT EXISTS idx_pending_target ON pending_actions(target, id)"
    )

    /** The next row to send: due, and nothing older still open for the same recipient. */
    val SELECT_NEXT = """
        SELECT p.id FROM pending_actions p
        WHERE p.state = 'pending' AND p.not_before <= ?
          AND NOT EXISTS (
            SELECT 1 FROM pending_actions q
            WHERE q.target = p.target AND q.id < p.id
              AND q.state IN ('pending', 'inflight', 'unknown')
          )
        ORDER BY p.created_at, p.id
        LIMIT 1
    """.trimIndent()

    /** The in-flight fence: one conditional update, and only one caller can win it. */
    val CLAIM = """
        UPDATE pending_actions SET state = 'inflight', attempts = attempts + 1, updated_at = ?
        WHERE id = ? AND state = 'pending'
    """.trimIndent()
}
