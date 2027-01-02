package com.builder.htmlapp.engine.chat

import com.builder.htmlapp.engine.keys.RawPrefs
import org.json.JSONArray
import org.json.JSONObject

/** نص الشخصية زي ما البوت بيبعته. */
data class RemotePersona(
    val version: String,
    val persona: String,
    val notes: List<String>,
    val passageRules: String
)

/**
 * `GET /persona` — نفس نص الشخصية اللي تليجرام و/chat بيستخدموه.
 *
 * ليه: التطبيق كان بيرد محليًا بنصه هو (`assets/persona.json`)، فالصوت المحلي والرد البعيد
 * ممكن يتكلموا بجملتين مختلفتين عن نفس الشخص. القاعدة اللي فا قررها: مفيش شخصية مكتوبة في
 * التطبيق — البوت هو المصدر، والتطبيق بيسأل ويحتفظ.
 *
 * الشكل: `{"ok":true,"version":"nova-persona-1","persona":"<نص كامل>","notes":[…],"passage_rules":"…"}`.
 */
class PersonaClient(
    private val baseUrl: String,
    private val token: String,
    private val http: (method: String, url: String, body: String?) -> Pair<Int, String>
) {

    fun fetch(): RemotePersona? {
        if (token.isBlank()) return null
        val url = baseUrl.trimEnd('/') + "/persona?token=" + enc(token)
        val (code, body) = http("GET", url, null)
        if (code != 200) return null
        val o = try {
            JSONObject(body)
        } catch (t: Throwable) {
            return null
        }
        if (!o.optBoolean("ok", false)) return null
        val text = o.optString("persona", "").trim()
        if (text.isEmpty()) return null
        val notes = ArrayList<String>()
        val arr: JSONArray? = o.optJSONArray("notes")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val n = arr.optString(i, "").trim()
                if (n.isNotEmpty()) notes.add(n)
            }
        }
        return RemotePersona(
            version = o.optString("version", "").trim(),
            persona = text,
            notes = notes,
            passageRules = o.optString("passage_rules", "").trim()
        )
    }

    private fun enc(s: String): String = try {
        java.net.URLEncoder.encode(s, "UTF-8")
    } catch (t: Throwable) {
        s
    }
}

/**
 * الشخصية المحفوظة على الموبايل: النص ونسخته.
 *
 * التحديث بيتقرر بالنسخة: لو البوت رجّع نفس النسخة، النص مابيتكتبش تاني (توفير كتابة على القرص
 * ومنع إعادة بناء البرومبت من غير سبب). ولو النسخة اتغيّرت، النص بيتستبدل كله.
 */
class PersonaCache(private val prefs: RawPrefs, private val key: String = KEY) {

    data class Cached(val version: String, val persona: String, val passageRules: String)

    fun current(): Cached? {
        val raw = prefs.get(key) ?: return null
        val o = try {
            JSONObject(raw)
        } catch (t: Throwable) {
            return null
        }
        val text = o.optString("persona", "").trim()
        if (text.isEmpty()) return null
        return Cached(o.optString("version", ""), text, o.optString("passage_rules", ""))
    }

    /** بيرجّع true لو النص اللي على الجهاز اتغيّر فعلًا. */
    fun store(p: RemotePersona): Boolean {
        if (p.persona.isBlank()) return false
        val before = current()
        if (before != null && before.version == p.version && before.persona == p.persona) return false
        val o = JSONObject()
            .put("version", p.version)
            .put("persona", p.persona)
            .put("passage_rules", p.passageRules)
        prefs.put(key, o.toString())
        return true
    }

    companion object {
        const val KEY = "persona_remote"
    }
}

/** مين اللي بيتكلم: نص البوت لو موجود، وإلا نص التطبيق. مفيش دمج: نص واحد. */
object PersonaPick {
    fun pick(remote: String?, local: String): String {
        val r = remote?.trim().orEmpty()
        return if (r.isNotEmpty()) r else local.trim()
    }
}
