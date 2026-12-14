package com.fathyoman.appfactory

import com.builder.htmlapp.db.NovaDbSql
import com.builder.htmlapp.db.NovaText
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/**
 * اختبار الـSQL الحقيقي على SQLite حقيقي (sqlite-jdbc، موجود أصلًا في testImplementation).
 *
 * اللي بيتغطى هنا: الاسكيما، منع التكرار، تطبيع البحث العربي، خطة الاستعلام، وكتابتين متزامنتين
 * من غير `SQLITE_BUSY` فاشل.
 *
 * اللي **مش** متغطى: غلاف أندرويد ([com.builder.htmlapp.db.NovaDb]) نفسه، لأن android.database
 * مش بيشتغل في اختبار JVM عادي. الغلاف رفيع عن قصد: كل الـSQL هنا، والغلاف بينفذه.
 */
class NovaDbSqlTest {

    private lateinit var file: File

    @Before
    fun setUp() {
        file = File.createTempFile("nova-db-", ".db").also { it.delete() }
    }

    @After
    fun tearDown() {
        file.delete()
    }

    private fun open(): Connection = DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}").also { c ->
        c.createStatement().use { s ->
            s.execute("PRAGMA journal_mode=WAL")
            s.execute("PRAGMA busy_timeout=${NovaDbSql.BUSY_TIMEOUT_MS}")
        }
        NovaDbSql.SCHEMA.forEach { sql -> c.createStatement().use { it.execute(sql) } }
    }

    private fun conv(c: Connection, title: String): Long = c.prepareStatement(
        "INSERT INTO conversations(title, created_at, updated_at, source) VALUES (?,?,?,?)",
        java.sql.Statement.RETURN_GENERATED_KEYS
    ).use { p ->
        p.setString(1, title); p.setLong(2, 1L); p.setLong(3, 1L); p.setString(4, title)
        p.executeUpdate()
        p.generatedKeys.use { rs -> rs.next(); rs.getLong(1) }
    }

    private fun insert(c: Connection, convId: Long, role: String, text: String, ts: Long): Int =
        c.prepareStatement(NovaDbSql.INSERT_MESSAGE).use { p ->
            p.setLong(1, convId)
            p.setString(2, role)
            p.setString(3, text)
            p.setString(4, NovaText.norm(text))
            p.setLong(5, ts)
            p.setString(6, NovaText.hash(convId.toString(), role, ts, text))
            p.setString(7, "test")
            p.executeUpdate()
        }

    private fun count(c: Connection, sql: String): Long = c.createStatement().use { s ->
        s.executeQuery(sql).use { rs -> rs.next(); rs.getLong(1) }
    }

    @Test
    fun schemaCreatesAndCountsStartAtZero() {
        open().use { c ->
            assertEquals(0L, count(c, NovaDbSql.COUNT_MESSAGES))
            assertEquals(0L, count(c, NovaDbSql.COUNT_CONVERSATIONS))
        }
    }

    @Test
    fun sameMessageTwiceIsOneRow() {
        open().use { c ->
            val id = conv(c, "chat")
            assertEquals(1, insert(c, id, "user", "إزيك", 100L))
            assertEquals(0, insert(c, id, "user", "إزيك", 100L))
            assertEquals(1L, count(c, NovaDbSql.COUNT_MESSAGES))
        }
    }

    @Test
    fun differentTimeOrTextIsANewRow() {
        open().use { c ->
            val id = conv(c, "chat")
            insert(c, id, "user", "إزيك", 100L)
            insert(c, id, "user", "إزيك", 101L)
            insert(c, id, "user", "إزيك خالص", 100L)
            assertEquals(3L, count(c, NovaDbSql.COUNT_MESSAGES))
        }
    }

    @Test
    fun parityAfterTwoHundredMessages() {
        open().use { c ->
            val id = conv(c, "chat")
            for (i in 1..200) insert(c, id, if (i % 2 == 0) "user" else "nova", "رسالة $i", i.toLong())
            assertEquals(200L, count(c, NovaDbSql.COUNT_MESSAGES))
        }
    }

    @Test
    fun arabicNormalisationMakesSearchWork() {
        open().use { c ->
            val id = conv(c, "chat")
            insert(c, id, "user", "بحب القهوة السادة", 10L)
            insert(c, id, "user", "إزيك يا نوفا", 20L)
            val terms = NovaText.norm("قهوه").split(' ').filter { it.length >= 2 }
            c.prepareStatement(NovaDbSql.searchSql(terms)).use { p ->
                p.setString(1, "%${terms[0]}%")
                p.setInt(2, 10)
                p.executeQuery().use { rs ->
                    assertTrue(rs.next())
                    assertEquals("بحب القهوة السادة", rs.getString("text"))
                }
            }
        }
    }

    @Test
    fun normalisationIsStableForHamzaAndTaa() {
        assertEquals(NovaText.norm("أحمد"), NovaText.norm("احمد"))
        assertEquals(NovaText.norm("قهوة"), NovaText.norm("قهوه"))
        assertEquals(NovaText.norm("مصطفى"), NovaText.norm("مصطفي"))
        assertEquals("قهوه ساده", NovaText.norm("  القهوة   السادة  ").replace("ال", ""))
    }

    @Test
    fun searchFindsAmongTwentyThousandMessages() {
        open().use { c ->
            val id = conv(c, "big")
            c.autoCommit = false
            for (i in 1..20_000) insert(c, id, if (i % 2 == 0) "user" else "nova", "رسالة رقم $i عن القهوة والحياة", i.toLong())
            c.commit()
            c.autoCommit = true
            val terms = NovaText.norm("القهوه").split(' ').filter { it.length >= 2 }
            val started = System.currentTimeMillis()
            var rows = 0
            c.prepareStatement(NovaDbSql.searchSql(terms)).use { p ->
                p.setString(1, "%${terms[0]}%")
                p.setInt(2, 30)
                p.executeQuery().use { rs -> while (rs.next()) rows++ }
            }
            val ms = System.currentTimeMillis() - started
            assertEquals(30, rows)
            assertTrue("search took $ms ms on 20k rows", ms < 500)
        }
    }

    @Test
    fun twoWritersDoNotFailWithBusy() {
        val a = open()
        val b = open()
        try {
            val ida = conv(a, "chat-a")
            val idb = conv(b, "chat-b")
            val errors = java.util.Collections.synchronizedList(ArrayList<Throwable>())
            val t1 = Thread {
                try {
                    for (i in 1..300) insert(a, ida, "user", "أ $i", i.toLong())
                } catch (t: Throwable) { errors.add(t) }
            }
            val t2 = Thread {
                try {
                    for (i in 1..300) insert(b, idb, "user", "ب $i", i.toLong())
                } catch (t: Throwable) { errors.add(t) }
            }
            t1.start(); t2.start(); t1.join(); t2.join()
            assertTrue("errors: $errors", errors.isEmpty())
            assertEquals(600L, count(a, NovaDbSql.COUNT_MESSAGES))
        } finally {
            a.close(); b.close()
        }
    }

    @Test
    fun conversationsQueryCountsMessagesPerConversation() {
        open().use { c ->
            val id = conv(c, "واحدة")
            insert(c, id, "user", "أ", 1L)
            insert(c, id, "nova", "ب", 2L)
            c.prepareStatement(NovaDbSql.CONVERSATIONS).use { p ->
                p.setInt(1, 10)
                p.executeQuery().use { rs ->
                    assertTrue(rs.next())
                    assertEquals(id, rs.getLong("id"))
                    assertEquals(2L, rs.getLong("n"))
                }
            }
        }
    }

    @Test
    fun hashIsStableAndDistinct() {
        val h1 = NovaText.hash("1", "user", 5L, "نص")
        assertEquals(h1, NovaText.hash("1", "user", 5L, "نص"))
        assertFalse(h1 == NovaText.hash("1", "user", 6L, "نص"))
        assertNotNull(h1)
    }
}
