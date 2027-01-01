package com.builder.htmlapp.nativeui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/**
 * الإثبات اللي فا طلبه: أداة بتتنادى، بتكتب، وبتتقرا تاني من القرص — على SQLite حقيقي.
 * من غير موبايل ومن غير موديل: القايمة المتسجلة + المخزن الحقيقي.
 */
class NativeStoreEndToEndTest {

    private lateinit var conn: Connection
    private lateinit var store: NovaStoreCore

    @Before
    fun open() {
        PendingActions.clear()
        try { Class.forName("org.sqlite.JDBC") } catch (e: Throwable) { }
        conn = DriverManager.getConnection("jdbc:sqlite::memory:")
        store = NovaStoreCore(JdbcSql(conn))
        store.ensureSchema()
    }

    @After
    fun close() {
        if (this::conn.isInitialized) conn.close()
    }

    private fun tools(enabled: Boolean) =
        NativeStoreSkills.build(enabled, VerifiedWrite(store), store) { 1_700_000_000_000L }

    @Test
    fun withTheSwitchOffNoToolIsRegisteredAtAll() {
        assertEquals(0, tools(false).size)
        assertEquals(0, store.count("notes"))
    }

    @Test
    fun withTheSwitchOnSavingANoteWritesItAndReadsItBack() {
        val tool = tools(true).first { it.id == "save_note" }
        val (ok, text) = tool.execute(mapOf("text" to "اشتري لبن"))
        assertTrue(ok)
        assertTrue(text.contains("اتحفظت ملاحظة رقم 1"))
        val row = store.read("notes", 1L)!!
        assertEquals("اشتري لبن", row.text("text"))
        assertEquals(1, store.count("notes"))
    }

    @Test
    fun aTaskGoesInOpenAndComesBackClosed() {
        val list = tools(true)
        list.first { it.id == "add_task" }.execute(mapOf("title" to "ادفع الكهربا"))
        val (asked, _) = list.first { it.id == "complete_task" }.execute(mapOf("index" to "1"))
        assertTrue(!asked)
        val card = PendingActions.pending(1_700_000_000_000L).first()
        val (ok, text) = PendingActions.approve(card.id, 1_700_000_000_000L)!!
        assertTrue(ok)
        assertTrue(text.contains("اتقفلت"))
        assertEquals("1", store.read("tasks", 1L)!!.fields["done"])
    }

    @Test
    fun theReplyTextIsTheStoredValueNotWhatWasAskedFor() {
        val (ok, text) = tools(true).first { it.id == "save_note" }
            .execute(mapOf("text" to "  مسافات حوالين النص  "))
        assertTrue(ok)
        /* الأداة بتنضّف النص قبل الكتابة، والرد لازم يقول اللي اتخزن فعلًا. */
        assertEquals("مسافات حوالين النص", store.read("notes", 1L)!!.text("text"))
        assertTrue(text.contains("مسافات حوالين النص"))
        assertTrue(!text.contains("  مسافات"))
    }

    private class JdbcSql(private val conn: Connection) : NovaSql {
        override fun exec(sql: String) { conn.createStatement().use { it.execute(sql) } }

        override fun insert(table: String, values: Map<String, Any?>): Long {
            val cols = values.keys.toList()
            val sql = "INSERT INTO " + table + " (" + cols.joinToString(",") + ") VALUES (" +
                cols.joinToString(",") { "?" } + ")"
            val ps = conn.prepareStatement(sql, java.sql.Statement.RETURN_GENERATED_KEYS)
            var i = 1
            for (c in cols) bind(ps, i++, values[c])
            ps.executeUpdate()
            ps.generatedKeys.use { rs -> return if (rs.next()) rs.getLong(1) else -1L }
        }

        override fun update(table: String, id: Long, changes: Map<String, Any?>): Int {
            val cols = changes.keys.toList()
            val ps = conn.prepareStatement(
                "UPDATE " + table + " SET " + cols.joinToString(",") { it + " = ?" } + " WHERE id = ?"
            )
            var i = 1
            for (c in cols) bind(ps, i++, changes[c])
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

        private fun bind(ps: java.sql.PreparedStatement, i: Int, v: Any?) {
            when (v) {
                null -> ps.setObject(i, null)
                is Boolean -> ps.setInt(i, if (v) 1 else 0)
                is Int -> ps.setInt(i, v)
                is Long -> ps.setLong(i, v)
                is Double -> ps.setDouble(i, v)
                else -> ps.setString(i, v.toString())
            }
        }
    }
}
