package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.ToolSkill

/**
 * أدوات المخزن اللي الموديل بيطلبها: ملاحظات، مهام، روتين، مكتبة، قرارات، مشاريع.
 *
 * قاعدتين مش بينفكوا:
 * ١) مفيش أداة بترد بنجاح غير لما [VerifiedWrite] ترجّع الصف المقروء من القرص — والرسالة بتتبني من الصف ده.
 * ٢) المفتاح `store` مقفول افتراضيًا، ولما يبقى مقفول القايمة دي فاضية خالص: مفيش أداة بتتسجل.
 */
object NativeStoreSkills {

    const val ARG_TEXT = "text"
    const val ARG_TITLE = "title"
    const val ARG_PRIORITY = "priority"
    const val ARG_DUE = "due"
    const val ARG_INDEX = "index"
    const val ARG_TIME = "time"
    const val ARG_PROMPT = "prompt"
    const val ARG_LIMIT = "limit"
    const val ARG_QUERY = "query"
    const val ARG_TAGS = "tags"
    const val ARG_DECISION = "decision"
    const val ARG_REASON = "reason"
    const val ARG_PROJECT = "project"
    const val ARG_NAME = "name"
    const val ARG_GOAL = "goal"
    const val ARG_TASK = "task"
    const val ARG_DONE_INDEX = "done_index"
    const val ARG_ENTRY = "entry"

    /** فوق الطول ده المقطع بيتقص في نتايج البحث. */
    const val EXCERPT = 120

    /** وقت التنفيذ بيتاخد من بره عشان التست يبقى حتمي. */
    fun build(enabled: Boolean, write: VerifiedWrite, store: NovaStore, now: () -> Long): List<ToolSkill> {
        if (!enabled) return emptyList()
        return listOf(
            saveNote(write, now),
            listNotes(store),
            addTask(write, now),
            listTasks(store),
            completeTask(write, store, now),
            addRoutine(write),
            listRoutines(store),
            kbAdd(write, now),
            kbSearch(store),
            decisionAdd(write, now),
            decisionSearch(store),
            projectNew(write, store, now),
            projectTask(write, store, now),
            projectStatus(store),
            projectLog(write, store, now)
        )
    }

    /** أسماء الأدوات بس — للتست اللي بيحرس الباب. */
    fun ids(enabled: Boolean, write: VerifiedWrite, store: NovaStore): List<String> =
        build(enabled, write, store) { 0L }.map { it.id }

    // ---------- ملاحظات ----------

    private fun saveNote(write: VerifiedWrite, now: () -> Long) = tool(
        "save_note",
        "احفظ ملاحظة نصية للمستخدم. الوسيط " + ARG_TEXT + ".",
        mapOf(ARG_TEXT to "نص الملاحظة")
    ) { args ->
        val text = (args[ARG_TEXT] ?: "").trim()
        if (text.isEmpty()) return@tool false to "مفيش نص أحفظه."
        reply(write.insert("notes", mapOf("ts" to now(), "text" to text))) {
            "اتحفظت ملاحظة رقم " + it.id + ": " + it.text("text")
        }
    }

    private fun listNotes(store: NovaStore) = tool(
        "list_notes",
        "آخر الملاحظات المحفوظة، الأحدث الأول. الوسيط " + ARG_LIMIT + " اختياري.",
        emptyMap()
    ) { args ->
        val limit = (args[ARG_LIMIT]?.toIntOrNull() ?: 10).coerceIn(1, 50)
        val notes = store.readAll("notes").takeLast(limit).reversed()
        if (notes.isEmpty()) return@tool true to "مفيش ملاحظات محفوظة."
        true to notes.mapIndexed { i, n -> (i + 1).toString() + ". " + n.text("text") }.joinToString("\n")
    }

    // ---------- مهام ----------

    private fun addTask(write: VerifiedWrite, now: () -> Long) = tool(
        "add_task",
        "أضف مهمة. الوسايط: " + ARG_TITLE + " (مطلوب)، " + ARG_PRIORITY + " من ١ لـ٣، " + ARG_DUE + " تاريخ اختياري.",
        mapOf(ARG_TITLE to "عنوان المهمة")
    ) { args ->
        val title = (args[ARG_TITLE] ?: "").trim()
        if (title.isEmpty()) return@tool false to "مفيش عنوان للمهمة."
        val p = (args[ARG_PRIORITY]?.toIntOrNull() ?: 2).coerceIn(1, 3)
        val r = write.insert(
            "tasks",
            mapOf(
                "title" to title,
                "priority" to p.toLong(),
                "due" to (args[ARG_DUE] ?: ""),
                "done" to 0L,
                "created_ts" to now(),
                "done_ts" to 0L
            )
        )
        reply(r) { "اتضافت مهمة رقم " + it.id + ": " + it.text("title") }
    }

    private fun listTasks(store: NovaStore) = tool(
        "list_tasks",
        "المهام المفتوحة، بالأولوية. مفيش وسايط.",
        emptyMap()
    ) { _ ->
        val open = openTasks(store)
        if (open.isEmpty()) return@tool true to "مفيش مهام مفتوحة."
        true to open.mapIndexed { i, t ->
            (i + 1).toString() + ". [" + priorityLabel(t.number("priority").toInt()) + "] " + t.text("title") +
                (if (t.text("due").isEmpty()) "" else " (لحد " + t.text("due") + ")")
        }.joinToString("\n")
    }

    private fun completeTask(write: VerifiedWrite, store: NovaStore, now: () -> Long) = tool(
        "complete_task",
        "اقفل مهمة من قايمة list_tasks. الوسيط " + ARG_INDEX + " هو رقمها في القايمة.",
        mapOf(ARG_INDEX to "رقم المهمة")
    ) { args ->
        val open = openTasks(store)
        val i = (args[ARG_INDEX]?.toIntOrNull() ?: 0) - 1
        if (i < 0 || i >= open.size) return@tool false to "رقم غير صحيح: مفيش مهمة بالرقم ده في القايمة."
        val target = open[i]
        reply(write.update("tasks", target.id, mapOf("done" to 1L, "done_ts" to now()))) {
            "اتقفلت مهمة رقم " + it.id + ": " + it.text("title")
        }
    }

    // ---------- روتين ----------

    private fun addRoutine(write: VerifiedWrite) = tool(
        "add_routine",
        "أضف روتين يومي بوقت HH:MM ونص يتنفّذ. الوسايط: " + ARG_TIME + " و" + ARG_PROMPT + ".",
        mapOf(ARG_TIME to "الوقت HH:MM")
    ) { args ->
        val time = (args[ARG_TIME] ?: "").trim()
        if (!Regex("^\\d{1,2}:\\d{2}$").matches(time)) return@tool false to "الوقت لازم يكون بصيغة HH:MM."
        val r = write.insert(
            "routines",
            mapOf("time_hhmm" to time, "prompt" to (args[ARG_PROMPT] ?: ""), "last_done_day" to "")
        )
        reply(r) { "اتضاف روتين الساعة " + it.text("time_hhmm") + " (رقم " + it.id + ")" }
    }

    private fun listRoutines(store: NovaStore) = tool(
        "list_routines",
        "الروتين اليومي المحفوظ. مفيش وسايط.",
        emptyMap()
    ) { _ ->
        val rs = store.readAll("routines")
        if (rs.isEmpty()) return@tool true to "مفيش روتين محفوظ."
        true to rs.mapIndexed { i, r ->
            (i + 1).toString() + ". " + r.text("time_hhmm") + " : " + r.text("prompt")
        }.joinToString("\n")
    }

    // ---------- مكتبة ----------

    private fun kbAdd(write: VerifiedWrite, now: () -> Long) = tool(
        "kb_add",
        "احفظ معلومة في المكتبة. الوسايط: " + ARG_TITLE + " (مطلوب)، " + ARG_TEXT + "، " + ARG_TAGS + " اختياري.",
        mapOf(ARG_TITLE to "عنوان")
    ) { args ->
        val r = write.insert(
            "kb",
            mapOf(
                "ts" to now(),
                "title" to (args[ARG_TITLE] ?: "").trim(),
                "body" to (args[ARG_TEXT] ?: ""),
                "tags" to (args[ARG_TAGS] ?: "")
            )
        )
        reply(r) { "اتحفظت في المكتبة رقم " + it.id + ": " + it.text("title") }
    }

    private fun kbSearch(store: NovaStore) = tool(
        "kb_search",
        "دوّر في المكتبة. الوسيط " + ARG_QUERY + ". بيرجّع «مفيش» لو مالقاش، مش تخمين.",
        mapOf(ARG_QUERY to "كلام البحث")
    ) { args ->
        val q = args[ARG_QUERY].orEmpty()
        val hits = search(store.readAll("kb"), q, listOf("title", "body", "tags"), 5)
        if (hits.isEmpty()) return@tool true to "مفيش في المكتبة حاجة عن «" + q + "»."
        true to hits.mapIndexed { i, r ->
            (i + 1).toString() + ". " + r.text("title") + " — " + excerpt(r.text("body"))
        }.joinToString("\n")
    }

    // ---------- قرارات ----------

    private fun decisionAdd(write: VerifiedWrite, now: () -> Long) = tool(
        "decision_add",
        "سجّل قرار وسببه. الوسايط: " + ARG_DECISION + " (مطلوب)، " + ARG_REASON + "، " + ARG_PROJECT + ".",
        mapOf(ARG_DECISION to "القرار")
    ) { args ->
        val r = write.insert(
            "decisions",
            mapOf(
                "ts" to now(),
                "decision" to (args[ARG_DECISION] ?: "").trim(),
                "reason" to (args[ARG_REASON] ?: ""),
                "project" to (args[ARG_PROJECT] ?: "")
            )
        )
        reply(r) { "اتسجل قرار رقم " + it.id + ": " + it.text("decision") }
    }

    private fun decisionSearch(store: NovaStore) = tool(
        "decision_search",
        "دوّر في القرارات. الوسيط " + ARG_QUERY + ".",
        mapOf(ARG_QUERY to "كلام البحث")
    ) { args ->
        val q = args[ARG_QUERY].orEmpty()
        val hits = search(store.readAll("decisions"), q, listOf("decision", "reason", "project"), 5)
        if (hits.isEmpty()) return@tool true to "مفيش قرار مسجل عن «" + q + "»."
        true to hits.mapIndexed { i, r ->
            (i + 1).toString() + ". " + r.text("decision") +
                (if (r.text("reason").isEmpty()) "" else " — السبب: " + excerpt(r.text("reason")))
        }.joinToString("\n")
    }

    // ---------- مشاريع ----------

    private fun projectNew(write: VerifiedWrite, store: NovaStore, now: () -> Long) = tool(
        "project_new",
        "اعمل مشروع. الوسايط: " + ARG_NAME + " (مطلوب)، " + ARG_GOAL + " اختياري.",
        mapOf(ARG_NAME to "اسم المشروع")
    ) { args ->
        val name = (args[ARG_NAME] ?: "").trim()
        val exists = store.readAll("projects").any { same(it.text("name"), name) }
        if (exists) return@tool false to "فيه مشروع بالاسم ده بالفعل، فمش هعمل واحد تاني بنفس الاسم."
        val r = write.insert(
            "projects",
            mapOf("name" to name, "goal" to (args[ARG_GOAL] ?: ""), "created_ts" to now())
        )
        reply(r) { "اتعمل مشروع رقم " + it.id + ": " + it.text("name") }
    }

    private fun projectTask(write: VerifiedWrite, store: NovaStore, now: () -> Long) = tool(
        "project_task",
        "ضيف مهمة لمشروع أو اقفلها. الوسايط: " + ARG_NAME + " (مطلوب)، " + ARG_TASK + " للإضافة، " +
            ARG_DONE_INDEX + " للإقفال.",
        mapOf(ARG_NAME to "اسم المشروع")
    ) { args ->
        val p = project(store, args[ARG_NAME].orEmpty())
            ?: return@tool false to "مفيش مشروع بالاسم ده."
        val task = (args[ARG_TASK] ?: "").trim()
        val doneIndex = args[ARG_DONE_INDEX]?.toIntOrNull()
        if (task.isNotEmpty()) {
            val r = write.insert(
                "project_tasks",
                mapOf("project_id" to p.id, "text" to task, "done" to 0L, "done_ts" to 0L)
            )
            return@tool reply(r) {
                "اتضافت مهمة رقم " + it.id + " في " + p.text("name") + ": " + it.text("text")
            }
        }
        if (doneIndex != null) {
            val open = projectTasks(store, p.id).filter { it.fields["done"] != "1" }
            if (doneIndex < 1 || doneIndex > open.size) {
                return@tool false to "رقم غير صحيح: مفيش مهمة بالرقم ده في المشروع."
            }
            val t = open[doneIndex - 1]
            val r = write.update("project_tasks", t.id, mapOf("done" to 1L, "done_ts" to now()))
            return@tool reply(r) { "اتقفلت مهمة رقم " + it.id + ": " + it.text("text") }
        }
        false to "محتاج مهمة تضيفها أو رقم مهمة تقفلها."
    }

    private fun projectStatus(store: NovaStore) = tool(
        "project_status",
        "حالة مشروع أو كل المشاريع. الوسيط " + ARG_NAME + " اختياري.",
        emptyMap()
    ) { args ->
        val all = store.readAll("projects")
        if (all.isEmpty()) return@tool true to "مفيش مشاريع مسجلة."
        val name = (args[ARG_NAME] ?: "").trim()
        if (name.isEmpty()) {
            return@tool true to all.joinToString("\n") { p -> p.text("name") + ": " + percent(projectTasks(store, p.id)) }
        }
        val p = project(store, name) ?: return@tool false to "مفيش مشروع بالاسم ده."
        val ts = projectTasks(store, p.id)
        val logs = store.readAll("project_log").filter { it.fields["project_id"] == p.id.toString() }.takeLast(3)
        val body = ts.mapIndexed { i, t ->
            (i + 1).toString() + ". " + (if (t.fields["done"] == "1") "✓ " else "") + t.text("text")
        }.joinToString("\n")
        true to (
            p.text("name") + " (" + p.text("goal").ifEmpty { "-" } + "): " + percent(ts) + "\n" +
                body.ifEmpty { "مفيش مهام" } + "\nآخر السجل: " +
                logs.joinToString(" | ") { it.text("day") + " " + it.text("entry") }.ifEmpty { "فاضي" }
            )
    }

    private fun projectLog(write: VerifiedWrite, store: NovaStore, now: () -> Long) = tool(
        "project_log",
        "سجّل سطر في سجل مشروع. الوسايط: " + ARG_NAME + " (مطلوب)، " + ARG_ENTRY + " (مطلوب).",
        mapOf(ARG_NAME to "اسم المشروع", ARG_ENTRY to "السطر")
    ) { args ->
        val p = project(store, args[ARG_NAME].orEmpty()) ?: return@tool false to "مفيش مشروع بالاسم ده."
        val r = write.insert(
            "project_log",
            mapOf("project_id" to p.id, "day" to day(now()), "entry" to (args[ARG_ENTRY] ?: "").trim())
        )
        reply(r) { "اتسجل في " + p.text("name") + ": " + it.text("entry") }
    }

    // ---------- مساعدين ----------

    private fun same(a: String, b: String): Boolean = NativeIntent.norm(a.trim()) == NativeIntent.norm(b.trim())

    private fun project(store: NovaStore, name: String): StoreRecord? {
        if (name.isBlank()) return null
        return store.readAll("projects").firstOrNull { same(it.text("name"), name) }
    }

    private fun projectTasks(store: NovaStore, projectId: Long): List<StoreRecord> =
        store.readAll("project_tasks").filter { it.fields["project_id"] == projectId.toString() }

    private fun percent(ts: List<StoreRecord>): String {
        if (ts.isEmpty()) return "مفيش مهام"
        val done = ts.count { it.fields["done"] == "1" }
        return done.toString() + "/" + ts.size + " (" + (done * 100 / ts.size) + "%)"
    }

    /** كل كلمات البحث لازم تكون موجودة في واحد من الأعمدة دي. مفيش كلمات = مفيش نتايج. */
    private fun search(rows: List<StoreRecord>, query: String, columns: List<String>, limit: Int): List<StoreRecord> {
        val words = NativeIntent.norm(query).split(" ").filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        return rows.filter { r ->
            val hay = NativeIntent.norm(columns.joinToString(" ") { r.text(it) })
            words.all { hay.contains(it) }
        }.takeLast(limit).reversed()
    }

    private fun excerpt(text: String): String {
        val one = text.replace("\n", " ").trim()
        return if (one.length <= EXCERPT) one else one.substring(0, EXCERPT) + "…"
    }

    private fun day(ts: Long): String =
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(ts))

    private fun openTasks(store: NovaStore): List<StoreRecord> =
        store.readAll("tasks").filter { it.fields["done"] != "1" }

    private fun priorityLabel(p: Int): String = when (p) {
        1 -> "عالية"
        3 -> "منخفضة"
        else -> "متوسطة"
    }

    /** النجاح بيتكتب من الصف المقروء. الفشل بياخد رسالة البوابة زي ما هي. */
    private fun reply(r: WriteResult, ok: (StoreRecord) -> String): Pair<Boolean, String> = when (r) {
        is WriteResult.Verified -> true to ok(r.record)
        is WriteResult.Failed -> false to r.message
    }

    private fun tool(
        id: String,
        description: String,
        required: Map<String, String>,
        run: (Map<String, String>) -> Pair<Boolean, String>
    ): ToolSkill = object : ToolSkill {
        override val id: String get() = id

        override val description: String
            get() = if (required.isEmpty()) description
            else description + " الوسايط المطلوبة: " + required.keys.joinToString(", ") + "."

        /* كتابة في مخزن المستخدم: مش فلوس، مش إرسال، مش حذف، مش أمان. */
        override fun risk(args: Map<String, String>): Risk = Risk.SAFE

        override fun execute(args: Map<String, String>): Pair<Boolean, String> {
            for (k in required.keys) {
                if ((args[k] ?: "").isBlank()) return false to "ناقص وسيط: " + k + "."
            }
            return try {
                run(args)
            } catch (e: Throwable) {
                false to "الأداة وقعت قبل ما تحفظ، فما اعتبرتهاش حصلت."
            }
        }
    }
}
