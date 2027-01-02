package com.builder.htmlapp.engine.queue

import org.json.JSONObject

/**
 * الاقتران بدوسة واحدة: فا مش بيكتب كود.
 *
 * العقد اللي البوت بناه:
 *  ١) `POST /pair/start` من غير توكن →
 *     `{"ok":true,"pair_token":"…","deep_link":"https://t.me/<bot>?start=<pair_token>","expires_in":600,"poll":"GET /pair/status?pair_token=…"}`.
 *  ٢) التطبيق بيفتح [Ticket.deepLink]، وفا بيدوس Start، وتليجرام بيبعت `/start <pair_token>` بنفسه.
 *  ٣) التطبيق بيسأل `GET /pair/status?pair_token=…` كل [POLL_MS]:
 *     `{"ok":true,"pending":true}` لحد ما يبقى `{"ok":true,"token":"<48 hex>"}`، والتوكن ده هو توكن
 *     الجهاز وبيتخزن مشفّر زي ما هو.
 *     `404` توكن مش معروف، و`410` بعد ١٥ دقيقة — الاتنين بيوقفوا السؤال ويقولوا الحقيقة.
 *
 * كل اللي هنا عقد وقراءة، فبيتختبر على الـJVM. اللي بيفتح لينك تليجرام وبيعمل السؤال في الخلفية
 * هو [com.builder.htmlapp.engine.queue.OneTapPairingAndroid].
 */
class OneTapPairing(
    private val baseUrl: String,
    private val http: (method: String, url: String, body: String?) -> Pair<Int, String>
) {

    /** تذكرة الاقتران: التوكن المؤقت واللينك اللي بيتفتح. */
    data class Ticket(val pairToken: String, val deepLink: String, val expiresIn: Int)

    sealed class Started {
        data class Ok(val ticket: Ticket) : Started()
        data class Failed(val why: String) : Started()
    }

    sealed class Status {
        /** لسه مستني فا يدوس Start. */
        object Pending : Status()

        /** اتقرن: ده توكن الجهاز. */
        data class Bound(val token: String) : Status()

        /** التوكن المؤقت مش معروف عند البوت (404) — غالبًا قديم أو من جهاز تاني. */
        object Unknown : Status()

        /** انتهت صلاحية التوكن (410). */
        object Expired : Status()

        data class Failed(val why: String) : Status()
    }

    /** ١) تذكرة جديدة. مفيش توكن في الطلب بقصد: ده أول اتصال. */
    fun start(): Started {
        val (code, body) = http("POST", url("/pair/start"), "{}")
        val o = parse(body)
        if (code != 200 || o == null || !o.optBoolean("ok", false)) {
            return Started.Failed("pair/start " + code + (o?.optString("error", "")?.let { if (it.isEmpty()) "" else " (" + it + ")" } ?: ""))
        }
        val pairToken = o.optString("pair_token", "").trim()
        val deepLink = o.optString("deep_link", "").trim()
        if (pairToken.isEmpty()) return Started.Failed("مفيش pair_token في الرد")
        if (!isTelegramLink(deepLink)) return Started.Failed("لينك تليجرام مش سليم: " + deepLink)
        return Started.Ok(Ticket(pairToken, deepLink, o.optInt("expires_in", DEFAULT_EXPIRES)))
    }

    /** ٣) حالة التذكرة. */
    fun status(pairToken: String): Status {
        val t = pairToken.trim()
        if (t.isEmpty()) return Status.Unknown
        val (code, body) = http("GET", url("/pair/status", "pair_token=" + enc(t)), null)
        val o = parse(body)
        return when (code) {
            200 -> {
                if (o == null || !o.optBoolean("ok", false)) return Status.Failed("رد pair/status مش مفهوم")
                val token = o.optString("token", "").trim()
                if (token.isNotEmpty()) {
                    if (!looksLikeDeviceToken(token)) return Status.Failed("التوكن الراجع مش بالشكل المتوقع")
                    return Status.Bound(token)
                }
                if (o.optBoolean("pending", false)) return Status.Pending
                Status.Failed("رد pair/status من غير pending ولا token")
            }
            404 -> Status.Unknown
            410 -> Status.Expired
            0 -> Status.Failed("مفيش اتصال")
            else -> Status.Failed("pair/status " + code)
        }
    }

    private fun url(path: String, query: String = ""): String {
        val base = baseUrl.trimEnd('/') + path
        return if (query.isEmpty()) base else base + "?" + query
    }

    private fun parse(text: String): JSONObject? = try {
        JSONObject(text)
    } catch (t: Throwable) {
        null
    }

    private fun enc(s: String): String = try {
        java.net.URLEncoder.encode(s, "UTF-8")
    } catch (t: Throwable) {
        s
    }

    companion object {
        /** كل قد إيه بيسأل. البوت بيرد على طول، وفا بيدوس Start في ثواني. */
        const val POLL_MS = 2_000L

        /** لو الرد ماقالش حاجة، ده الافتراضي اللي العقد بيقوله. */
        const val DEFAULT_EXPIRES = 600

        /** لينك تليجرام بس: التطبيق بيفتح اللي البوت قاله، ومش أي لينك. */
        fun isTelegramLink(link: String): Boolean {
            val l = link.trim().lowercase()
            return l.startsWith("https://t.me/") || l.startsWith("https://telegram.me/")
        }

        /** توكن الجهاز ٤٨ حرف hex زي العقد؛ أي حاجة تانية مش بتتخزن. */
        fun looksLikeDeviceToken(token: String): Boolean {
            val t = token.trim()
            if (t.length < 32 || t.length > 128) return false
            return t.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
        }

        /** بنكمل سؤال؟ (بندق ولا فشل مؤقت = أيوه؛ اتقرن أو انتهى أو مش معروف = لأ). */
        fun keepPolling(s: Status): Boolean = s is Status.Pending || s is Status.Failed
    }
}
