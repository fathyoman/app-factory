package com.builder.htmlapp.engine

import org.json.JSONArray
import org.json.JSONObject

/**
 * شكل ذات نوفا: وقائع بس. **مفيش قرار هنا عن قصد.**
 *
 * كل السلوك (إيه اللي بيتحفظ، إيه اللي بيترفض، الوعد المفتوح، الحدود) في
 * `ai-agent/nova-state.js`، لأن ده اللي بيتختبر بـ`node --test` في أي مكان. الكوتلن بيحوّل
 * الشكل لـJSON ويرجّعه، و[بيحفظه][NovaSelfStore]. لو حطّينا قاعدة هنا كمان، يبقى فيه مكانين
 * للقاعدة وواحد منهم مالوش اختبار بيشتغل.
 *
 * الحقول كلها أزمنة حقيقية (millis) أو نص قصير. مفيش حقل محسوب، ومفيش مشاعر.
 */
object NovaSelf {

    /** نفس حدود `nova-state.js`. لو اتغيرت في مكان، الاختبار بيقول. */
    const val MAX_MOMENTS = 12
    const val MAX_TEXT = 140

    data class Moment(val at: Long, val kind: String, val text: String)

    data class Snapshot(
        val firstMetAt: Long = 0L,
        val lastSeenAt: Long = 0L,
        val lastUserAt: Long = 0L,
        val lastSpokeAt: Long = 0L,
        val openCount: Int = 0,
        val personaRevision: String = "",
        val moments: List<Moment> = emptyList()
    )

    fun empty(): Snapshot = Snapshot()

    /** ملف ناقص أو مش مقروء = ذات فاضية، مش استثناء يوقّع التطبيق. */
    fun parse(json: String?): Snapshot {
        if (json.isNullOrBlank()) return empty()
        return try {
            val o = JSONObject(json)
            val arr = o.optJSONArray("moments")
            val moments = ArrayList<Moment>()
            if (arr != null) for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                val text = e.optString("text", "").trim()
                if (text.isEmpty()) continue
                moments.add(Moment(e.optLong("at", 0L), e.optString("kind", "note"), text))
            }
            Snapshot(
                firstMetAt = o.optLong("first_met_at", 0L),
                lastSeenAt = o.optLong("last_seen_at", 0L),
                lastUserAt = o.optLong("last_user_at", 0L),
                lastSpokeAt = o.optLong("last_spoke_at", 0L),
                openCount = o.optInt("open_count", 0),
                personaRevision = o.optString("persona_revision", "").take(40),
                moments = moments.takeLast(MAX_MOMENTS)
            )
        } catch (t: Throwable) {
            empty()
        }
    }

    fun toJson(s: Snapshot): String = try {
        val o = JSONObject()
        o.put("first_met_at", s.firstMetAt)
        o.put("last_seen_at", s.lastSeenAt)
        o.put("last_user_at", s.lastUserAt)
        o.put("last_spoke_at", s.lastSpokeAt)
        o.put("open_count", s.openCount)
        o.put("persona_revision", s.personaRevision)
        val a = JSONArray()
        for (m in s.moments.takeLast(MAX_MOMENTS)) {
            a.put(JSONObject().put("at", m.at).put("kind", m.kind).put("text", m.text.take(MAX_TEXT)))
        }
        o.put("moments", a)
        o.toString()
    } catch (t: Throwable) {
        "{}"
    }
}
