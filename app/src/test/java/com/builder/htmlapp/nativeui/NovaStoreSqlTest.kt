package com.builder.htmlapp.nativeui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.Statement

/**
 * الـSQL نفسه، على محرك SQLite حقيقي (sqlite-jdbc) — مش على محاكاة.
 *
 * ليه ده مهم: الجيل القديم كان بيكدب في الحفظ، والفشل كان في الـSQL والقراءة، مش في المنطق.
 * التستات التانية بتقيس قرار النجاح؛ ده بيقيس إن القراءة بعد الكتابة بترجع نفس الصف فعلًا.
 */
class NovaStoreSqlTest {

    private lateinit var conn: Connection
    private lateinit var store: NovaStoreCore
    private lateinit var write: VerifiedWrite

    @Before
    fun open() {
        /* التسجيل الصريح: الخدمة على الـclasspath في الـCI، والتحميل المباشر بيمنع أي لبس. */
        try { Class.forName("org.sqlite.JDBC") } catch (e: Throwable) { }
        conn = DriverManager.getConnection("jdbc:sqlite::memory:")
        store = NovaStoreCore(JdbcNovaSql(conn))
        store.ensureSchema()
        write = VerifiedWrite(store)
    }

    @After
    fun close() {
        if (this::conn.isInitialized) conn.close()
    }

    @Test
    fun theSchemaCreatesEveryTable() {
        for (t in NovaStoreSchema.tables) {
            assertEquals("الجدول " + t.name + " مش موجود", 0, store.count(t.name))
        }
    }

    @Test
    fun anInsertIsReadBackWithTheSameValues() {
        val r = write.insert("notes", mapOf("ts" to 5L, "text" to "اشتري لبن"))
        assertTrue(r is WriteResult.Verified)
        val rec = r.recordOrNull()!!
        assertEquals(1L, rec.id)
        assertEquals("اشتري لبن", rec.text("text"))
        assertEquals(1, store.count("notes"))
    }

    @Test
    fun anUpdateReturnsAChangedRowAndTheNewValueIsOnDisk() {
        val id = write.insert("tasks", mapOf("title" to "مهمة", "done" to 0L)).recordOrNull()!!.id
        val r = write.update("tasks", id, mapOf("done" to 1L))
        assertTrue(r is WriteResult.Verified)
        assertEquals("1", store.read("tasks", id)!!.fields["done"])
    }

    @Test
    fun updatingARowThatDoesNotExistIsAFailure() {
        val r = write.update("tasks", 999L, mapOf("done" to 1L))
        assertTrue(r is WriteResult.Failed)
        assertEquals(VerifiedWrite.NOTHING_UPDATED, (r as WriteResult.Failed).code)
    }

    @Test
    fun aUniqueIndexRefusesASecondProjectWithTheSameName() {
        assertTrue(write.insert("projects", mapOf("name" to "نوفا", "goal" to "")).ok)
        val dup = write.insert("projects", mapOf("name" to "نوفا", "goal" to ""))
        assertTrue("اسم مشروع مكرر لازم يفشل", dup is WriteResult.Failed)
    }

    @Test
    fun arabicAndQuotesSurviveTheRoundTrip() {
        val text = "سطر \"مقتبس\" و'علامة' وسطر جديد\nوتاني"
        val id = write.insert("notes", mapOf("text" to text)).recordOrNull()!!.id
        assertEquals(text, store.read("notes", id)!!.text("text"))
    }

    @Test
    fun aNullColumnStaysNullOnDisk() {
        val id = write.insert("kb", mapOf("title" to "عنوان", "tags" to null)).recordOrNull()!!.id
        assertEquals(null, store.read("kb", id)!!.fields["tags"])
    }

    @Test
    fun numbersSortAndCompareAsNumbersNotAsText() {
        write.insert("time_log", mapOf("day" to "2027-01-01", "activity" to "قراية", "minutes" to 5L))
        write.insert("time_log", mapOf("day" to "2027-01-01", "activity" to "قراية", "minutes" to 40L))
        val rows = store.readAll("time_log")
        assertEquals(2, rows.size)
        assertEquals(5L, rows[0].number("minutes"))
        assertEquals(40L, rows[1].number("minutes"))
    }

    @Test
    fun readAllReturnsRowsInInsertionOrder() {
        for (i in 1..3) write.insert("notes", mapOf("text" to ("ملاحظة " + i)))
        assertEquals(listOf("ملاحظة 1", "ملاحظة 2", "ملاحظة 3"), store.readAll("notes").map { it.text("text") })
    }

    @Test
    fun anUnknownTableNeverReachesSql() {
        assertEquals(-1L, store.insert("nope", mapOf("x" to 1)))
        assertEquals(0, store.count("nope"))
        assertEquals(null, store.read("nope", 1L))
    }

    /** نفس الترجمة الحرفية اللي على الموبايل، بس على java.sql. */
    private class JdbcNovaSql(private val conn: Connection) : NovaSql {

        override fun exec(sql: String) {
            conn.createStatement().use { it.execute(sql) }
        }

        override fun insert(table: String, values: Map<String, Any?>): Long {
            val cols = values.keys.toList()
            val sql = "INSERT INTO " + table + " (" + cols.joinToString(",") + ") VALUES (" +
                cols.joinToString(",") { "?" } + ")"
            val ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)
            bind(ps, values)
            ps.executeUpdate()
            ps.generatedKeys.use { rs -> return if (rs.next()) rs.getLong(1) else -1L }
        }

        override fun update(table: String, id: Long, changes: Map<String, Any?>): Int {
            val cols = changes.keys.toList()
            val sql = "UPDATE " + table + " SET " + cols.joinToString(",") { it + " = ?" } + " WHERE id = ?"
            val ps = conn.prepareStatement(sql)
            var i = 1
            for (c in cols) bindOne(ps, i++, changes[c])
            ps.setLong(i, id)
            return ps.use { it.executeUpdate() }
        }

        override fun rows(sql: String, args: List<String>): List<Map<String, String?>> {
            val ps = conn.prepareStatement(sql)
            args.forEachIndexed { i, a -> ps.setString(i + 1, a) }
            return ps.use { st ->
                st.executeQuery().use { rs ->
                    val md = rs.metaData
                    val out = ArrayList<Map<String, String?>>()
                    while (rs.next()) {
                        val m = LinkedHashMap<String, String?>()
                        for (i in 1..md.columnCount) m[md.getColumnLabel(i)] = canon(rs.getObject(i))
                        out.add(m)
                    }
                    out
                }
            }
        }

        private fun bind(ps: PreparedStatement, values: Map<String, Any?>) {
            var i = 1
            for (v in values.values) bindOne(ps, i++, v)
        }

        private fun bindOne(ps: PreparedStatement, i: Int, v: Any?) {
            when (v) {
                null -> ps.setObject(i, null)
                is Boolean -> ps.setInt(i, if (v) 1 else 0)
                is Int -> ps.setInt(i, v)
                is Long -> ps.setLong(i, v)
                is Double -> ps.setDouble(i, v)
                is Float -> ps.setDouble(i, v.toDouble())
                else -> ps.setString(i, v.toString())
            }
        }
    }
}
