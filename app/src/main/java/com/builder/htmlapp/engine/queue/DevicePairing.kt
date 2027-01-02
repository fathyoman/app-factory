package com.builder.htmlapp.engine.queue

import com.builder.htmlapp.engine.keys.RawPrefs
import com.builder.htmlapp.engine.keys.SecretBox

/**
 * اقتران الموبايل ببوت تليجرام، وتخزين توكن الجهاز.
 *
 * التوكن سر: بيتخزن مشفّر بمفتاح جوّه Android Keystore ([SecretBox])، واللي في الـprefs هو
 * النص المشفّر بس. فتح التطبيق على جهاز تاني مش بيفتح التوكن، ومسح بيانات التطبيق بيمسحه.
 *
 * الكود نفسه (اللي بيتبعت في تليجرام) بيتحوّل عند البوت لتوكن الجهاز — التطبيق مابيخترعش توكن،
 * بياخده من /pair.
 */
class DevicePairing(
    private val prefs: RawPrefs,
    private val box: SecretBox,
    private val client: (baseUrl: String, token: String) -> CommandQueueClient
) {

    data class State(val baseUrl: String, val paired: Boolean, val why: String)

    fun baseUrl(): String {
        val b = prefs.get(KEY_BASE)?.trim().orEmpty()
        return if (b.startsWith("http://") || b.startsWith("https://")) b.trimEnd('/') else BASE
    }

    fun state(): State {
        val base = baseUrl()
        val sealed = prefs.get(KEY_TOKEN)
        if (sealed.isNullOrBlank()) return State(base, false, "مفيش اقتران")
        val t = try {
            box.open(sealed)
        } catch (e: Throwable) {
            null
        }
        if (t.isNullOrBlank()) return State(base, false, "التوكن المحفوظ مافتحش (مفتاح الجهاز اتغيّر) — اقترن تاني")
        return State(base, true, "")
    }

    fun token(): String? {
        val sealed = prefs.get(KEY_TOKEN) ?: return null
        val t = try {
            box.open(sealed)
        } catch (e: Throwable) {
            null
        }
        return if (t.isNullOrBlank()) null else t
    }

    fun queueClient(): CommandQueueClient? {
        val t = token() ?: return null
        return client(baseUrl(), t)
    }

    /** عنوان السوكت: نفس البوت، نفس التوكن، على wss. */
    fun socketUrl(): String? {
        val t = token() ?: return null
        val base = baseUrl()
        val ws = when {
            base.startsWith("https://") -> "wss://" + base.removePrefix("https://")
            base.startsWith("http://") -> "ws://" + base.removePrefix("http://")
            else -> return null
        }
        return ws.trimEnd('/') + "/device/socket?token=" + enc(t)
    }

    /** نتيجة الاقتران، بالكلام اللي بيتقال لصاحبه. النجاح هو اللي بيحفظ التوكن. */
    fun pair(code: String): String {
        val c = code.trim()
        if (c.isEmpty()) return "مفيش كود. الكود اللي البوت بيبعته في تليجرام هو اللي بيقرن."
        val r = try {
            client(baseUrl(), "").pair(c)
        } catch (t: Throwable) {
            return "الاقتران ماخلصش: " + (t.message ?: t.javaClass.simpleName)
        }
        return when (r) {
            is CommandQueueClient.Paired.Ok -> {
                try {
                    prefs.put(KEY_TOKEN, box.seal(r.token))
                    "اتقرن. الأوامر اللي بتبعتها في تليجرام هتتنفّذ هنا، والرد هيرجع هناك."
                } catch (t: Throwable) {
                    /* مش بنحفظ توكن باين لو التشفير وقع: السكوت هنا معناه سر مكتوب بالعادي. */
                    "الاقتران نجح بس التوكن ماحفظش مشفّر (" + (t.message ?: t.javaClass.simpleName) +
                        ")، فمش هيتحفظ. جرّب تاني."
                }
            }
            is CommandQueueClient.Paired.Refused -> "الكود غلط أو انتهت صلاحيته. اطلب كود جديد من البوت."
            is CommandQueueClient.Paired.Failed -> "الاقتران ماخلصش: " + r.reason
        }
    }

    /**
     * توكن جاهز جه من `/pair/status` (اقتران الدوسة الواحدة): بيتخزن مشفّر بنفس الطريقة بالظبط.
     * بيرجع false لو التشفير وقع — السكوت هنا معناه سر مكتوب بالعادي.
     */
    fun storeToken(token: String): Boolean {
        val t = token.trim()
        if (t.isEmpty()) return false
        return try {
            prefs.put(KEY_TOKEN, box.seal(t))
            true
        } catch (e: Throwable) {
            false
        }
    }

    fun forget(): String {
        prefs.remove(KEY_TOKEN)
        return "اتفصل. التوكن اتمسح من الموبايل، والأوامر مش هتوصل تاني لحد ما تقرن من جديد."
    }

    companion object {
        const val PREFS = "nova_queue"
        const val KEY_BASE = "base"
        const val KEY_TOKEN = "token"

        /** عنوان البوت. بيتغيّر من الـprefs لو اتغيّر يوم، والافتراضي هو اللي شغال. */
        const val BASE = "https://nova-bot.nova-fathy1995.workers.dev"

        /** مفتاح Keystore خاص بالتوكن: مش نفس مفتاح مفاتيح الموديلات، فمسح واحد مايمسحش التاني. */
        const val ALIAS = "nova_queue_token"

        private fun enc(s: String): String = try {
            java.net.URLEncoder.encode(s, "UTF-8")
        } catch (t: Throwable) {
            s
        }
    }
}
