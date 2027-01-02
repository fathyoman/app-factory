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
    const val ARG_FRONT = "front"
    const val ARG_BACK = "back"
    const val ARG_DECK = "deck"
    const val ARG_PREV_ID = "prev_id"
    const val ARG_GRADE = "grade"
    const val ARG_KIND = "kind"
    const val ARG_WARRANTY = "warranty_end"
    const val ARG_MAINTENANCE = "maintenance"
    const val ARG_NOTE = "note"
    const val ARG_EXPERIMENT = "experiment"
    const val ARG_VALUE = "value"
    const val ARG_UNIT = "unit"
    const val ARG_ACTIVITY = "activity"
    const val ARG_MINUTES = "minutes"
    const val ARG_DAYS = "days"
    const val ARG_ACTION = "action"
    const val ARG_N = "n"
    const val ARG_ITEM = "item"
    const val ARG_AMOUNT = "amount"
    const val ARG_SCORE = "score"
    const val ARG_GOOD = "good"
    const val ARG_IMPROVE = "improve"
    const val ARG_WHEN = "when_to_use"
    const val ARG_RELATION = "relation"
    const val ARG_PHONE = "phone"
    const val ARG_PERSON = "person"
    const val ARG_DAY = "day"

    /** حالة المهارة اللي لسه محتاجة موافقة فا. */
    const val STATUS_PENDING = "pending"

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
            projectLog(write, store, now),
            cardAdd(write),
            cardNext(write, store, now),
            healthLog(write, store, now),
            assetAdd(write),
            assetList(store, now),
            labLog(write, store, now),
            timeLog(write, now),
            timeReport(store, now),
            tasbeeh(write, store, now),
            wirdLog(write, store, now),
            hifzLog(write, store, now),
            muhasaba(write, store, now),
            saveSkill(write, store, now),
            listSkills(store),
            rememberPerson(write, store, now),
            recallPerson(store),
            rememberOccasion(write, store, now),
            upcomingOccasions(store, now)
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
        viaCard("إقفال مهمة", "أقفل مهمة «" + target.text("title") + "»", now()) {
            reply(write.update("tasks", target.id, mapOf("done" to 1L, "done_ts" to now()))) {
                "اتقفلت مهمة رقم " + it.id + ": " + it.text("title")
            }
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
            return@tool viaCard("إقفال مهمة مشروع", "أقفل مهمة «" + t.text("text") + "» في " + p.text("name"), now()) {
                reply(write.update("project_tasks", t.id, mapOf("done" to 1L, "done_ts" to now()))) {
                    "اتقفلت مهمة رقم " + it.id + ": " + it.text("text")
                }
            }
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


    // ---------- كروت ----------

    private fun cardAdd(write: VerifiedWrite) = tool(
        "card_add",
        "أضف بطاقة مراجعة. الوسايط: " + ARG_FRONT + " و" + ARG_BACK + " (مطلوبين)، " + ARG_DECK + " اختياري.",
        mapOf(ARG_FRONT to "وش البطاقة", ARG_BACK to "الإجابة")
    ) { args ->
        val r = write.insert(
            "cards",
            mapOf(
                "front" to (args[ARG_FRONT] ?: "").trim(),
                "back" to (args[ARG_BACK] ?: "").trim(),
                "deck" to (args[ARG_DECK] ?: "عام").trim().ifEmpty { "عام" },
                "due_ts" to 0L,
                "iv" to 0L
            )
        )
        reply(r) { "اتضافت بطاقة رقم " + it.id + ": " + it.text("front") }
    }

    /**
     * البطاقة المستحقة دلوقتي. لو اتبعتت prev_id و grade بيتحسب تباعد المراجعة الأول،
     * وبعدين البطاقة الجديدة بتتقرا من القرص — يعني اللي بيتقال هو اللي محفوظ.
     */
    private fun cardNext(write: VerifiedWrite, store: NovaStore, now: () -> Long) = tool(
        "card_next",
        "هات البطاقة المستحقة. الوسايط اختيارية: " + ARG_PREV_ID + " و" + ARG_GRADE +
            " (١ صعب، ٢ متوسط، ٣ ساهل، ٠ نسيت) لتحديث المراجعة قبل ما تجيب اللي بعدها.",
        emptyMap()
    ) { args ->
        val prev = args[ARG_PREV_ID]?.toLongOrNull()
        val grade = args[ARG_GRADE]?.toIntOrNull()
        if (prev != null && grade != null) {
            val card = store.readAll("cards").firstOrNull { it.id == prev }
            if (card != null) {
                val iv = if (grade <= 0) 0L else Math.max(1L, Math.round((card.number("iv").coerceAtLeast(1L)) * when (grade) {
                    1 -> 1.2
                    2 -> 2.2
                    else -> 3.2
                }))
                val due = if (grade <= 0) now() + 10 * 60_000L else now() + iv * 86_400_000L
                val r = write.update("cards", card.id, mapOf("iv" to iv, "due_ts" to due))
                if (r is WriteResult.Failed) return@tool false to r.message
            }
        }
        val due = store.readAll("cards").filter { it.number("due_ts") <= now() }
            .sortedBy { it.number("due_ts") }
        if (due.isEmpty()) return@tool true to "مفيش بطاقات مستحقة دلوقتي."
        val c = due.first()
        true to "بطاقة رقم " + c.id + " (باقي " + due.size + "): " + c.text("front") + "\nالإجابة: " + c.text("back")
    }

    // ---------- صحة ----------

    private fun healthLog(write: VerifiedWrite, store: NovaStore, now: () -> Long) = tool(
        "health_log",
        "سجّل ملاحظة صحية (تسجيل مش تشخيص). الوسايط: " + ARG_ENTRY + " للتسجيل، " + ARG_KIND + " اختياري. " +
            "من غير وسايط بيرجّع آخر ١٥.",
        /* مفيش وسيط مطلوب: من غير entry الأداة بتقرا، مش بترفض. */
        emptyMap()
    ) { args ->
        val entry = (args[ARG_ENTRY] ?: "").trim()
        if (entry.isNotEmpty()) {
            val r = write.insert("health", mapOf("ts" to now(), "kind" to (args[ARG_KIND] ?: "habit"), "entry" to entry))
            return@tool reply(r) { "اتسجل (رقم " + it.id + "). ده تسجيل بس مش تشخيص." }
        }
        val kind = (args[ARG_KIND] ?: "").trim()
        val rows = store.readAll("health").filter { kind.isEmpty() || it.text("kind") == kind }.takeLast(15)
        if (rows.isEmpty()) return@tool true to "مفيش سجل."
        true to rows.joinToString("\n") { it.text("ts").let { ts -> day(ts.toLongOrNull() ?: 0L) } + " [" + it.text("kind") + "] " + it.text("entry") }
    }

    // ---------- أصول ----------

    private fun assetAdd(write: VerifiedWrite) = tool(
        "asset_add",
        "سجّل أصل وضمانه. الوسايط: " + ARG_NAME + " (مطلوب)، " + ARG_WARRANTY + "، " + ARG_MAINTENANCE + "، " + ARG_NOTE + ".",
        mapOf(ARG_NAME to "اسم الأصل")
    ) { args ->
        val r = write.insert(
            "assets",
            mapOf(
                "name" to (args[ARG_NAME] ?: "").trim(),
                "warranty_end" to (args[ARG_WARRANTY] ?: ""),
                "maintenance" to (args[ARG_MAINTENANCE] ?: ""),
                "note" to (args[ARG_NOTE] ?: "")
            )
        )
        reply(r) { "اتسجل الأصل رقم " + it.id + ": " + it.text("name") }
    }

    private fun assetList(store: NovaStore, now: () -> Long) = tool(
        "asset_list",
        "الأصول المسجلة وحالة الضمان والصيانة. مفيش وسايط.",
        emptyMap()
    ) { _ ->
        val all = store.readAll("assets")
        if (all.isEmpty()) return@tool true to "مفيش أصول مسجلة."
        val today = day(now())
        true to all.mapIndexed { i, a ->
            (i + 1).toString() + ". " + a.text("name") + warrantyText(a.text("warranty_end"), today) +
                maintenanceText(a.text("maintenance"), today)
        }.joinToString("\n")
    }

    // ---------- لاب ----------

    private fun labLog(write: VerifiedWrite, store: NovaStore, now: () -> Long) = tool(
        "lab_log",
        "سجّل قياس تجربة. الوسايط: " + ARG_EXPERIMENT + " (مطلوب)، " + ARG_NOTE + "، " + ARG_VALUE + "، " + ARG_UNIT + ". " +
            "من غير قياس بيرجّع المتوسط والخطأ المعياري.",
        mapOf(ARG_EXPERIMENT to "اسم التجربة")
    ) { args ->
        val exp = (args[ARG_EXPERIMENT] ?: "").trim()
        val value = args[ARG_VALUE]?.toDoubleOrNull()
        val note = (args[ARG_NOTE] ?: "").trim()
        if (value != null || note.isNotEmpty()) {
            val r = write.insert(
                "lab",
                mapOf("ts" to now(), "experiment" to exp, "note" to note, "value" to (value ?: 0.0), "unit" to (args[ARG_UNIT] ?: ""))
            )
            if (r is WriteResult.Failed) return@tool false to r.message
        }
        val rows = store.readAll("lab").filter { it.text("experiment") == exp }
        if (rows.isEmpty()) return@tool true to "مفيش مدخلات للتجربة دي."
        val vs = rows.map { it.text("value").toDoubleOrNull() ?: 0.0 }
        val mean = vs.average()
        val sem = if (vs.size < 2) 0.0 else Math.sqrt(vs.sumOf { (it - mean) * (it - mean) } / (vs.size - 1)) / Math.sqrt(vs.size.toDouble())
        val unit = rows.last().text("unit")
        true to (
            exp + ": " + rows.size + " مدخل" +
                (if (vs.size > 1) " | متوسط " + r2(mean) + " ± " + r2(sem) + " (الخطأ المعياري) " + unit else "") +
                "\n" + rows.takeLast(5).joinToString("\n") { day(it.text("ts").toLongOrNull() ?: 0L) + " " + it.text("value") + " " + it.text("unit") + " " + it.text("note") }
            )
    }

    // ---------- وقت ----------

    private fun timeLog(write: VerifiedWrite, now: () -> Long) = tool(
        "time_log",
        "سجّل وقت على نشاط. الوسايط: " + ARG_ACTIVITY + " (مطلوب)، " + ARG_MINUTES + " (مطلوب).",
        mapOf(ARG_ACTIVITY to "النشاط", ARG_MINUTES to "الدقايق")
    ) { args ->
        val min = args[ARG_MINUTES]?.toLongOrNull() ?: 0L
        if (min <= 0) return@tool false to "الدقايق لازم تكون رقم أكبر من صفر."
        val r = write.insert(
            "time_log",
            mapOf("ts" to now(), "day" to day(now()), "activity" to (args[ARG_ACTIVITY] ?: "").trim(), "minutes" to min)
        )
        reply(r) { "اتسجل " + it.number("minutes") + " دقيقة على " + it.text("activity") }
    }

    private fun timeReport(store: NovaStore, now: () -> Long) = tool(
        "time_report",
        "تقرير الوقت لآخر أيام. الوسيط " + ARG_DAYS + " اختياري (٧ افتراضيًا).",
        emptyMap()
    ) { args ->
        val days = (args[ARG_DAYS]?.toIntOrNull() ?: 7).coerceIn(1, 365)
        val since = now() - days * 86_400_000L
        val rows = store.readAll("time_log").filter { (it.text("ts").toLongOrNull() ?: 0L) >= since }
        if (rows.isEmpty()) return@tool true to "مفيش وقت مسجل في الفترة دي."
        val by = LinkedHashMap<String, Long>()
        var total = 0L
        for (r in rows) {
            val a = r.text("activity")
            val m = r.number("minutes")
            by[a] = (by[a] ?: 0L) + m
            total += m
        }
        true to ("آخر " + days + " يوم: " + total + " دقيقة | " +
            by.entries.sortedByDescending { it.value }.joinToString(" | ") { it.key + ": " + it.value })
    }

    // ---------- تسبيح ----------

    private fun tasbeeh(write: VerifiedWrite, store: NovaStore, now: () -> Long) = tool(
        "tasbeeh",
        "عدّاد تسبيح. الوسايط: " + ARG_NAME + " اختياري، " + ARG_ACTION + " (add أو reset)، " + ARG_N + " اختياري. " +
            "من غير أكشن بيرجّع العدّاد.",
        emptyMap()
    ) { args ->
        val name = (args[ARG_NAME] ?: "تسبيح").trim().ifEmpty { "تسبيح" }
        val today = day(now())
        val existing = store.readAll("tasbeeh").firstOrNull { it.text("day") == today && it.text("name") == name }
        when ((args[ARG_ACTION] ?: "").trim()) {
            "add" -> {
                val n = args[ARG_N]?.toLongOrNull() ?: 1L
                if (n <= 0) return@tool false to "العدد لازم يكون أكبر من صفر."
                val r = if (existing == null) {
                    write.insert("tasbeeh", mapOf("day" to today, "name" to name, "count" to n))
                } else {
                    write.update("tasbeeh", existing.id, mapOf("count" to existing.number("count") + n))
                }
                if (r is WriteResult.Failed) return@tool false to r.message
            }
            "reset" -> {
                if (existing != null) {
                    val row = existing
                    return@tool viaCard("تصفير عدّاد", "أصفّر عدّاد «" + name + "» النهارده (كان " + row.number("count") + ")", now()) {
                        when (val r = write.update("tasbeeh", row.id, mapOf("count" to 0L))) {
                            is WriteResult.Failed -> false to r.message
                            is WriteResult.Verified -> true to ("اتصفّر عدّاد " + row.text("name") + " (كان " + row.number("count") + ")")
                        }
                    }
                }
            }
        }
        val todayRow = store.readAll("tasbeeh").firstOrNull { it.text("day") == today && it.text("name") == name }
        val total = store.readAll("tasbeeh").filter { it.text("name") == name }.sumOf { it.number("count") }
        true to (name + ": النهارده " + (todayRow?.number("count") ?: 0L) + " | الإجمالي " + total)
    }

    // ---------- ورد ----------

    private fun wirdLog(write: VerifiedWrite, store: NovaStore, now: () -> Long) = tool(
        "wird_log",
        "سجّل ورد النهارده. الوسايط: " + ARG_ITEM + " (اختياري)، " + ARG_AMOUNT + ". من غير وسايط بيرجّع السلسلة.",
        emptyMap()
    ) { args ->
        val item = (args[ARG_ITEM] ?: "").trim()
        if (item.isNotEmpty()) {
            val r = write.insert(
                "wird",
                mapOf("ts" to now(), "day" to day(now()), "item" to item, "amount" to (args[ARG_AMOUNT] ?: ""))
            )
            if (r is WriteResult.Failed) return@tool false to r.message
        }
        val rows = store.readAll("wird")
        val days = rows.map { it.text("day") }.toSet()
        val today = day(now())
        var cursor = if (days.contains(today)) now() else now() - 86_400_000L
        var streak = 0
        while (days.contains(day(cursor))) {
            streak++
            cursor -= 86_400_000L
        }
        val todayItems = rows.filter { it.text("day") == today }
            .map { it.text("item") + (if (it.text("amount").isEmpty()) "" else " (" + it.text("amount") + ")") }
        true to ("السلسلة: " + streak + " يوم" +
            (if (todayItems.isEmpty()) " | النهارده: لسه" else " | النهارده: " + todayItems.joinToString("، ")))
    }

    // ---------- حفظ ----------

    private fun hifzLog(write: VerifiedWrite, store: NovaStore, now: () -> Long) = tool(
        "hifz_log",
        "سجّل حفظ أو مراجعة. الوسايط: " + ARG_ENTRY + " (مطلوب للتسجيل)، " + ARG_KIND + ". من غير وسايط بيرجّع آخر ١٠.",
        emptyMap()
    ) { args ->
        val entry = (args[ARG_ENTRY] ?: "").trim()
        if (entry.isNotEmpty()) {
            val r = write.insert(
                "hifz",
                mapOf("ts" to now(), "day" to day(now()), "kind" to (args[ARG_KIND] ?: "حفظ"), "entry" to entry)
            )
            return@tool reply(r) { "اتسجل (رقم " + it.id + "): " + it.text("entry") }
        }
        val rows = store.readAll("hifz").takeLast(10)
        if (rows.isEmpty()) return@tool true to "مفيش سجل حفظ لسه."
        true to rows.joinToString("\n") { it.text("day") + " [" + it.text("kind") + "] " + it.text("entry") }
    }

    // ---------- محاسبة ----------

    private fun muhasaba(write: VerifiedWrite, store: NovaStore, now: () -> Long) = tool(
        "muhasaba",
        "محاسبة النفس. الوسايط: " + ARG_SCORE + " من ١ لـ١٠ (للتسجيل)، " + ARG_GOOD + "، " + ARG_IMPROVE +
            ". من غير درجة بيرجّع آخر ٧ أيام والمتوسط.",
        emptyMap()
    ) { args ->
        val score = args[ARG_SCORE]?.toIntOrNull()
        val today = day(now())
        if (score != null) {
            val s = score.coerceIn(1, 10).toLong()
            val existing = store.readAll("muhasaba").firstOrNull { it.text("day") == today }
            val r = if (existing == null) {
                write.insert(
                    "muhasaba",
                    mapOf("day" to today, "score" to s, "good" to (args[ARG_GOOD] ?: ""), "improve" to (args[ARG_IMPROVE] ?: ""))
                )
            } else {
                val row = existing
                return@tool viaCard("تعديل محاسبة", "أعدّل درجة النهارده من " + row.text("score") + " لـ " + s, now()) {
                    when (val u = write.update(
                        "muhasaba",
                        row.id,
                        mapOf("score" to s, "good" to (args[ARG_GOOD] ?: ""), "improve" to (args[ARG_IMPROVE] ?: ""))
                    )) {
                        is WriteResult.Failed -> false to u.message
                        is WriteResult.Verified -> true to ("اتعدّلت محاسبة النهارده لـ " + u.record.text("score") + "/10")
                    }
                }
            }
            if (r is WriteResult.Failed) return@tool false to r.message
        }
        val rows = store.readAll("muhasaba").takeLast(7)
        if (rows.isEmpty()) return@tool true to "مفيش محاسبات لسه."
        val avg = rows.map { it.number("score") }.average()
        true to ("آخر " + rows.size + " أيام، المتوسط " + r2(avg) + "/10\n" +
            rows.joinToString("\n") { it.text("day") + ": " + it.text("score") +
                (if (it.text("improve").isEmpty()) "" else " | أحسّن: " + it.text("improve")) })
    }

    // ---------- مهارات ----------

    /**
     * حفظ مهارة نصية. المهارة بتتحفظ **مسودة بحالة pending**، ومابتشتغلش لوحدها:
     * حلقة الأدوات بترفض أي موافقة افتراضيًا، فمفيش طريق إن مهارة تكتبها تبقى شغالة من غير فا.
     * والرسالة بتقول ده بالظبط — مش بتقول «اتفعلت».
     */
    private fun saveSkill(write: VerifiedWrite, store: NovaStore, now: () -> Long) = tool(
        "save_skill",
        "احفظ مهارة نصية كمسودة محتاجة موافقة. الوسايط: " + ARG_NAME + " (مطلوب)، " + ARG_TEXT + " (مطلوب)، " + ARG_WHEN + ".",
        mapOf(ARG_NAME to "اسم المهارة", ARG_TEXT to "نص المهارة")
    ) { args ->
        val name = (args[ARG_NAME] ?: "").trim()
        val exists = store.readAll("skills").any { NativeIntent.norm(it.text("name")) == NativeIntent.norm(name) }
        if (exists) return@tool false to "فيه مهارة بالاسم ده بالفعل، فمش هكتب نسخة تانية فوقها."
        val r = write.insert(
            "skills",
            mapOf(
                "name" to name,
                "text" to (args[ARG_TEXT] ?: "").trim(),
                "when_to_use" to (args[ARG_WHEN] ?: ""),
                "created_ts" to now(),
                "status" to STATUS_PENDING
            )
        )
        reply(r) {
            "اتحفظت مسودة مهارة رقم " + it.id + " باسم " + it.text("name") +
                "، حالتها " + it.text("status") + " — مش شغالة لحد ما توافق عليها."
        }
    }

    private fun listSkills(store: NovaStore) = tool(
        "list_skills",
        "المهارات المحفوظة وحالتها. مفيش وسايط.",
        emptyMap()
    ) { _ ->
        val all = store.readAll("skills")
        if (all.isEmpty()) return@tool true to "مفيش مهارات محفوظة."
        true to all.joinToString("\n") { i ->
            i.id.toString() + ". " + i.text("name") + " [" + i.text("status").ifEmpty { STATUS_PENDING } + "]" +
                (if (i.text("when_to_use").isEmpty()) "" else " — " + excerpt(i.text("when_to_use")))
        }
    }

    // ---------- ناس ومناسبات ----------

    /**
     * الناس اللي فا بيعرفهم: اسم وقرابة وتليفون وملاحظة، ومناسباتهم في جدول تاني.
     *
     * القاعدتين اللي فوق ساريتين هنا كمان: مفيش "اتحفظ" قبل ما الصف يتقرا، وأي تعديل على حد
     * متسجل بيمر من كارت. إعادة حفظ نفس الشخص بنفس البيانات مش تعديل — بترد من القرص ومابتكتبش.
     */
    private fun rememberPerson(write: VerifiedWrite, store: NovaStore, now: () -> Long) = tool(
        "remember_person",
        "احفظ حد تعرفه. الوسايط: " + ARG_NAME + " (مطلوب)، " + ARG_RELATION + " (أخويا، صاحبي، دكتور...)، " +
            ARG_PHONE + "، " + ARG_NOTE + ". لو الاسم متسجل قبل كده بيتحدّث بعد موافقتك.",
        mapOf(ARG_NAME to "اسم الشخص")
    ) { args ->
        val name = (args[ARG_NAME] ?: "").trim()
        val relation = (args[ARG_RELATION] ?: "").trim()
        val phone = (args[ARG_PHONE] ?: "").trim()
        val note = (args[ARG_NOTE] ?: "").trim()
        val known = person(store, name)
        if (known == null) {
            val r = write.insert(
                "people",
                mapOf("name" to name, "relation" to relation, "phone" to phone, "note" to note, "created_ts" to now())
            )
            return@tool reply(r) { "اتحفظ " + describe(it) + " رقم " + it.id }
        }
        val changes = LinkedHashMap<String, Any?>()
        if (relation.isNotEmpty() && !same(relation, known.text("relation"))) changes["relation"] = relation
        if (phone.isNotEmpty() && !same(phone, known.text("phone"))) changes["phone"] = phone
        if (note.isNotEmpty() && !same(note, known.text("note"))) changes["note"] = note
        if (changes.isEmpty()) {
            return@tool true to ("متسجل بالفعل رقم " + known.id + ": " + describe(known) + " — مفيش حاجة جديدة أضيفها.")
        }
        viaCard("تحديث " + known.text("name"), "هغيّر " + changes.keys.joinToString("، ") + " لـ" + describe(known), now()) {
            when (val r = write.update("people", known.id, changes)) {
                is WriteResult.Verified -> true to ("اتحدّث " + describe(r.record) + " رقم " + r.record.id)
                is WriteResult.Failed -> false to r.message
            }
        }
    }

    private fun recallPerson(store: NovaStore) = tool(
        "recall_person",
        "دوّر على حد حفظته. الوسيط " + ARG_QUERY + " اختياري: اسم، أو قرابة، أو كلمة في الملاحظة. " +
            "من غير وسيط بيرجّع اللي محفوظين كلهم.",
        emptyMap()
    ) { args ->
        val all = store.readAll("people")
        if (all.isEmpty()) return@tool true to "مفيش حد محفوظ لسه."
        val q = (args[ARG_QUERY] ?: "").trim()
        val hits = if (q.isEmpty()) all else search(all, q, listOf("name", "relation", "note"), 20)
        if (hits.isEmpty()) return@tool true to ("مفيش حد محفوظ بالكلمة دي: " + q)
        val occasions = store.readAll("occasions")
        true to hits.joinToString("\n") { p ->
            val mine = occasions.filter { it.text("person_id") == p.id.toString() }
            p.id.toString() + ". " + describe(p) +
                (if (mine.isEmpty()) "" else " | " + mine.joinToString("، ") { it.text("kind") + " " + it.text("day") })
        }
    }

    private fun rememberOccasion(write: VerifiedWrite, store: NovaStore, now: () -> Long) = tool(
        "remember_occasion",
        "احفظ مناسبة لحد متسجل عندك. الوسايط: " + ARG_PERSON + " (اسمه زي ما حفظته)، " + ARG_KIND +
            " (عيد ميلاد، جواز، ذكرى...)، " + ARG_DAY + " (YYYY-MM-DD أو MM-DD)، " + ARG_NOTE + " اختياري.",
        mapOf(ARG_PERSON to "اسم الشخص", ARG_KIND to "نوع المناسبة", ARG_DAY to "التاريخ")
    ) { args ->
        val who = (args[ARG_PERSON] ?: "").trim()
        val p = person(store, who)
            ?: return@tool false to ("مفيش حد اسمه " + who + " محفوظ عندي — احفظه الأول بـremember_person.")
        val kind = (args[ARG_KIND] ?: "").trim()
        val dayText = (args[ARG_DAY] ?: "").trim()
        if (!isStoredDay(dayText)) {
            return@tool false to ("التاريخ لازم يكون YYYY-MM-DD أو MM-DD، و«" + dayText + "» مش تاريخ.")
        }
        val dup = store.readAll("occasions").firstOrNull {
            it.text("person_id") == p.id.toString() && same(it.text("kind"), kind) && it.text("day") == dayText
        }
        if (dup != null) {
            return@tool true to ("المناسبة متسجلة بالفعل رقم " + dup.id + ": " + dup.text("kind") + " " +
                dup.text("day") + " — " + p.text("name"))
        }
        val r = write.insert(
            "occasions",
            mapOf("person_id" to p.id, "kind" to kind, "day" to dayText, "note" to (args[ARG_NOTE] ?: "").trim(), "created_ts" to now())
        )
        reply(r) { "اتسجلت مناسبة رقم " + it.id + ": " + it.text("kind") + " " + it.text("day") + " — " + p.text("name") }
    }

    /**
     * المناسبات الجاية. التاريخ اللي سنته عدّت بيتعامل كمناسبة سنوية (تاريخ ميلاد)، والتاريخ
     * اللي في السنة دي أو بعدها بيتعامل مرة واحدة. ٢٩ فبراير في سنة مش كبيسة بيتحسب ١ مارس.
     */
    private fun upcomingOccasions(store: NovaStore, now: () -> Long) = tool(
        "upcoming_occasions",
        "المناسبات الجاية خلال عدد أيام. الوسيط " + ARG_DAYS + " اختياري (٣٠ افتراضيًا).",
        emptyMap()
    ) { args ->
        val days = (args[ARG_DAYS]?.toIntOrNull() ?: 30).coerceIn(1, 366)
        val today = day(now())
        val people = store.readAll("people").associateBy { it.id.toString() }
        val rows = store.readAll("occasions").mapNotNull { o ->
            val next = nextOccurrence(o.text("day"), today) ?: return@mapNotNull null
            val d = daysUntil(today, next) ?: return@mapNotNull null
            if (d < 0 || d > days) null else Triple(o, next, d)
        }.sortedWith(compareBy({ it.third }, { it.first.id }))
        if (rows.isEmpty()) return@tool true to ("مفيش مناسبات في الـ" + days + " يوم الجايين.")
        true to rows.joinToString("\n") { row ->
            val o = row.first
            val p = people[o.text("person_id")]
            val whenText = if (row.third == 0L) "النهارده" else "بعد " + row.third + " يوم"
            val who = if (p == null) "(شخص مش موجود)" else p.text("name") + relationParen(p)
            whenText + " (" + row.second + "): " + o.text("kind") + " — " + who +
                (if (o.text("note").isEmpty()) "" else " — " + o.text("note"))
        }
    }

    private fun r2(v: Double): String = String.format(java.util.Locale.US, "%.2f", v)

    private fun warrantyText(end: String, today: String): String {
        val d = daysBetween(today, end) ?: return ""
        return " | الضمان " + when {
            d < 0 -> "خلص من " + (-d) + " يوم"
            d <= 60 -> "بيخلص بعد " + d + " يوم"
            else -> "سليم"
        }
    }

    private fun maintenanceText(date: String, today: String): String {
        val d = daysBetween(today, date) ?: return ""
        return " | الصيانة " + when {
            d <= 0 -> "مستحقة"
            d <= 30 -> "بعد " + d + " يوم"
            else -> date
        }
    }

    /** فرق الأيام بين تاريخين yyyy-MM-dd، أو null لو التاريخ مش مفهوم. */
    private fun daysBetween(from: String, to: String): Long? = try {
        val f = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        f.parse(from)!!.let { a -> f.parse(to)!!.let { b -> (b.time - a.time) / 86_400_000L } }
    } catch (e: Throwable) {
        null
    }

    // ---------- مساعدين ----------

    private fun same(a: String, b: String): Boolean = NativeIntent.norm(a.trim()) == NativeIntent.norm(b.trim())

    /** الشخص بالاسم، مع توحيد الهمزة والتاء المربوطة والتشكيل — «أحمد» و«احمد» نفس الشخص. */
    private fun person(store: NovaStore, name: String): StoreRecord? {
        if (name.isBlank()) return null
        return store.readAll("people").firstOrNull { same(it.text("name"), name) }
    }

    /** الاسم ومعاه القرابة والتليفون وأول سطر من الملاحظة — من الصف المقروء، مش من الوسايط. */
    private fun describe(p: StoreRecord): String {
        val bits = ArrayList<String>()
        if (p.text("relation").isNotEmpty()) bits.add(p.text("relation"))
        if (p.text("phone").isNotEmpty()) bits.add(p.text("phone"))
        if (p.text("note").isNotEmpty()) bits.add(excerpt(p.text("note")))
        return p.text("name") + (if (bits.isEmpty()) "" else " (" + bits.joinToString("، ") + ")")
    }

    private fun relationParen(p: StoreRecord): String {
        val rel = p.text("relation")
        return if (rel.isEmpty()) "" else " (" + rel + ")"
    }

    private val DAY_YMD = Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$")
    private val DAY_MD = Regex("^[0-9]{2}-[0-9]{2}$")

    /**
     * التاريخ اللي المسنود ليه في الجدول: يوم كامل أو شهر-يوم. الشهور والأيام بتتفحص بالتقويم
     * نفسه (lenient=false)، فـ«2027-13-01» و«2027-02-30» مش تواريخ. ٢٩-٠٢ مقبولة كمناسبة سنوية.
     */
    private fun isStoredDay(text: String): Boolean = when {
        DAY_YMD.matches(text) -> parseDay(text) != null
        DAY_MD.matches(text) -> parseDay("2000-" + text) != null
        else -> false
    }

    private fun parseDay(text: String): java.util.Date? {
        val f = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        f.isLenient = false
        return try {
            f.parse(text)
        } catch (e: Throwable) {
            null
        }
    }

    private fun formatDay(d: java.util.Date): String =
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(d)

    /**
     * أول مرة جاية للمناسبة من تاريخ [today] (yyyy-MM-dd)، أو null لو عدّت ومش بتتكرر.
     *
     * سنة عدّت = مناسبة سنوية (تاريخ ميلاد ١٩٩٥-١١-٠٨ يعني ٠٨ نوفمبر كل سنة). سنة في الحاضر أو
     * المستقبل = مرة واحدة. والمقارنة نصية على الشكل yyyy-MM-dd، وده ترتيب صحيح للتواريخ.
     */
    private fun nextOccurrence(stored: String, today: String): String? {
        val v = stored.trim()
        if (!isStoredDay(v)) return null
        val yearNow = today.substring(0, 4).toIntOrNull() ?: return null
        if (DAY_YMD.matches(v)) {
            val year = v.substring(0, 4).toIntOrNull() ?: return null
            if (year >= yearNow) return if (v >= today) v else null
        }
        val md = if (DAY_MD.matches(v)) v else v.substring(5)
        for (y in yearNow..yearNow + 1) {
            val d = yearlyIn(y, md) ?: continue
            if (d >= today) return d
        }
        return null
    }

    /** MM-DD في سنة معيّنة. ٢٩ فبراير في سنة مش كبيسة بيرجع ١ مارس بدل ما المناسبة تختفي. */
    private fun yearlyIn(year: Int, md: String): String? {
        val mm = md.substring(0, 2).toIntOrNull() ?: return null
        val dd = md.substring(3).toIntOrNull() ?: return null
        val strict = java.util.Calendar.getInstance()
        strict.isLenient = false
        strict.clear()
        strict.set(year, mm - 1, dd)
        try {
            return formatDay(strict.time)
        } catch (e: Throwable) {
            /* ٢٩ فبراير في سنة مش كبيسة. */
        }
        val loose = java.util.Calendar.getInstance()
        loose.clear()
        loose.set(year, mm - 1, dd)
        return try {
            formatDay(loose.time)
        } catch (e: Throwable) {
            null
        }
    }

    /**
     * فرق الأيام بين تاريخين yyyy-MM-dd. بالتقريب مش بالقص: في يوم تغيير التوقيت الصيفي
     * الفرق بيبقى ٢٣ أو ٢٥ ساعة، والقسمة الصحيحة كانت هتخلي «بعد ٣ أيام» تطلع ٢.
     */
    private fun daysUntil(from: String, to: String): Long? {
        val a = parseDay(from) ?: return null
        val b = parseDay(to) ?: return null
        return Math.round((b.time - a.time) / 86_400_000.0)
    }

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

    /**
     * أي أداة بتغيّر أو تشيل بيانات موجودة بتمر من هنا: بتحط الطلب وترجّع كارت،
     * والتنفيذ بيحصل بس لما فا يدوس «أيوه، اعملها».
     */
    private fun viaCard(title: String, desc: String, now: Long, run: () -> Pair<Boolean, String>): Pair<Boolean, String> {
        val card = PendingActions.create(title, desc, now, run)
        return false to ("مستني موافقتك: " + desc + ".\nالكارت جاهز — دوس «" + card.approveLabel +
            "» وأنا أنفّذ، أو «" + card.cancelLabel + "» وأنا ألغي.")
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
