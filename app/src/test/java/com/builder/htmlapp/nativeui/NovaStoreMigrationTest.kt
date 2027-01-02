package com.builder.htmlapp.nativeui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.Statement

/**
 * ترقية المخزن من ٢ لـ٥ (الناس والمناسبات ومصنع الوكلاء وذاكرتهم) على SQLite حقيقي، من قاعدة قديمة فيها بيانات.
 *
 * السبب: الترقية اللي بتعدي على قاعدة فاضية مابتقولش حاجة. اللي بيفشل على التليفون هو قاعدة
 * فيها صفوف، والعمود اللي بيتضاف لجدول موجود، والترتيب بين الـALTER والـCREATE.
 */
class NovaStoreMigrationTest {

    private lateinit var conn: Connection
    private lateinit var sql: JdbcSql
    private lateinit var core: NovaStoreCore

    @Before
    fun open() {
        try { Class.forName("org.sqlite.JDBC") } catch (e: Throwable) { }
        conn = DriverManager.getConnection("jdbc:sqlite::memory:")
        sql = JdbcSql(conn)
        core = NovaStoreCore(sql)
    }

    @After
    fun close() {
        if (this::conn.isInitialized) conn.close()
    }

    /**
     * شكل ٢ المنشور، متجمّد هنا بالنص: الترقية بتتقاس على اللي على الأجهزة فعلًا، مش على شكل
     * الحاضر (لو الشكل اتغيّر بكرة، التست ده هو اللي يقول إن قاعدة ٢ لسه بتترقّى).
     */
    private val v2 = listOf(
        StoreTable("notes", listOf("id", "ts", "text")),
        StoreTable("kb", listOf("id", "ts", "title", "body", "tags")),
        StoreTable("decisions", listOf("id", "ts", "decision", "reason", "project")),
        StoreTable("tasks", listOf("id", "title", "priority", "due", "done", "created_ts", "done_ts")),
        StoreTable("routines", listOf("id", "time_hhmm", "prompt", "last_done_day")),
        StoreTable("time_log", listOf("id", "ts", "day", "activity", "minutes")),
        StoreTable("tasbeeh", listOf("id", "day", "name", "count")),
        StoreTable("wird", listOf("id", "ts", "day", "item", "amount")),
        StoreTable("hifz", listOf("id", "ts", "day", "kind", "entry")),
        StoreTable("muhasaba", listOf("id", "day", "score", "good", "improve")),
        StoreTable("projects", listOf("id", "name", "goal", "created_ts")),
        StoreTable("project_tasks", listOf("id", "project_id", "text", "done", "done_ts")),
        StoreTable("project_log", listOf("id", "project_id", "day", "entry")),
        StoreTable("health", listOf("id", "ts", "kind", "entry")),
        StoreTable("assets", listOf("id", "name", "warranty_end", "maintenance", "note")),
        StoreTable("lab", listOf("id", "ts", "experiment", "note", "value", "unit")),
        StoreTable("cards", listOf("id", "front", "back", "deck", "due_ts", "iv")),
        StoreTable("skills", listOf("id", "name", "text", "when_to_use", "created_ts", "status"))
    )

    /** بتبني قاعدة بالشكل القديم. [withStatus] = false معناها قاعدة ١ (المهارة من غير عمود الحالة). */
    private fun buildOld(withStatus: Boolean) {
        for (t in v2) {
            val table = if (!withStatus && t.name == "skills") StoreTable(t.name, t.columns.filter { it != "status" }) else t
            sql.exec(core.ddl(table))
        }
        sql.exec("CREATE UNIQUE INDEX IF NOT EXISTS idx_projects_name ON projects(name)")
        sql.exec("CREATE UNIQUE INDEX IF NOT EXISTS idx_skills_name ON skills(name)")
    }

    /** نفس اللي [SqliteNovaStore.onUpgrade] بيعمله: كل جملة، والفشل بيتشال، وبعدها ensureSchema. */
    private fun upgradeLikeTheApp(oldVersion: Int) {
        for (statement in core.upgrades(oldVersion)) {
            try {
                sql.exec(statement)
            } catch (e: Throwable) {
                /* موجود بالفعل. */
            }
        }
        core.ensureSchema()
    }

    @Test
    fun aVersionTwoDatabaseKeepsItsRowsAndGetsThePeopleTables() {
        buildOld(withStatus = true)
        sql.insert("notes", mapOf("ts" to 5L, "text" to "اشتري لبن"))
        sql.insert("skills", mapOf("name" to "تلخيص", "text" to "لخص", "status" to "pending"))
        sql.insert("tasks", mapOf("title" to "مهمة", "done" to 0L))

        assertEquals(5, NovaStoreSchema.VERSION)
        assertEquals(emptyList<String>(), core.upgrades(2))
        upgradeLikeTheApp(2)

        assertEquals("ملاحظة قديمة اتضاعت في الترقية", 1, core.count("notes"))
        assertEquals("اشتري لبن", core.readAll("notes").first().text("text"))
        assertEquals(1, core.count("tasks"))
        assertEquals("pending", core.readAll("skills").first().text("status"))
        assertEquals("جدول الناس مش موجود", 0, core.count("people"))
        assertEquals("جدول المناسبات مش موجود", 0, core.count("occasions"))
        assertEquals("جدول الوكلاء مش موجود", 0, core.count("agents"))
        assertEquals("جدول التشغيلات مش موجود", 0, core.count("agent_runs"))
        assertEquals("جدول ذاكرة الوكلاء مش موجود", 0, core.count("agent_memory"))
    }

    @Test
    fun aPersonAndAnOccasionCanBeWrittenAfterTheUpgrade() {
        buildOld(withStatus = true)
        upgradeLikeTheApp(2)

        val write = VerifiedWrite(core)
        val p = write.insert("people", mapOf("name" to "أحمد", "relation" to "أخويا", "phone" to "", "note" to "", "created_ts" to 1L))
        assertTrue("الكتابة في people فشلت: " + p, p is WriteResult.Verified)
        val id = p.recordOrNull()!!.id
        val o = write.insert("occasions", mapOf("person_id" to id, "kind" to "عيد ميلاد", "day" to "1995-11-08", "note" to "", "created_ts" to 1L))
        assertTrue("الكتابة في occasions فشلت: " + o, o is WriteResult.Verified)
        assertEquals(id.toString(), core.readAll("occasions").first().fields["person_id"])
    }

    @Test
    fun aVersionOneDatabaseGetsTheStatusColumnWithoutLosingItsSkills() {
        buildOld(withStatus = false)
        sql.insert("skills", mapOf("name" to "تلخيص", "text" to "لخص في ٣ سطور"))

        upgradeLikeTheApp(1)

        assertEquals(1, core.count("skills"))
        val row = core.readAll("skills").first()
        assertEquals("تلخيص", row.text("name"))
        assertEquals("العمود status مش موجود بعد الترقية", true, NovaStoreSchema.hasColumn("skills", "status"))
        /* القراءة بترجع العمود (بقيمة null) — يعني الـALTER حصل فعلًا. */
        assertTrue(row.fields.containsKey("status"))
    }

    @Test
    fun runningTheUpgradeTwiceLosesNothing() {
        buildOld(withStatus = false)
        sql.insert("notes", mapOf("ts" to 1L, "text" to "قبل"))
        upgradeLikeTheApp(1)
        upgradeLikeTheApp(1)
        assertEquals(1, core.count("notes"))
        assertEquals("قبل", core.readAll("notes").first().text("text"))
    }

    @Test
    fun thePeopleNameIndexIsReallyThere() {
        buildOld(withStatus = true)
        upgradeLikeTheApp(2)
        sql.insert("people", mapOf("name" to "أحمد", "created_ts" to 1L))
        var threw = false
        try {
            sql.insert("people", mapOf("name" to "أحمد", "created_ts" to 2L))
        } catch (e: Throwable) {
            threw = true
        }
        assertTrue("اسم شخص مكرر لازم يرفضه الفهرس", threw)
        assertEquals(1, core.count("people"))
    }

    /** حارس على الترقية نفسها: مفيش جملة بتمسح. لو حد ضاف واحدة بكرة، التست ده هو اللي يوقفه. */
    @Test
    fun noUpgradeStatementDeletesAnything() {
        for (v in 0..NovaStoreSchema.VERSION) {
            for (s in core.upgrades(v)) {
                val up = s.uppercase()
                assertTrue("جملة ترقية بتمسح: " + s, !up.contains("DELETE") && !up.contains("DROP") && !up.contains("TRUNCATE"))
                assertTrue("جملة ترقية بتعيد بناء جدول: " + s, !up.contains("RENAME"))
            }
        }
    }

    private class JdbcSql(private val conn: Connection) : NovaSql {

        override fun exec(sql: String) {
            conn.createStatement().use { it.execute(sql) }
        }

        override fun insert(table: String, values: Map<String, Any?>): Long {
            val cols = values.keys.toList()
            val sql = "INSERT INTO " + table + " (" + cols.joinToString(",") + ") VALUES (" +
                cols.joinToString(",") { "?" } + ")"
            val ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)
            var i = 1
            for (v in values.values) bindOne(ps, i++, v)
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
