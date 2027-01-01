package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.ToolSkill

/**
 * أدوات المخزن اللي الموديل بيطلبها: ملاحظات، مهام، روتين.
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

    /** وقت التنفيذ بيتاخد من بره عشان التست يبقى حتمي. */
    fun build(enabled: Boolean, write: VerifiedWrite, store: NovaStore, now: () -> Long): List<ToolSkill> {
        if (!enabled) return emptyList()
        return listOf(
            tool(
                "save_note",
                "احفظ ملاحظة نصية للمستخدم. الوسيط " + ARG_TEXT + ".",
                mapOf(ARG_TEXT to "نص الملاحظة")
            ) { args ->
                val text = (args[ARG_TEXT] ?: "").trim()
                if (text.isEmpty()) return@tool false to "مفيش نص أحفظه."
                val r = write.insert("notes", mapOf("ts" to now(), "text" to text))
                reply(r) { "اتحفظت ملاحظة رقم " + it.id + ": " + it.text("text") }
            },
            tool(
                "list_notes",
                "آخر الملاحظات المحفوظة، الأحدث الأول. الوسيط " + ARG_LIMIT + " اختياري.",
                emptyMap()
            ) { args ->
                val limit = (args[ARG_LIMIT]?.toIntOrNull() ?: 10).coerceIn(1, 50)
                val notes = store.readAll("notes").takeLast(limit).reversed()
                if (notes.isEmpty()) return@tool true to "مفيش ملاحظات محفوظة."
                true to notes.mapIndexed { i, n -> (i + 1).toString() + ". " + n.text("text") }.joinToString("\n")
            },
            tool(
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
            },
            tool(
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
            },
            tool(
                "complete_task",
                "اقفل مهمة من قايمة list_tasks. الوسيط " + ARG_INDEX + " هو رقمها في القايمة.",
                mapOf(ARG_INDEX to "رقم المهمة")
            ) { args ->
                val open = openTasks(store)
                val i = (args[ARG_INDEX]?.toIntOrNull() ?: 0) - 1
                if (i < 0 || i >= open.size) return@tool false to "رقم غير صحيح: مفيش مهمة بالرقم ده في القايمة."
                val target = open[i]
                val r = write.update("tasks", target.id, mapOf("done" to 1L, "done_ts" to now()))
                reply(r) { "اتقفلت مهمة رقم " + it.id + ": " + it.text("title") }
            },
            tool(
                "add_routine",
                "أضف روتين يومي بوقت HH:MM ونص يتنفّذ. الوسايط: " + ARG_TIME + " و" + ARG_PROMPT + ".",
                mapOf(ARG_TIME to "الوقت HH:MM")
            ) { args ->
                val time = (args[ARG_TIME] ?: "").trim()
                if (!Regex("^\\d{1,2}:\\d{2}$").matches(time)) return@tool false to "الوقت لازم يكون بصيغة HH:MM."
                val r = write.insert("routines", mapOf("time_hhmm" to time, "prompt" to (args[ARG_PROMPT] ?: ""), "last_done_day" to ""))
                reply(r) { "اتضاف روتين الساعة " + it.text("time_hhmm") + " (رقم " + it.id + ")" }
            },
            tool(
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
        )
    }

    /** أسماء الأدوات بس — للتست اللي بيحرس الباب. */
    fun ids(enabled: Boolean, write: VerifiedWrite, store: NovaStore): List<String> =
        build(enabled, write, store) { 0L }.map { it.id }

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
