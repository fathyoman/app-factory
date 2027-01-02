package com.builder.htmlapp.nativeui

/**
 * شكل مخزن بيانات الواجهة الأصلية: ٢٥ جدول، بأعمدة محددة بالاسم.
 *
 * القاعدة: مفيش اسم جدول ولا اسم عمود بيوصل SQL من غير ما يعدي من هنا. أي حاجة مش في الجدول ده
 * بترجع فشل قبل ما تلمس القرص — عشان غلطة في اسم عمود تبان كفشل واضح، مش كصف ناقص.
 */
data class StoreTable(val name: String, val columns: List<String>)

object NovaStoreSchema {

    const val DB_NAME = "nova_store.db"

    /**
     * 5 = جداول مصنع الوكلاء وسجل التشغيل وذاكرة كل وكيل. الرقم بيتغيّر مع كل شكل جديد، والترقية بتتعمل في
     * [NovaStoreCore.upgrades] + [NovaStoreCore.ensureSchema] — مفيش صف بيتمسح في أي ترقية.
     */
    const val VERSION = 5

    /** عمود الصف في كل جدول. الجداول كلها بنفس الشكل عشان البوابة تبقى واحدة. */
    const val ID = "id"

    val tables: List<StoreTable> = listOf(
        StoreTable("notes", listOf(ID, "ts", "text")),
        StoreTable("kb", listOf(ID, "ts", "title", "body", "tags")),
        StoreTable("decisions", listOf(ID, "ts", "decision", "reason", "project")),
        StoreTable("tasks", listOf(ID, "title", "priority", "due", "done", "created_ts", "done_ts")),
        StoreTable("routines", listOf(ID, "time_hhmm", "prompt", "last_done_day")),
        StoreTable("time_log", listOf(ID, "ts", "day", "activity", "minutes")),
        StoreTable("tasbeeh", listOf(ID, "day", "name", "count")),
        StoreTable("wird", listOf(ID, "ts", "day", "item", "amount")),
        StoreTable("hifz", listOf(ID, "ts", "day", "kind", "entry")),
        StoreTable("muhasaba", listOf(ID, "day", "score", "good", "improve")),
        StoreTable("projects", listOf(ID, "name", "goal", "created_ts")),
        StoreTable("project_tasks", listOf(ID, "project_id", "text", "done", "done_ts")),
        StoreTable("project_log", listOf(ID, "project_id", "day", "entry")),
        StoreTable("health", listOf(ID, "ts", "kind", "entry")),
        StoreTable("assets", listOf(ID, "name", "warranty_end", "maintenance", "note")),
        StoreTable("lab", listOf(ID, "ts", "experiment", "note", "value", "unit")),
        StoreTable("cards", listOf(ID, "front", "back", "deck", "due_ts", "iv")),
        StoreTable("skills", listOf(ID, "name", "text", "when_to_use", "created_ts", "status")),
        /* الناس: الاسم والقرابة والتليفون وملاحظة. المناسبات في جدول لوحده عشان الشخص الواحد
           يبقى ليه أكتر من مناسبة (ميلاد وجواز وذكرى)، وكل واحدة ليها تاريخها. */
        StoreTable("people", listOf(ID, "name", "relation", "phone", "note", "created_ts")),
        StoreTable("occasions", listOf(ID, "person_id", "kind", "day", "note", "created_ts")),
        /* مصنع الوكلاء: تعريفات دائمة، تشغيلات قابلة للتتبع، خطوات وسجل أحداث. */
        StoreTable("agents", listOf(ID, "name", "role", "goal", "tools", "status", "created_ts", "updated_ts", "version")),
        StoreTable("agent_runs", listOf(ID, "agent_id", "request_key", "goal", "status", "created_ts", "started_ts", "finished_ts", "heartbeat_ts", "attempt", "max_steps", "result", "error", "parent_run_id")),
        StoreTable("agent_steps", listOf(ID, "run_id", "seq", "kind", "tool_id", "status", "input_summary", "output_summary", "created_ts")),
        StoreTable("agent_events", listOf(ID, "run_id", "ts", "level", "code", "message")),
        StoreTable("agent_memory", listOf(ID, "agent_id", "memory_key", "memory_value", "source_run_id", "created_ts", "updated_ts"))
    )

    /**
     * مفاتيح الصفحة اللي الأدوات دي بتملكها. التصدير بيطلّع كل localStorage (مفيش مفتاح يضيع)،
     * والقايمة دي بتقول للاستيراد إيه اللي يتحوّل لمخزن أصلي وإيه اللي إعدادات تفضل زي ما هي.
     */
    val pageDataKeys: List<String> = listOf(
        "aiNotes", "aiKb", "aiDec", "aiTasks", "aiRoutines", "aiTime",
        "aiTasbeeh", "aiWird", "aiHifz", "aiMuh", "aiProjects", "aiHealth",
        "aiAssets", "aiLab", "aiCards", "aiCustomSkills", "aiPacks", "aiReminders"
    )

    /** الأعمدة الرقمية: بتتخزن NUMERIC عشان الترتيب والمقارنة يبقوا صح في SQL. */
    val numericColumns: Set<String> = setOf(
        "ts", "created_ts", "done_ts", "due_ts", "project_id", "person_id", "count", "minutes", "value", "score", "done", "priority", "iv",
        "agent_id", "run_id", "seq", "attempt", "max_steps", "parent_run_id", "version", "source_run_id"
    )

    fun table(name: String): StoreTable? = tables.firstOrNull { it.name == name }

    fun hasColumn(table: String, column: String): Boolean =
        table(table)?.columns?.contains(column) == true
}
