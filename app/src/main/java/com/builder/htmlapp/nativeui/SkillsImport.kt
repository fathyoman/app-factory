package com.builder.htmlapp.nativeui

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * نسخ مفاتيح المهارات من الصفحة لمرة واحدة.
 *
 * القاعدة اللي بتحمي من الضياع: الصفحة ما بتتغيّرش هنا خالص — القراية بس. والنسخ ما بيحصلش إلا
 * لو الاتنين اتقروا صح؛ لو واحد منهم بايظ، مفيش حاجة بتتكتب ومفيش علامة «اتنقل» — فالمرة الجاية
 * بيحاول تاني بدل ما يقول لفا إن مفاتيحه اتنقلت وهي ما اتنقلتش.
 */
object SkillsImport {

    /** اللي بيتنسخ: المفاتيح الشغالة، والمهارات اللي عملها بنفسه. */
    data class Payload(val enabled: Set<String>, val custom: List<CustomSkill>)

    /**
     * قراية رد الصفحة. `null` معناها «مفيش حاجة صالحة» — مش «فاضي»: الفرق مهم، لأن الفاضي
     * لو اتكتب هيقفل كل المهارات.
     */
    fun parse(packsJson: String?, customJson: String?): Payload? {
        val packs = packsJson?.trim()
        if (packs.isNullOrEmpty()) return null
        val enabled = LinkedHashSet<String>()
        try {
            val o = JSONObject(packs)
            val keys = o.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                if (o.optBoolean(k, false)) enabled.add(k)
            }
        } catch (_: Throwable) {
            return null
        }
        val custom = ArrayList<CustomSkill>()
        val c = customJson?.trim()
        if (!c.isNullOrEmpty()) {
            try {
                val arr = JSONArray(c)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    val name = o.optString("name").trim()
                    if (id.isEmpty() || name.isEmpty()) continue
                    custom.add(CustomSkill(id, name, o.optString("text")))
                }
            } catch (_: Throwable) {
                /* المهارات الخاصة بايظة = مفيش نسخ خالص: نص نسخ أسوأ من مفيش نسخ. */
                return null
            }
        }
        return Payload(enabled, SkillsFlags.capCustom(custom))
    }

    /** الرد اللي الصفحة بتستلمه: قصير، وبيقول الحقيقة (اتنقل / اتنقل قبل كده / مافيش حاجة صالحة). */
    fun result(status: Status, enabled: Int, custom: Int): String = when (status) {
        Status.IMPORTED -> "ok:$enabled:$custom"
        Status.ALREADY -> "already"
        Status.NOTHING -> "nothing"
        Status.UNREADABLE -> "unreadable"
    }

    enum class Status { IMPORTED, ALREADY, NOTHING, UNREADABLE }

    /** أول سطر من نص المهارة، بحد أقصى سطر «امتى» في الكتالوج. */
    fun firstLine(text: String): String =
        text.trim().lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(120) ?: ""

    /**
     * النسخ نفسه: بيتنادى من جسر الصفحة. بيرجّع نص الحالة اللي فوق.
     * مفيش كتابة إلا بعد قراية صالحة، وعلامة «اتنقل» بتتكتب بعد الكتابة بس.
     */
    fun importFrom(ctx: Context, packsJson: String?, customJson: String?): String {
        val store = SkillsStore(ctx)
        if (store.imported()) return result(Status.ALREADY, 0, 0)
        val payload = parse(packsJson, customJson) ?: return result(Status.NOTHING, 0, 0)
        if (payload.enabled.isEmpty() && payload.custom.isEmpty()) return result(Status.NOTHING, 0, 0)
        store.setEnabled(payload.enabled)
        /* مهارات الصفحة بتتكتب في مجلد المهارات نفسه (SkillWriter)، فبتدخل الكتالوج زي أي مهارة.
           سطر «امتى» بيتاخد من أول سطر في نصه هو — مش مكتوب من عندنا. */
        var saved = 0
        for (c in payload.custom) {
            val whenLine = firstLine(c.text)
            if (whenLine.isBlank()) continue
            val r = try { store.addCustom(c.name, whenLine, c.text) } catch (_: Throwable) { false to "" }
            if (r.first) saved++
        }
        store.markImported()
        return result(Status.IMPORTED, payload.enabled.size, saved)
    }
}
