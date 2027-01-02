package com.builder.htmlapp.nativeui

import org.json.JSONArray
import org.json.JSONObject

/**
 * تصدير من المخزن الكوتلن **بنفس شكل ملف الصفحة**، عشان ملفات فا القديمة والجديدة تتحمّل بنفس
 * الاستيراد ([NovaImport]) ومفيش صيغتين.
 *
 * الشكل: `{"ts":<ms>,"keys":{"aiNotes":"[...]", ...}}` — القيم سلاسل JSON زي localStorage.
 * كل مفاتيح [NovaStoreSchema.pageDataKeys] بتتكتب، حتى لو فاضية: الاستيراد بيرفض ملف ناقص
 * مفتاح، فالتصدير لازم يطلع كامل. الجداول اللي عندنا ليها خرائط حقيقية، واللي مش عندنا
 * (aiPacks, aiReminders) بتتكتب `[]` — مش بنخترع بيانات.
 */
object NovaExportNative {

    /**
     * مفتاح الناس والمناسبات. مش من [NovaStoreSchema.pageDataKeys]: الصفحة مالهاش مفهوم للناس،
     * والملف القديم اللي مفيهوش المفتاح ده بيتستورد عادي (ناس صفر) — فمفيش ملف قديم بيبوظ.
     */
    const val PEOPLE_KEY = "aiPeople"

    /** بيبني نص التصدير من المخزن. */
    fun build(store: NovaStore, ts: Long): String {
        val keys = JSONObject()

        keys.put("aiNotes", rows(store, "notes") { r ->
            JSONObject().put("ts", r.number("ts")).put("text", r.text("text"))
        })

        keys.put("aiKb", rows(store, "kb") { r ->
            JSONObject().put("ts", r.number("ts")).put("t", r.text("title"))
                .put("x", r.text("body")).put("g", r.text("tags"))
        })

        keys.put("aiDec", rows(store, "decisions") { r ->
            JSONObject().put("ts", r.number("ts")).put("d", r.text("decision"))
                .put("r", r.text("reason")).put("p", r.text("project"))
        })

        keys.put("aiTasks", rows(store, "tasks") { r ->
            JSONObject().put("title", r.text("title")).put("p", r.number("priority"))
                .put("due", r.text("due")).put("done", r.number("done") == 1L)
        })

        keys.put("aiRoutines", rows(store, "routines") { r ->
            JSONObject().put("time", r.text("time_hhmm")).put("prompt", r.text("prompt"))
                .put("done", r.text("last_done_day"))
        })

        keys.put("aiTime", rows(store, "time_log") { r ->
            JSONObject().put("ts", r.number("ts")).put("act", r.text("activity"))
                .put("min", r.number("minutes"))
        })

        /* تسبيح: { "يوم|اسم": عدد } */
        val tasbeeh = JSONObject()
        for (r in store.readAll("tasbeeh")) {
            val day = r.text("day")
            val name = r.text("name")
            if (day.isEmpty() || name.isEmpty()) continue
            tasbeeh.put(day + "|" + name, r.number("count"))
        }
        keys.put("aiTasbeeh", tasbeeh.toString())

        keys.put("aiWird", rows(store, "wird") { r ->
            JSONObject().put("ts", r.number("ts")).put("d", r.text("day"))
                .put("item", r.text("item")).put("amt", r.text("amount"))
        })

        keys.put("aiHifz", rows(store, "hifz") { r ->
            JSONObject().put("ts", r.number("ts")).put("d", r.text("day"))
                .put("kind", r.text("kind")).put("e", r.text("entry"))
        })

        keys.put("aiMuh", rows(store, "muhasaba") { r ->
            JSONObject().put("d", r.text("day")).put("s", r.number("score"))
                .put("g", r.text("good")).put("i", r.text("improve"))
        })

        keys.put("aiHealth", rows(store, "health") { r ->
            JSONObject().put("ts", r.number("ts")).put("k", r.text("kind")).put("e", r.text("entry"))
        })

        keys.put("aiAssets", rows(store, "assets") { r ->
            JSONObject().put("n", r.text("name")).put("w", r.text("warranty_end"))
                .put("m", r.text("maintenance")).put("x", r.text("note"))
        })

        keys.put("aiLab", rows(store, "lab") { r ->
            JSONObject().put("ts", r.number("ts")).put("x", r.text("experiment"))
                .put("n", r.text("note")).put("v", r.text("value").toDoubleOrNull() ?: 0.0)
                .put("u", r.text("unit"))
        })

        keys.put("aiCards", rows(store, "cards") { r ->
            JSONObject().put("front", r.text("front")).put("back", r.text("back"))
                .put("deck", r.text("deck")).put("due", r.number("due_ts")).put("iv", r.number("iv"))
        })

        /* مشاريع: المشروع + مهامه + سجله (زي ما الاستيراد بيقرا بالظبط). */
        val projects = JSONArray()
        val tasksByProject = store.readAll("project_tasks").groupBy { it.number("project_id") }
        val logByProject = store.readAll("project_log").groupBy { it.number("project_id") }
        for (p in store.readAll("projects")) {
            val tasks = JSONArray()
            for (t in tasksByProject[p.id].orEmpty()) {
                tasks.put(JSONObject().put("t", t.text("text")).put("done", t.number("done") == 1L))
            }
            val log = JSONArray()
            for (l in logByProject[p.id].orEmpty()) {
                log.put(JSONObject().put("d", l.text("day")).put("e", l.text("entry")))
            }
            projects.put(
                JSONObject().put("name", p.text("name")).put("goal", p.text("goal"))
                    .put("created", p.number("created_ts")).put("tasks", tasks).put("log", log)
            )
        }
        keys.put("aiProjects", projects.toString())

        keys.put("aiCustomSkills", rows(store, "skills") { r ->
            JSONObject().put("name", r.text("name")).put("text", r.text("text"))
                .put("when", r.text("when_to_use"))
        })

        /* مفيش جدول ليهم عندنا: بيتكتبوا فاضيين، والاستيراد بيقول اسمهم لو لقى فيهم حاجة. */
        keys.put("aiPacks", "[]")
        keys.put("aiReminders", "[]")

        /* الناس والمناسبات في مفتاح واحد، عشان الاستيراد يربط المناسبة بصاحبها. من غير كده
           النسخة الاحتياطية بتشيل الناس اللي فا حفظهم، وده ضياع بيانات مش ميزة ناقصة. */
        keys.put(PEOPLE_KEY, people(store))

        return JSONObject().put("ts", ts).put("keys", keys).toString()
    }

    /**
     * `{"people":[…],"occasions":[…]}`, كل واحد برقمه عشان المناسبة تلاقي صاحبها وقت الاستيراد.
     * الأرقام دي أرقام المخزن اللي صدّر، ومش هي أرقام المخزن اللي هيستورد.
     */
    private fun people(store: NovaStore): String {
        val ppl = JSONArray()
        for (r in store.readAll("people")) {
            ppl.put(
                JSONObject().put("id", r.id).put("name", r.text("name")).put("relation", r.text("relation"))
                    .put("phone", r.text("phone")).put("note", r.text("note")).put("created_ts", r.number("created_ts"))
            )
        }
        val occ = JSONArray()
        for (r in store.readAll("occasions")) {
            occ.put(
                JSONObject().put("person_id", r.number("person_id")).put("kind", r.text("kind"))
                    .put("day", r.text("day")).put("note", r.text("note")).put("created_ts", r.number("created_ts"))
            )
        }
        return JSONObject().put("people", ppl).put("occasions", occ).toString()
    }

    /** المفاتيح اللي التصدير بيكتبها فعلًا — لازم تساوي [NovaStoreSchema.pageDataKeys].
     *  [PEOPLE_KEY] زيادة عليهم، ومش داخل الحساب ده عن قصد: ده مفتاح تطبيق مش مفتاح صفحة. */
    fun writtenKeys(): List<String> = NovaStoreSchema.pageDataKeys

    private fun rows(store: NovaStore, table: String, one: (StoreRecord) -> JSONObject): String {
        val a = JSONArray()
        for (r in store.readAll(table)) a.put(one(r))
        return a.toString()
    }

    /** اسم الملف في التنزيلات. */
    fun fileName(ts: Long): String = NovaExport.fileName(ts)

    /** هل النص اللي طلع كامل زي ما الاستيراد بيتوقع؟ */
    fun complete(json: String?): Boolean = NovaExport.isComplete(json)
}
