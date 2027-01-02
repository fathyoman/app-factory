package com.builder.htmlapp.nativeui

/**
 * المخزن نفسه: الـDDL والاستعلامات، فوق [NovaSql].
 *
 * مافيهوش أندرويد ولا قرارات نجاح — القرار في [VerifiedWrite]. الفصل ده هو اللي بيسمح
 * باختبار الـSQL على SQLite حقيقي من غير موبايل.
 */
class NovaStoreCore(private val sql: NovaSql) : NovaStore {

    /** بتبني الجداول والفهارس. بتتنادى مرة عند فتح القاعدة (أو أول استخدام في التست). */
    fun ensureSchema() {
        for (t in NovaStoreSchema.tables) sql.exec(ddl(t))
        for (i in indexes()) sql.exec(i)
    }

    fun ddl(t: StoreTable): String {
        val cols = t.columns.joinToString(", ") { c ->
            when {
                c == NovaStoreSchema.ID -> "id INTEGER PRIMARY KEY AUTOINCREMENT"
                NovaStoreSchema.numericColumns.contains(c) -> c + " NUMERIC"
                else -> c + " TEXT"
            }
        }
        return "CREATE TABLE IF NOT EXISTS " + t.name + " (" + cols + ")"
    }

    fun indexes(): List<String> = listOf(
        "CREATE INDEX IF NOT EXISTS idx_tasks_done ON tasks(done)",
        "CREATE INDEX IF NOT EXISTS idx_time_log_day ON time_log(day)",
        "CREATE INDEX IF NOT EXISTS idx_wird_day ON wird(day)",
        "CREATE INDEX IF NOT EXISTS idx_cards_due ON cards(due_ts)",
        "CREATE INDEX IF NOT EXISTS idx_project_tasks_pid ON project_tasks(project_id)",
        "CREATE INDEX IF NOT EXISTS idx_health_kind ON health(kind)",
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_projects_name ON projects(name)",
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_skills_name ON skills(name)",
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_muhasaba_day ON muhasaba(day)",
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_tasbeeh_day_name ON tasbeeh(day, name)",
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_people_name ON people(name)",
        "CREATE INDEX IF NOT EXISTS idx_occasions_person ON occasions(person_id)",
        "CREATE INDEX IF NOT EXISTS idx_occasions_day ON occasions(day)",
        "CREATE INDEX IF NOT EXISTS idx_agent_runs_agent ON agent_runs(agent_id, id)",
        "CREATE INDEX IF NOT EXISTS idx_agent_runs_status ON agent_runs(status, id)",
        "CREATE INDEX IF NOT EXISTS idx_agent_steps_run ON agent_steps(run_id, seq)",
        "CREATE INDEX IF NOT EXISTS idx_agent_events_run ON agent_events(run_id, id)",
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_agent_runs_request ON agent_runs(agent_id, request_key)",
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_agent_memory_key ON agent_memory(agent_id, memory_key)",
        "CREATE INDEX IF NOT EXISTS idx_agent_memory_agent ON agent_memory(agent_id, id)"
    )

    /**
     * الجمل اللي بتحوّل قاعدة قديمة للشكل الحالي، بالترتيب. بتتنفّذ قبل [ensureSchema].
     *
     * قاعدة صارمة: مفيش جملة هنا بتمسح صف أو بتعيد بناء جدول فيه بيانات. الجداول الجديدة
     * بتتعمل بـ`CREATE TABLE IF NOT EXISTS` جوه [ensureSchema]، فاللي محتاج ALTER بس هو
     * العمود اللي اتضاف على جدول موجود.
     */
    fun upgrades(oldVersion: Int): List<String> {
        val out = ArrayList<String>()
        /* 1 -> 2: عمود حالة المهارة. الجدول موجود، فالعمود بيتضاف بـALTER. */
        if (oldVersion < 2) out.add("ALTER TABLE skills ADD COLUMN status TEXT")
        return out
    }

    override fun insert(table: String, values: Map<String, Any?>): Long {
        if (NovaStoreSchema.table(table) == null) return -1L
        return sql.insert(table, values)
    }

    override fun update(table: String, id: Long, changes: Map<String, Any?>): Int {
        if (NovaStoreSchema.table(table) == null) return 0
        return sql.update(table, id, changes)
    }

    override fun read(table: String, id: Long): StoreRecord? {
        if (NovaStoreSchema.table(table) == null) return null
        return sql.rows("SELECT * FROM " + table + " WHERE id = ? LIMIT 1", listOf(id.toString()))
            .firstOrNull()?.let { row(table, it) }
    }

    override fun readAll(table: String): List<StoreRecord> {
        if (NovaStoreSchema.table(table) == null) return emptyList()
        return sql.rows("SELECT * FROM " + table + " ORDER BY id", emptyList()).map { row(table, it) }
    }

    override fun count(table: String): Int {
        if (NovaStoreSchema.table(table) == null) return 0
        return sql.rows("SELECT COUNT(*) AS n FROM " + table, emptyList())
            .firstOrNull()?.get("n")?.toIntOrNull() ?: 0
    }

    private fun row(table: String, m: Map<String, String?>): StoreRecord {
        val id = m[NovaStoreSchema.ID]?.toLongOrNull() ?: -1L
        return StoreRecord(table, id, m)
    }
}
