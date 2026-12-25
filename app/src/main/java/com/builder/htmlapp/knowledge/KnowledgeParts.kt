package com.builder.htmlapp.knowledge

import org.json.JSONObject

/**
 * مانيفست المكتبة الكبيرة: ٨٨ جزء على السيرفر، كل جزء بحجمه وبصمته، والملف المضغوط الكامل
 * ببصمته، وحجم الملف بعد الفك.
 *
 * ليه الملف ده لوحده: كل القرارات الحسابية (أي جزء بعد كده، المساحة المطلوبة، هل الأجزاء سليمة)
 * بتتقرا هنا من غير أندرويد ومن غير شبكة، فبتتست على الـJVM بحالات حقيقية (قطع، جزء بايظ، فجوة
 * في الترقيم) من غير أي تنزيل.
 *
 * اللي مش هنا: التنزيل نفسه، والواي فاي، وفك gzip. دول في KnowledgeDownloader.
 */
data class PartSpec(val n: Int, val bytes: Long, val sha256: String, val url: String)

data class PartsManifest(
    val version: Int,
    val totalBytes: Long,
    val sha256: String,
    val unpackedBytes: Long,
    val parts: List<PartSpec>
) {
    companion object {
        /**
         * المانيفست بييجي من مصدر خارجي، فأي شكل غلط بيرجّع null بدل ما يرمي استثناء.
         * الشروط: أجزاء ١..N بالظبط من غير فجوة ولا تكرار، كل جزء بحجم موجب وبصمة ٦٤ حرف
         * ورابط، ومجموع الأحجام لازم يساوي totalBytes لو مكتوب، والبصمة النهائية ٦٤ حرف.
         */
        fun parse(raw: String?): PartsManifest? {
            if (raw.isNullOrBlank()) return null
            return try {
                val o = JSONObject(raw)
                val arr = o.optJSONArray("parts") ?: return null
                if (arr.length() == 0) return null
                val parts = ArrayList<PartSpec>(arr.length())
                for (i in 0 until arr.length()) {
                    val p = arr.optJSONObject(i) ?: return null
                    val n = p.optInt("n", 0)
                    val bytes = p.optLong("bytes", 0)
                    val sha = p.optString("sha256", "").trim().lowercase()
                    val url = p.optString("url", "").trim()
                    if (n <= 0 || bytes <= 0 || sha.length != 64 || url.isEmpty()) return null
                    if (!url.startsWith("https://")) return null
                    parts.add(PartSpec(n, bytes, sha, url))
                }
                val sorted = parts.sortedBy { it.n }
                for ((idx, p) in sorted.withIndex()) {
                    if (p.n != idx + 1) return null
                }
                val total = sorted.sumOf { it.bytes }
                val declared = o.optLong("totalBytes", 0)
                if (declared > 0 && declared != total) return null
                val sha = o.optString("sha256", "").trim().lowercase()
                if (sha.length != 64) return null
                val unpacked = o.optLong("unpackedBytes", 0)
                if (unpacked <= 0) return null
                PartsManifest(o.optInt("version", 0), total, sha, unpacked, sorted)
            } catch (t: Throwable) {
                null
            }
        }
    }
}

object KnowledgeParts {
    /** هامش فوق (المضغوط + المفكوك): المساحة اللي بنطلبها قبل أول بايت. */
    const val MARGIN = 1.15

    /** الجزء اللي بعده الدور، بالترتيب. اللي حجمه أقل من المطلوب = لسه ناقص. */
    fun nextPart(m: PartsManifest, have: Map<Int, Long>): PartSpec? =
        m.parts.firstOrNull { (have[it.n] ?: 0L) < it.bytes }

    fun doneParts(m: PartsManifest, have: Map<Int, Long>): Int =
        m.parts.count { (have[it.n] ?: 0L) >= it.bytes }

    fun doneBytes(m: PartsManifest, have: Map<Int, Long>): Long =
        m.parts.sumOf { minOf(have[it.n] ?: 0L, it.bytes) }

    fun allDone(m: PartsManifest, have: Map<Int, Long>): Boolean =
        doneParts(m, have) == m.parts.size

    /**
     * المساحة المطلوبة: المضغوط كامل + المفكوك + هامش. بنطلبها قبل أول بايت لأن الفك محتاج
     * مكان الملف الكامل جنب المضغوط، والفشل في النص بيسيب المستخدم بلا مكتبة وبلا مساحة.
     */
    fun neededBytes(m: PartsManifest): Long =
        ((m.totalBytes + m.unpackedBytes) * MARGIN).toLong()

    fun canStart(free: Long, m: PartsManifest): Boolean = free >= neededBytes(m)

    fun shaMatches(want: String, got: String): Boolean {
        val w = want.trim().lowercase()
        val g = got.trim().lowercase()
        return w.length == 64 && g.length == 64 && w == g
    }

    /**
     * كل الأجزاء سليمة = المساحة مطابقة بالظبط والبصمة مطابقة. أي جزء ناقص أو بايظ = رفض كامل،
     * مفيش تركيب نصّي ومفيش استبدال للمكتبة الشغالة.
     */
    fun verified(m: PartsManifest, sizes: Map<Int, Long>, shas: Map<Int, String>): Boolean =
        m.parts.all { p -> (sizes[p.n] ?: -1L) == p.bytes && shaMatches(p.sha256, shas[p.n] ?: "") }

    /** نص الحالة اللي بيتعرض لفتحي: كام جزء، كام ميجا، وواقف ليه. */
    fun describe(m: PartsManifest, have: Map<Int, Long>, running: Boolean, why: String): String {
        val done = doneParts(m, have)
        val mb = doneBytes(m, have) / (1024.0 * 1024.0)
        val allMb = m.totalBytes / (1024.0 * 1024.0)
        val head = "المكتبة الكبيرة: $done من ${m.parts.size} جزء (" +
            String.format("%.0f", mb) + " من " + String.format("%.0f", allMb) + " ميجا)"
        if (why.isNotEmpty()) return "$head — واقف: $why"
        if (allDone(m, have)) return "$head — نزلت بالكامل"
        return if (running) "$head — بينزّل" else "$head — مش شغال"
    }
}
