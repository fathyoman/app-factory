package com.builder.htmlapp.nativeui

import org.json.JSONArray
import org.json.JSONObject

/**
 * مفاتيح المهارات والمهارات اللي فا عملها بنفسه — القرارات بس، من غير أندرويد، عشان التست يقيسها.
 *
 * القاعدة اللي بتحمي من الكدب: مفيش مفاتيح بتتخترع. لو الصفحة مااتقريتش، الشاشة بتقول إن دي
 * الافتراضية (نفس SKSTART اللي في الصفحة) بدل ما تدّعي إنها اختياره هو.
 */
data class CustomSkill(val id: String, val name: String, val text: String)

object SkillsFlags {

    /**
     * الافتراضي: نفس قايمة بداية المهارات اللي في موديول الوكيل بتاع الواجهة القديمة، بالحرف.
     * دي بذرة الصفحة نفسها، مش تخمين — ولو اتغيّرت هناك، دي لازم تتغيّر معاها.
     */
    val SEED: List<String> = listOf(
        "masry", "translator", "reader", "research", "planner", "writenote2", "rememberpref",
        "debug", "simple", "linksafe", "n_sum", "n_proof", "n_fact", "n_eli5",
    )

    /** أقصى عدد مهارات خاصة، زي الصفحة: ٣٠. */
    const val MAX_CUSTOM = 30

    fun defaultOn(): Set<String> = LinkedHashSet(SEED)

    fun parseEnabled(json: String?): Set<String> {
        if (json.isNullOrBlank()) return defaultOn()
        return try {
            val arr = JSONArray(json)
            val out = LinkedHashSet<String>(arr.length())
            for (i in 0 until arr.length()) {
                val id = arr.optString(i).trim()
                if (id.isNotEmpty()) out.add(id)
            }
            out
        } catch (_: Throwable) {
            defaultOn()
        }
    }

    fun encodeEnabled(ids: Set<String>): String {
        val arr = JSONArray()
        for (id in ids) arr.put(id)
        return arr.toString()
    }

    fun toggle(enabled: Set<String>, id: String): Set<String> {
        val out = LinkedHashSet(enabled)
        if (!out.remove(id)) out.add(id)
        return out
    }

    fun isOn(enabled: Set<String>, id: String): Boolean = id in enabled

    fun parseCustom(json: String?): List<CustomSkill> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            val out = ArrayList<CustomSkill>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                val name = o.optString("name").trim()
                val text = o.optString("text")
                if (id.isEmpty() || name.isEmpty()) continue
                out.add(CustomSkill(id, name, text))
            }
            out
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun encodeCustom(list: List<CustomSkill>): String {
        val arr = JSONArray()
        for (c in list) {
            val o = JSONObject()
            o.put("id", c.id)
            o.put("name", c.name)
            o.put("text", c.text)
            arr.put(o)
        }
        return arr.toString()
    }

    /** اسم المهارة اللي فا بيكتبها: مش فاضي، ومش أطول من ٤٠ حرف. */
    fun cleanName(raw: String): String? {
        val n = raw.trim().replace("\n", " ")
        if (n.isEmpty() || n.length > 40) return null
        return n
    }

    fun cleanText(raw: String): String? {
        val t = raw.trim()
        if (t.isEmpty()) return null
        return t.take(2500)
    }

    fun customId(now: Long): String = "c_" + now

    /** آخر ٣٠ بس، زي الصفحة: `CSK.slice(-30)`. */
    fun capCustom(list: List<CustomSkill>): List<CustomSkill> =
        if (list.size <= MAX_CUSTOM) list else list.subList(list.size - MAX_CUSTOM, list.size)
}
