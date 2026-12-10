package com.builder.htmlapp.outbox

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/**
 * Runs the real outbox SQL against a real SQLite file: the schema, the FIFO-per-recipient pick, the
 * in-flight fence and the recovery of a row left behind by a dead process.
 */
class OutboxSqlTest {

    private lateinit var c: Connection

    @Before fun open() {
        c = DriverManager.getConnection("jdbc:sqlite::memory:")
        c.createStatement().use { st -> OutboxSql.CREATE.forEach { st.execute(it) } }
    }

    @After fun close() {
        c.close()
    }

    private fun enqueue(kind: String, target: String, payload: String, risk: String, now: Long): Long {
        c.prepareStatement(
            "INSERT INTO pending_actions(kind, target, payload, risk, state, attempts, not_before, last_error, created_at, updated_at)" +
                " VALUES(?,?,?,?,'pending',0,0,'',?,?)"
        ).use { st ->
            st.setString(1, kind); st.setString(2, target); st.setString(3, payload)
            st.setString(4, risk); st.setLong(5, now); st.setLong(6, now)
            st.executeUpdate()
        }
        c.createStatement().use { st ->
            st.executeQuery("SELECT MAX(id) FROM pending_actions").use { r -> r.next(); return r.getLong(1) }
        }
    }

    private fun claim(id: Long, now: Long): Int =
        c.prepareStatement(OutboxSql.CLAIM).use { st ->
            st.setLong(1, now); st.setLong(2, id); st.executeUpdate()
        }

    private fun next(now: Long): Long? =
        c.prepareStatement(OutboxSql.SELECT_NEXT).use { st ->
            st.setLong(1, now)
            st.executeQuery().use { r -> if (r.next()) r.getLong(1) else null }
        }

    private fun state(id: Long): String =
        c.createStatement().use { st ->
            st.executeQuery("SELECT state FROM pending_actions WHERE id = $id").use { r -> r.next(); r.getString(1) }
        }

    @Test fun schemaHasEveryColumnTheSpecNames() {
        val cols = LinkedHashMap<String, String>()
        c.createStatement().use { st ->
            st.executeQuery("PRAGMA table_info(pending_actions)").use { r ->
                while (r.next()) cols[r.getString("name")] = r.getString("type")
            }
        }
        listOf(
            "id", "kind", "target", "payload", "risk", "state",
            "attempts", "not_before", "last_error", "created_at", "updated_at"
        ).forEach { assertTrue("missing column $it", cols.containsKey(it)) }
    }

    @Test fun takesTheOldestDueRowFirst() {
        val a = enqueue("sms", "111", "one", "SEND", 100)
        val b = enqueue("sms", "222", "two", "SEND", 200)
        assertEquals(a, next(1_000))
        claim(a, 1_000)
        assertEquals(b, next(1_000))
    }

    @Test fun keepsOrderPerRecipient() {
        val first = enqueue("sms", "111", "one", "SEND", 100)
        val second = enqueue("sms", "111", "two", "SEND", 200)
        val other = enqueue("sms", "222", "three", "SEND", 300)
        // الأول لسه مستني: التاني لنفس الرقم مايسبقوش.
        claim(first, 1_000)
        assertEquals(other, next(1_000))
        c.createStatement().use { it.executeUpdate("UPDATE pending_actions SET state='done' WHERE id=$first") }
        assertEquals(second, next(1_000))
    }

    @Test fun notBeforeHoldsARowBack() {
        val id = enqueue("sms", "111", "later", "SEND", 100)
        c.createStatement().use { it.executeUpdate("UPDATE pending_actions SET not_before=5000 WHERE id=$id") }
        assertNull(next(4_999))
        assertEquals(id, next(5_000))
    }

    @Test fun fenceLetsOnlyOneClaimWin() {
        val id = enqueue("wa", "2012345", "hi", "SEND", 100)
        assertEquals(1, claim(id, 1_000))
        assertEquals(0, claim(id, 1_001))
        assertEquals("inflight", state(id))
        // المحاولة اتعدت مرة واحدة بس.
        c.createStatement().use { st ->
            st.executeQuery("SELECT attempts FROM pending_actions WHERE id=$id").use { r -> r.next(); assertEquals(1, r.getInt(1)) }
        }
    }

    @Test fun staleInflightBecomesUnknownAndIsNotPickedUp() {
        val id = enqueue("email", "a@b.c", "{}", "SEND", 100)
        claim(id, 200)
        // نفس قاعدة Outbox.recover: الصف اللي فات عليه أكتر من دقيقة بيتحول لـ unknown.
        val createdAt = 100L
        val now = 100L + OutboxPolicy.INFLIGHT_UNKNOWN_AFTER_MS
        assertTrue(OutboxPolicy.isStaleInflight(createdAt, now))
        c.createStatement().use {
            it.executeUpdate("UPDATE pending_actions SET state='unknown', last_error='${OutboxSql.UNKNOWN_ERROR}' WHERE id=$id")
        }
        assertEquals("unknown", state(id))
        // ومش بيتبعت تاني لوحده: claimNext بياخد pending بس.
        assertNull(next(now))
    }

    @Test fun retryComesBackAfterBackoff() {
        val id = enqueue("sms", "111", "retry me", "SEND", 100)
        claim(id, 200)
        val notBefore = OutboxPolicy.nextAttemptAt(200, 1)
        c.createStatement().use {
            it.executeUpdate("UPDATE pending_actions SET state='pending', not_before=$notBefore, last_error='x' WHERE id=$id")
        }
        assertNull(next(notBefore - 1))
        assertEquals(id, next(notBefore))
    }

    @Test fun failedRowIsNotDueAnyMore() {
        val id = enqueue("sms", "111", "dead", "SEND", 100)
        c.createStatement().use { it.executeUpdate("UPDATE pending_actions SET state='failed', last_error='no app' WHERE id=$id") }
        assertNull(next(10_000))
        assertEquals("failed", state(id))
    }
}
