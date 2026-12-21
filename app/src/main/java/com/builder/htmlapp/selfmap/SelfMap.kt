package com.builder.htmlapp.selfmap

import android.content.Context
import org.json.JSONObject

/**
 * The map of what Nova has, read from the file the build generates (ai-agent/selfmap.json, shipped
 * beside the page). Nothing here is written by hand: the file comes from scripts/gen-selfmap.mjs,
 * which reads the page, the activity, the manifest and the asset list, and a build step fails when
 * the file and the code disagree.
 *
 * The kernel is the short part that goes in the prompt every time: who she is, what she owes, the
 * names she has, and the list of what she does not have. The rest is looked up on demand, because the
 * local model cannot hold the whole map.
 */
class SelfMap private constructor(private val json: JSONObject) {

    val counts: JSONObject get() = json.optJSONObject("counts") ?: JSONObject()

    private fun identity(): JSONObject = json.optJSONObject("identity") ?: JSONObject()

    private fun array(name: String): List<JSONObject> {
        val a = json.optJSONArray(name) ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    }

    /** The lines that always ride along with the prompt. Empty when the map is not there. */
    fun kernel(): String {
        if (json.length() == 0) return ""
        val id = identity()
        if (id.length() == 0) return ""
        val duty = (0 until (id.optJSONArray("duty")?.length() ?: 0))
            .map { id.getJSONArray("duty").optString(it) }.joinToString(" · ")
        val bounds = array("boundaries").map { it.optString("short").ifEmpty { it.optString("id") } }
            .take(4).joinToString(" · ")
        val c = counts
        /* النواة قصيرة عن قصد: ١٨٤ توكن بالـtokenizer بتاع Qwen3. مفيش أسماء شاشات ولا أزرار هنا —
           دول في أداة selfmap. كل توكن هنا بيتخصم من الرد على التليفون. */
        return listOf(
            "إنت " + id.optString("name") + ": " + id.optString("who") + " اتعملت لفتحي.",
            "واجبك: " + duty,
            "مش عندك: " + bounds,
            "عندك " + c.optInt("screens") + " شاشة، " + c.optInt("buttons") + " زرار، " +
                c.optInt("bridges") + " جسر، " + c.optInt("permissions") + " صلاحية.",
            "أداة selfmap ترجّع تفاصيل أي شاشة أو زرار أو جسر أو إعداد. لو «مش في الخريطة» قول مش عندي."
        ).joinToString("\n")
    }

    /**
     * One entry, by a word from its name, its description, or a hand-written Egyptian synonym
     * (the map carries them in `keys`). Falls back to the three nearest entries when nothing matches
     * exactly, so a question in plain Egyptian is not answered with "not in the map" about something
     * she has. Empty only when nothing overlaps at all.
     */
    fun lookup(q: String): List<String> {
        val s = norm(q)
        if (s.isEmpty()) return emptyList()
        val kinds = listOf(
            "شاشة" to "screens", "زرار" to "buttons", "جسر" to "bridges", "صلاحية" to "permissions",
            "إعداد" to "settings", "موديل" to "models", "حد" to "boundaries"
        )
        val stop = setOf("عندك", "فين", "ايه", "مين", "اللي", "هو", "هي", "في", "من", "علي", "عن", "و", "ده", "دي", "مش", "غير", "ازاي")
        val words = s.split(' ').filter { it.length >= 2 && it !in stop }.distinct()
        if (words.isEmpty()) return emptyList()
        val scores = ArrayList<Int>()
        val lines = ArrayList<String>()
        val kindKeys = ArrayList<String>()
        for ((label, key) in kinds) {
            for (it in array(key)) {
                val keys = (0 until (it.optJSONArray("keys")?.length() ?: 0))
                    .joinToString(" ") { i -> it.optJSONArray("keys")!!.optString(i) }
                val hay = norm(
                    it.optString("id") + " " + it.optString("label") + " " + it.optString("handler") +
                        " " + it.optString("java") + " " + it.optString("because") + " " + keys
                )
                val hayWords = hay.split(' ').toSet()
                var score = 0
                for (w in words) {
                    if (hayWords.contains(w)) { score += 2; continue }
                    if (w.length >= 4) {
                        for (h in hayWords) {
                            if (h.length >= 4 && (h.contains(w) || w.contains(h))) { score += 1; break }
                        }
                    }
                }
                if (score > 0) {
                    val because = it.optString("because")
                    scores.add(score)
                    kindKeys.add(key)
                    lines.add(
                        label + ": " + it.optString("label").ifEmpty { it.optString("id") } +
                            " — " + it.optString("where") + (if (because.isNotEmpty()) " — $because" else "")
                    )
                }
            }
        }
        if (scores.isEmpty()) return emptyList()
        val best = scores.maxOrNull() ?: 0
        /* الحدود الأول: سؤال عن حاجة مش عندها جوابه الحد بنصه، مش أقرب زرار. */
        val order = (0 until scores.size).sortedWith(
            compareByDescending<Int> { if (kindKeys[it] == "boundaries") 1 else 0 }.thenByDescending { scores[it] }
        )
        val out = ArrayList<String>()
        for (i in order) {
            if (best >= 2 && scores[i] < best) continue
            val line = lines[i]
            if (out.contains(line)) continue
            out.add(line)
            if (out.size >= 3) break
        }
        return out
    }

    /** The same normalisation the page uses: no diacritics, one shape for alef/ya/ta, punctuation out. */
    private fun norm(t: String): String = t.lowercase()
        .replace(Regex("[\\u064B-\\u0652\\u0670\\u0640]"), "")
        .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ٱ', 'ا')
        .replace('ى', 'ي').replace('ة', 'ه').replace('ؤ', 'و').replace('ئ', 'ي')
        .replace(Regex("[\\u060C\\u061B\\u061F\\u066A-\\u066D\\u06D4]"), " ")
        .replace(Regex("[^0-9a-z\\u0600-\\u06FF]+"), " ")
        .trim()

    companion object {
        const val ASSET = "www/selfmap.json"

        fun load(context: Context): SelfMap = try {
            val text = context.assets.open(ASSET).use { it.readBytes().toString(Charsets.UTF_8) }
            SelfMap(JSONObject(text))
        } catch (t: Throwable) {
            SelfMap(JSONObject())
        }
    }
}
