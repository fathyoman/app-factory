package com.builder.htmlapp.nativeui

import org.json.JSONArray
import org.json.JSONObject

/**
 * استيراد بيانات الصفحة القديمة من ملف التصدير إلى المخزن الأصلي.
 *
 * القواعد (كلها من طلب فا):
 * - الملف الناقص بيترفض كله: لازم الـ١٨ مفتاح يكونوا موجودين، وإلا ما بيتغيرش أي حاجة.
 * - الإضافة بس: مفيش صف موجود بيتمسح أو بيتعدّل.
 * - التكرار بيتعرف ويتخطى (نفس الصف بالحرف).
 * - كل صف بيتكتب من [VerifiedWrite]، يعني بيتقرا تاني من القرص قبل ما يتحسب ناجح.
 */
object NovaImport {

    data class Report(
        val inserted: Map<String, Int>,
        val skipped: Map<String, Int>,
        val failed: List<String>,
        val skippedKeys: List<String>
    ) {
        val totalInserted: Int get() = inserted.values.sum()
        val totalSkipped: Int get() = skipped.values.sum()
        val ok: Boolean get() = failed.isEmpty()
    }

    /** بيفك ملف التصدير. بيرجّع null لو الشكل مش مفهوم أو ناقص. */
    fun parse(raw: String?): JSONObject? {
        val text = NovaExport.unquote(raw) ?: return null
        if (NovaExport.missingDataKeys(text).isNotEmpty()) return null
        return try {
            val o = JSONObject(text)
            if (o.has("error")) null else o
        } catch (t: Throwable) {
            null
        }
    }

    /**
     * بيستورد. [write] بوابة الكتابة، و[store] للبحث عن التكرار.
     * بيرجّع تقرير باللي دخل واللي اتخطى واللي فشل — مفيش «تم» من غير أرقام.
     */
    fun run(raw: String?, write: VerifiedWrite, store: NovaStore): Report {
        val root = parse(raw)
            ?: return Report(emptyMap(), emptyMap(), listOf("ملف التصدير ناقص أو مش مفهوم، فما استوردت حاجة."), emptyList())
        val keys = root.optJSONObject("keys")
            ?: return Report(emptyMap(), emptyMap(), listOf("ملف التصدير مفيهوش بيانات."), emptyList())

        val inserted = LinkedHashMap<String, Int>()
        val skipped = LinkedHashMap<String, Int>()
        val failed = ArrayList<String>()
        val skippedKeys = ArrayList<String>()

        fun rows(key: String): JSONArray? = try {
            val v = keys.optString(key, "")
            if (v.isBlank() || v == "null") null else JSONArray(v)
        } catch (t: Throwable) {
            null
        }

        fun put(key: String, table: String, values: Map<String, Any?>) {
            if (duplicate(store, table, values)) {
                skipped[key] = (skipped[key] ?: 0) + 1
                return
            }
            when (val r = write.insert(table, values)) {
                is WriteResult.Verified -> inserted[key] = (inserted[key] ?: 0) + 1
                is WriteResult.Failed -> failed.add(key + ": " + r.message)
            }
        }

        /* ملاحظات */
        rows("aiNotes")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                put("aiNotes", "notes", mapOf("ts" to o.optLong("ts"), "text" to o.optString("text")))
            }
        }
        /* مهام */
        rows("aiTasks")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                put(
                    "aiTasks", "tasks",
                    mapOf(
                        "title" to o.optString("title"),
                        "priority" to o.optInt("p", 2).coerceIn(1, 3).toLong(),
                        "due" to o.optString("due"),
                        "done" to (if (o.optBoolean("done")) 1L else 0L),
                        "created_ts" to 0L,
                        "done_ts" to 0L
                    )
                )
            }
        }
        /* روتين */
        rows("aiRoutines")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                put(
                    "aiRoutines", "routines",
                    mapOf("time_hhmm" to o.optString("time"), "prompt" to o.optString("prompt"), "last_done_day" to o.optString("done"))
                )
            }
        }
        /* وقت */
        rows("aiTime")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val ts = o.optLong("ts")
                put(
                    "aiTime", "time_log",
                    mapOf("ts" to ts, "day" to dayOf(ts), "activity" to o.optString("act"), "minutes" to o.optLong("min"))
                )
            }
        }
        /* تسبيح: { "day|name": n } */
        try {
            val t = keys.optString("aiTasbeeh", "").trim()
            /* الصفحة بتخزن العدّاد كـ{ "يوم|اسم": رقم }. لو جاي فاضي ([]. أو {}) ده مش خطأ. */
            if (t.startsWith("{")) {
                val o = JSONObject(t)
                for (k in o.keys()) {
                    val parts = k.split("|")
                    if (parts.size != 2) continue
                    put("aiTasbeeh", "tasbeeh", mapOf("day" to parts[0], "name" to parts[1], "count" to o.optLong(k)))
                }
            }
        } catch (t: Throwable) {
            failed.add("aiTasbeeh: الشكل مش مفهوم")
        }
        /* ورد */
        rows("aiWird")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                put(
                    "aiWird", "wird",
                    mapOf("ts" to o.optLong("ts"), "day" to o.optString("d"), "item" to o.optString("item"), "amount" to o.optString("amt"))
                )
            }
        }
        /* حفظ */
        rows("aiHifz")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                put(
                    "aiHifz", "hifz",
                    mapOf("ts" to o.optLong("ts"), "day" to o.optString("d"), "kind" to o.optString("kind"), "entry" to o.optString("e"))
                )
            }
        }
        /* محاسبة */
        rows("aiMuh")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                put(
                    "aiMuh", "muhasaba",
                    mapOf("day" to o.optString("d"), "score" to o.optLong("s"), "good" to o.optString("g"), "improve" to o.optString("i"))
                )
            }
        }
        /* صحة */
        rows("aiHealth")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                put(
                    "aiHealth", "health",
                    mapOf("ts" to o.optLong("ts"), "kind" to o.optString("k"), "entry" to o.optString("e"))
                )
            }
        }
        /* أصول */
        rows("aiAssets")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                put(
                    "aiAssets", "assets",
                    mapOf("name" to o.optString("n"), "warranty_end" to o.optString("w"), "maintenance" to o.optString("m"), "note" to o.optString("x"))
                )
            }
        }
        /* لاب */
        rows("aiLab")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                put(
                    "aiLab", "lab",
                    mapOf(
                        "ts" to o.optLong("ts"), "experiment" to o.optString("x"), "note" to o.optString("n"),
                        "value" to (if (o.isNull("v")) 0.0 else o.optDouble("v", 0.0)), "unit" to o.optString("u")
                    )
                )
            }
        }
        /* كروت */
        rows("aiCards")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                put(
                    "aiCards", "cards",
                    mapOf(
                        "front" to o.optString("front"), "back" to o.optString("back"), "deck" to o.optString("deck"),
                        "due_ts" to o.optLong("due"), "iv" to o.optLong("iv")
                    )
                )
            }
        }
        /* مكتبة */
        rows("aiKb")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                put(
                    "aiKb", "kb",
                    mapOf("ts" to o.optLong("ts"), "title" to o.optString("t"), "body" to o.optString("x"), "tags" to o.optString("g"))
                )
            }
        }
        /* قرارات */
        rows("aiDec")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                put(
                    "aiDec", "decisions",
                    mapOf("ts" to o.optLong("ts"), "decision" to o.optString("d"), "reason" to o.optString("r"), "project" to o.optString("p"))
                )
            }
        }
        /* مشاريع: المشروع + مهامه + سجله */
        rows("aiProjects")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val name = o.optString("name")
                if (name.isBlank()) continue
                val exists = store.readAll("projects").firstOrNull { NativeIntent.norm(it.text("name")) == NativeIntent.norm(name) }
                val projectId: Long = if (exists != null) {
                    skipped["aiProjects"] = (skipped["aiProjects"] ?: 0) + 1
                    exists.id
                } else {
                    when (val r = write.insert("projects", mapOf("name" to name, "goal" to o.optString("goal"), "created_ts" to o.optLong("created")))) {
                        is WriteResult.Verified -> {
                            inserted["aiProjects"] = (inserted["aiProjects"] ?: 0) + 1
                            r.record.id
                        }
                        is WriteResult.Failed -> {
                            failed.add("aiProjects: " + r.message)
                            continue
                        }
                    }
                }
                val tasks = o.optJSONArray("tasks")
                if (tasks != null) {
                    for (j in 0 until tasks.length()) {
                        val t = tasks.optJSONObject(j) ?: continue
                        put(
                            "aiProjects", "project_tasks",
                            mapOf(
                                "project_id" to projectId, "text" to t.optString("t"),
                                "done" to (if (t.optBoolean("done")) 1L else 0L), "done_ts" to 0L
                            )
                        )
                    }
                }
                val log = o.optJSONArray("log")
                if (log != null) {
                    for (j in 0 until log.length()) {
                        val l = log.optJSONObject(j) ?: continue
                        put("aiProjects", "project_log", mapOf("project_id" to projectId, "day" to l.optString("d"), "entry" to l.optString("e")))
                    }
                }
            }
        }
        /* مهارات: بتتحفظ مسودة محتاجة موافقة، زي أي مهارة جديدة */
        rows("aiCustomSkills")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val name = o.optString("name")
                if (name.isBlank()) continue
                put(
                    "aiCustomSkills", "skills",
                    mapOf("name" to name, "text" to o.optString("text"), "when_to_use" to o.optString("when"), "created_ts" to 0L, "status" to NativeStoreSkills.STATUS_PENDING)
                )
            }
        }
        /* مفاتيح مالهاش جدول عندنا: بتتقال بالاسم بدل ما تختفي في صمت. */
        for (k in listOf("aiPacks", "aiReminders")) {
            val v = keys.optString(k, "")
            if (v.isNotBlank() && v != "null" && v != "[]" && v != "{}") skippedKeys.add(k)
        }
        return Report(inserted, skipped, failed, skippedKeys)
    }

    /** نفس الصف بالحرف؟ بيقارن كل القيم اللي هنكتبها بصف موجود في نفس الجدول. */
    private fun duplicate(store: NovaStore, table: String, values: Map<String, Any?>): Boolean =
        store.readAll(table).any { row ->
            values.all { (k, v) -> canon(v) == row.fields[k] }
        }

    private fun dayOf(ts: Long): String =
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(ts))
}
