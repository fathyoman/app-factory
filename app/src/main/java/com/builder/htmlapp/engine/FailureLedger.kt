package com.builder.htmlapp.engine

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * نوفا بتتعلم من شغلها هي (٢٤ ديسمبر).
 *
 * الفكرة الصغيرة: مش تدرّب موديل ومش تعدّل نفسها. بتسجّل **اللي فشل** بكود ثابت
 * (مش نص حر)، ولما نفس الكود يتكرر ٣ مرات في أسبوع، بتطلّع منه درس واحد قصير
 * يتقال للمستخدم ويتحفظ في الذاكرة كدرس — ومابيتقالش تاني لنفس الكود.
 *
 * ليه كود مش نص: النص الحر بيتغيّر كل مرة (وفيه كلام المستخدم)، والعدّ على نص
 * متغيّر ما بيدلّش على تكرار. الكود ثابت، فالتكرار حقيقي.
 *
 * الحدود:
 *  - مفيش أسرار: أي تفصيل شكله كارت/باسورد/OTP بيترفض من الأول.
 *  - محدود: [MAX] سجل، وأقدم واحد بيتشال. الملف بيتكتب atomic (tmp + rename).
 *  - الدرس ≤ [MAX_LESSON] حرف، وبيتحفظ غير مؤكَّد زي أي درس تاني.
 *  - ما بتغيّرش بوابة ولا صلاحية ولا قايمة مسموح. بتقول للمستخدم بس.
 */
class FailureLedger(
    private val dir: File,
    private val now: () -> Long = { System.currentTimeMillis() }
) {

    data class Hit(val code: String, val count: Int, val lastDetail: String, val lastAt: Long)

    private val file: File get() = File(dir, "failures.json")
    private val items = ArrayList<Row>()
    private var taught = HashSet<String>()

    private data class Row(val code: String, val detail: String, val at: Long)

    init { load() }

    /* ------------------------------------------------------------ التسجيل */

    /** بيسجّل فشل. نفس الكود بنفس التفصيل جوّه [DEDUPE] مابيتكررش. */
    @Synchronized
    fun record(code: String, detail: String, at: Long = now()): Boolean {
        val c = code.trim().lowercase()
        if (c.isEmpty()) return false
        val d = detail.trim().take(MAX_DETAIL)
        if (looksSecret(d)) return false
        val last = items.lastOrNull { it.code == c }
        if (last != null && last.detail == d && at - last.at < DEDUPE) return false
        items.add(Row(c, d, at))
        while (items.size > MAX) items.removeAt(0)
        save()
        return true
    }

    /* ------------------------------------------------------------ القرار */

    /** الأكواد اللي اتكررت [threshold] مرات في [window]. الأحدث الأول. */
    @Synchronized
    fun repeats(at: Long = now(), window: Long = WEEK, threshold: Int = THRESHOLD): List<Hit> {
        val since = at - window
        return items.filter { it.at >= since }
            .groupBy { it.code }
            .mapNotNull { (code, rows) ->
                if (rows.size < threshold) null
                else Hit(code, rows.size, rows.last().detail, rows.last().at)
            }
            .sortedByDescending { it.lastAt }
    }

    /** الدروس الجاهزة اللي لسه مااتقالتش. */
    @Synchronized
    fun lessons(at: Long = now()): List<String> =
        repeats(at).filter { it.code !in taught }.map { lessonFor(it) }

    /** بعد ما الدرس يتقال ويتحفظ: ما يتكررش لنفس الكود. */
    @Synchronized
    fun markTaught(code: String) {
        val c = code.trim().lowercase()
        if (c.isEmpty()) return
        taught.add(c)
        save()
    }

    /** نص الدرس. دالة نقية، ومفيهاش أي تفصيل حساس. */
    fun lessonFor(hit: Hit): String {
        val what = hit.lastDetail.take(120)
        return ("اتعلمت من غلطة اتكررت " + hit.count + " مرات (" + hit.code + "): " +
            (if (what.isEmpty()) "أحاول بطريقة تانية" else what)).take(MAX_LESSON)
    }

    fun all(): List<Hit> = items.groupBy { it.code }.map { (c, rows) ->
        Hit(c, rows.size, rows.last().detail, rows.last().at)
    }.sortedByDescending { it.lastAt }

    /* ------------------------------------------------------------ التخزين */

    private fun load() {
        items.clear(); taught.clear()
        if (!file.isFile) return
        try {
            val o = JSONObject(file.readText())
            val a = o.optJSONArray("rows") ?: JSONArray()
            for (i in 0 until a.length()) {
                val r = a.optJSONObject(i) ?: continue
                items.add(Row(r.optString("code"), r.optString("detail"), r.optLong("at")))
            }
            val t = o.optJSONArray("taught") ?: JSONArray()
            for (i in 0 until t.length()) taught.add(t.optString(i))
        } catch (e: Exception) {
            /* ملف تالف: بنبدأ نضيف. مفيش حاجة بتتخبّى — [all] هتبقى فاضية. */
            items.clear(); taught.clear()
        }
        while (items.size > MAX) items.removeAt(0)
    }

    private fun save() {
        try {
            dir.mkdirs()
            val o = JSONObject()
            val a = JSONArray()
            for (r in items) a.put(JSONObject().put("code", r.code).put("detail", r.detail).put("at", r.at))
            o.put("rows", a)
            val t = JSONArray()
            for (c in taught) t.put(c)
            o.put("taught", t)
            val tmp = File(dir, "failures.json.tmp")
            tmp.writeText(o.toString())
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        } catch (e: Exception) {
            /* الحفظ فشل: السجل في الرام لسه شغال، والملف زي ما هو. */
        }
    }

    private fun looksSecret(t: String): Boolean =
        Regex("\\d{12,19}").containsMatchIn(t) ||
            Regex("(كلمة السر|الباسورد|password|pin|otp|كود التحقق)", RegexOption.IGNORE_CASE).containsMatchIn(t)

    companion object {
        const val MAX = 300
        const val MAX_DETAIL = 200
        const val MAX_LESSON = 200
        const val THRESHOLD = 3
        const val DEDUPE = 10 * 60_000L
        const val WEEK = 7 * 86_400_000L
    }
}
