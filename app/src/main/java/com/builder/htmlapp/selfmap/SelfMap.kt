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
        val names = { key: String ->
            array(key).map { it.optString("id") }.filter { it.isNotEmpty() }.joinToString("، ")
        }
        // كل شاشة بسطر وأزرارها تحتها: الموديل بيلاقي الحاجة بالشاشة، والنواة تفضل قصيرة.
        val screens = array("screens").joinToString("\n") { sc ->
            val b = sc.optJSONArray("buttons")
            val btns = (0 until (b?.length() ?: 0)).map { b!!.optString(it) }
            "شاشة " + sc.optString("label").ifEmpty { sc.optString("id") } + ": " +
                (if (btns.isEmpty()) "مفيش أزرار" else btns.take(12).joinToString("، ") + (if (btns.size > 12) " …" else ""))
        }
        val bounds = array("boundaries").map { it.optString("label") }.joinToString(" · ")
        val c = counts
        return listOf(
            "إنت " + id.optString("name") + ": " + id.optString("who"),
            "واجبك: " + duty,
            "الشاشات:\n" + screens,
            "جسور: " + names("bridges") + " | موديلات: " + names("models"),
            "اللي مش عندك: " + bounds,
            "الأرقام: " + c.optInt("screens") + " شاشة، " + c.optInt("buttons") + " زرار، " +
                c.optInt("bridges") + " جسر، " + c.optInt("permissions") + " صلاحية.",
            "لو حد سألك عن حاجة بعينها عندك ولا لأ، أو إزاي بتشتغل، استخدم أداة selfmap بدل التخمين."
        ).joinToString("\n")
    }

    /** One entry, by a word from its name or its description. Empty when nothing matches. */
    fun lookup(q: String): List<String> {
        val s = q.trim().lowercase()
        if (s.isEmpty()) return emptyList()
        val kinds = listOf(
            "شاشة" to "screens", "زرار" to "buttons", "جسر" to "bridges", "صلاحية" to "permissions",
            "إعداد" to "settings", "موديل" to "models", "حد" to "boundaries"
        )
        val out = ArrayList<String>()
        for ((label, key) in kinds) {
            for (it in array(key)) {
                val hay = (it.optString("id") + " " + it.optString("label") + " " + it.optString("handler") +
                    " " + it.optString("java") + " " + it.optString("because")).lowercase()
                if (hay.contains(s)) {
                    val because = it.optString("because")
                    out.add(label + ": " + (it.optString("label").ifEmpty { it.optString("id") }) +
                        " — " + it.optString("where") + (if (because.isNotEmpty()) " — $because" else ""))
                }
                if (out.size >= 8) return out
            }
        }
        return out
    }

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
