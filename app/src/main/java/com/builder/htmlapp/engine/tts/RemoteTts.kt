package com.builder.htmlapp.engine.tts

import org.json.JSONObject

/**
 * صوت البوت: نفس الصوت اللي فا بيسمعه في تليجرام.
 *
 * العقد اللي البوت بناه:
 *  - `GET /voice/current?token=…` → `{"ok":true,"voice":"ar-SY-AmanyNeural","rate":96,"format":"audio/mpeg",
 *    "sample_rate":24000,"engine":"edge","max_chars":1200}`.
 *  - `POST /tts` بـ`{"token":"…","text":"…"}` → 200 وجسمه **بايتات صوت** (audio/mpeg)، مش JSON.
 *    الصوت مش في الطلب: السيرفر بيستخدم الصوت المختار عنده، فالاسم المخزّن للعرض وكشف التغيير بس.
 *    400 نص فاضي أو أطول من السقف، 403 توكن مرفوض.
 *
 * اللي هنا العقد بس، فبيتختبر على الـJVM ببايتات حقيقية. الاتصال في
 * [com.builder.htmlapp.engine.queue.QueueHttp] — وبدالة بترجّع ByteArray، لأن فكّ الصوت كنص
 * UTF-8 بيخرّبه.
 */
class RemoteTtsClient(
    private val baseUrl: String,
    private val token: String,
    private val http: (method: String, url: String, body: String?) -> Pair<Int, ByteArray>
) {

    /** إعدادات الصوت الحالي عند البوت. */
    data class Voice(val name: String, val rate: Int, val format: String, val sampleRate: Int, val maxChars: Int)

    sealed class Speech {
        /** بايتات الصوت. [format] زي ما البوت بيقوله (audio/mpeg). */
        class Audio(val bytes: ByteArray, val format: String) : Speech()

        /** مفيش صوت، والسبب بالكلام. [tooLong] معناه: قصّ النص على السقف وقسّمه. */
        data class Failed(val why: String, val tooLong: Boolean = false, val unauthorized: Boolean = false) : Speech()
    }

    /** الصوت الحالي، أو null لو مش قادر أقراه. الاسم بيتخزّن عند المتصل. */
    fun voice(): Voice? {
        if (token.isBlank()) return null
        val (code, body) = http("GET", url("/voice/current", "token=" + enc(token)), null)
        if (code != 200) return null
        val o = parse(body) ?: return null
        if (!o.optBoolean("ok", false)) return null
        val name = o.optString("voice", "").trim()
        if (name.isEmpty()) return null
        return Voice(
            name = name,
            rate = o.optInt("rate", 0),
            format = o.optString("format", FORMAT).trim().ifEmpty { FORMAT },
            sampleRate = o.optInt("sample_rate", 0),
            maxChars = if (o.optInt("max_chars", 0) > 0) o.optInt("max_chars", DEFAULT_MAX) else DEFAULT_MAX
        )
    }

    /** الصوت لنص واحد. النص الأطول من [maxChars] بيترفض مع `tooLong` — التقسيم عند المتصل. */
    fun speak(text: String, maxChars: Int = DEFAULT_MAX): Speech {
        val said = text.trim()
        if (said.isEmpty()) return Speech.Failed("مفيش نص أتكلم بيه")
        val cap = if (maxChars > 0) maxChars else DEFAULT_MAX
        if (said.length > cap) {
            return Speech.Failed("النص أطول من " + cap + " حرف (" + said.length + ")", tooLong = true)
        }
        if (token.isBlank()) return Speech.Failed("مفيش توكن", unauthorized = true)
        val body = JSONObject().put("token", token).put("text", said).toString()
        val (code, bytes) = http("POST", url("/tts"), body)
        return when (code) {
            200 -> if (bytes.isEmpty()) Speech.Failed("الصوت رجع فاضي") else Speech.Audio(bytes, FORMAT)
            400 -> Speech.Failed(errorOf(bytes).ifEmpty { "نص فاضي" }, tooLong = said.length >= cap)
            403 -> Speech.Failed("توكن مرفوض", unauthorized = true)
            0 -> Speech.Failed("مفيش اتصال")
            else -> Speech.Failed("tts " + code + errorOf(bytes))
        }
    }

    private fun url(path: String, query: String = ""): String {
        val base = baseUrl.trimEnd('/') + path
        return if (query.isEmpty()) base else base + "?" + query
    }

    private fun parse(bytes: ByteArray): JSONObject? = try {
        JSONObject(String(bytes, Charsets.UTF_8))
    } catch (t: Throwable) {
        null
    }

    private fun errorOf(bytes: ByteArray): String {
        val o = parse(bytes) ?: return ""
        val e = o.optString("error", "").trim()
        return if (e.isEmpty()) "" else " (" + e + ")"
    }

    private fun enc(s: String): String = try {
        java.net.URLEncoder.encode(s, "UTF-8")
    } catch (t: Throwable) {
        s
    }

    companion object {
        const val FORMAT = "audio/mpeg"

        /** سقف البوت. بيتحدّث من `/voice/current` لو قال رقم تاني. */
        const val DEFAULT_MAX = 1200
    }
}
