package com.builder.htmlapp.knowledge

import android.database.sqlite.SQLiteDatabase
import org.json.JSONObject

/**
 * بنك الردود الجاهزة: بيتسأل **قبل** البحث وقبل أي موديل.
 *
 * الرد الجاهز بيرجع في الحالات الثابتة بس. أي سؤال شخصي أو بيتغير مع الوقت
 * (ميعاد، سعر، حالة جهاز، «عندي») بيرجع `personal` والمسار بيكمل عادي — البنك
 * مايقررش في حاجة بتتغير.
 *
 * لو الرد مبني على كتاب، بيرجع معاه `source_item_id` و`source_passage_ord`
 * والاقتباس الحقيقي من الكتاب. ولو مالوش مصدر، `source` بيبقى null صريح:
 * ممنوع نخترع مصدر.
 *
 * المطابقة: تطبيع السؤال بنفس جدول البحث، بعدين تطابق حرفي، وبعده تشابه
 * كلمتين-كلمتين (dice) بشرط إن كل كلمة في السؤال موجودة في النمط — سؤال فيه
 * كلمة زيادة (شرط زيادة) بيروح للبحث مش للبنك.
 */
class CannedBank(private val store: KnowledgeStore) {

    companion object {
        const val THRESHOLD = 0.75
        const val MAX_ENTRIES = 4000
        /** كلمات معناها السؤال شخصي أو بيتغير: البنك مايردش. */
        private val VARIABLE = setOf(
            "النهارده", "النهاردة", "اليوم", "بكرة", "بكره", "امبارح", "دلوقتي", "الان",
            "الساعة", "معاد", "ميعاد", "امتى", "إمتى", "سعر", "بكام", "كام", "فلوس",
            "رصيد", "البطارية", "الشحن", "النت", "الشبكة", "الذاكرة", "المساحة", "الطقس",
            "عندي", "بتاعي", "بتاعتي", "موبايلي", "تليفوني", "حسابي", "رسايلي",
            "مكالماتي", "جهازي", "اعمل", "ابعت", "احجز", "اشتري", "فكرني", "نبهني", "وصلني"
        )
    }

    private class Entry(val nq: String, val reply: String, val itemId: Long?, val ord: Int?)

    private var cache: List<Entry>? = null
    private var cacheSize = -1

    private fun entries(): List<Entry> {
        val d = store.open() ?: return emptyList()
        val n = try {
            d.rawQuery("select count(*) from canned where kind='fixed'", null).use { c ->
                if (c.moveToFirst()) c.getInt(0) else 0
            }
        } catch (t: Throwable) { 0 }
        cache?.let { if (cacheSize == n) return it }
        val out = ArrayList<Entry>()
        try {
            d.rawQuery(
                "select normalized_question,reply,source_item_id,source_passage_ord from canned " +
                    "where kind='fixed' limit $MAX_ENTRIES", null
            ).use { c ->
                while (c.moveToNext()) {
                    out.add(Entry(c.getString(0) ?: "", c.getString(1) ?: "",
                        if (c.isNull(2)) null else c.getLong(2),
                        if (c.isNull(3)) null else c.getInt(3)))
                }
            }
        } catch (t: Throwable) { }
        cache = out
        cacheSize = n
        return out
    }

    fun isPersonal(question: String): Boolean {
        val toks = ArabicText.tokens(question)
        if (toks.isEmpty()) return true
        if (toks.any { it in VARIABLE }) return true
        val norm = ArabicText.normalize(question)
        return Regex("(عندي|بتاعي|بتاعتي|موبايلي|تليفوني|حسابي|رسايلي|جهازي)").containsMatchIn(norm)
    }

    private fun dice(a: List<String>, b: List<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val sa = a.toSet(); val sb = b.toSet()
        val inter = sa.count { it in sb }
        return 2.0 * inter / (sa.size + sb.size)
    }

    /** بيرجع JSON: {state: canned|personal|none, reply, source:{title,ord,quote}|null, score}. */
    fun match(question: String): JSONObject {
        val o = JSONObject()
        if (isPersonal(question)) { o.put("state", "personal"); return o }
        val nq = ArabicText.tokens(question)
        if (nq.isEmpty()) { o.put("state", "none"); return o }
        val joined = nq.joinToString(" ")
        val all = entries()
        for (e in all) {
            if (e.nq == joined) return hit(o, e, 1.0)
        }
        var best: Entry? = null
        var bestScore = 0.0
        for (e in all) {
            val pt = if (e.nq.isEmpty()) emptyList() else e.nq.split(" ")
            if (nq.any { it !in pt }) continue
            val s = dice(nq, pt)
            if (s > bestScore) { best = e; bestScore = s }
        }
        if (best != null && bestScore >= THRESHOLD) return hit(o, best, bestScore)
        o.put("state", "none").put("score", Math.round(bestScore * 1000) / 1000.0)
        return o
    }

    private fun hit(o: JSONObject, e: Entry, score: Double): JSONObject {
        o.put("state", "canned").put("reply", e.reply).put("score", Math.round(score * 1000) / 1000.0)
        if (e.itemId != null) {
            val src = store.source(e.itemId, e.ord)
            if (src != null) o.put("source", src)
        } else {
            o.put("source", JSONObject.NULL)
        }
        return o
    }
}
