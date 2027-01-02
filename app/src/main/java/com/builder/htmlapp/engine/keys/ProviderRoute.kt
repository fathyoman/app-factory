package com.builder.htmlapp.engine.keys

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale

/** نوع الفشل اللي المزوّد رجّعه. */
enum class Failure { NONE, AUTH, QUOTA, TRANSIENT }

/** رد مزوّد واحد قبل أي تصنيف. [code] = كود HTTP، و[retryAfter] هيدر `Retry-After` زي ما جه. */
data class CallResult(val ok: Boolean, val text: String, val code: Int, val retryAfter: String? = null)

/** اللي الطلب طلع منه: نص الرد، مين رد، وكام نداء اتعملوا. */
data class RouteResult(val ok: Boolean, val text: String, val providerId: String, val attempts: Int)

/**
 * تصنيف ردود المزوّدين. الفرق بين 401 و429 هو الفرق بين «المفتاح غلط» و«استنى شوية» — قبل كده
 * الاتنين كانوا نفس الجملة، فالاختيار بين المزوّدين كان أعمى.
 */
object ProviderError {

    fun classify(code: Int): Failure = when {
        code in 200..299 -> Failure.NONE
        code == 401 || code == 403 -> Failure.AUTH
        code == 429 -> Failure.QUOTA
        else -> Failure.TRANSIENT
    }

    /**
     * مدة الانتظار من هيدر `Retry-After`: ثواني، أو تاريخ HTTP. أي حاجة مش مفهومة بترجع
     * [fallbackMs] — مفيش انتظار عشوائي ومفيش صفر.
     */
    fun retryAfterMs(header: String?, now: Long, fallbackMs: Long): Long {
        val v = header?.trim().orEmpty()
        if (v.isEmpty()) return fallbackMs
        val secs = v.toLongOrNull()
        if (secs != null) return (secs * 1000L).coerceIn(0L, MAX_WAIT_MS)
        val at = try {
            SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).parse(v)?.time
        } catch (t: Throwable) {
            null
        }
        if (at == null) return fallbackMs
        return (at - now).coerceIn(0L, MAX_WAIT_MS)
    }

    /** أطول انتظار معقول: ساعة. أطول من كده معناه إن المزوّد ده مش هيرجع النهاردة. */
    const val MAX_WAIT_MS = 3_600_000L

    /** الانتظار المتزايد بعد كل فشل متكرر: ٦٠ ثانية، وبعدها الضعف، لحد ساعة. */
    fun backoffMs(fails: Int): Long {
        val n = fails.coerceIn(0, 6)
        return (60_000L shl n).coerceAtMost(MAX_WAIT_MS)
    }
}

/** حالة مزوّد واحدة: فشل متتالي، امتى يرجع، وكام نداء النهاردة. */
data class ProviderHealth(
    val fails: Int = 0,
    val retryAtMs: Long = 0L,
    val day: String = "",
    val callsToday: Int = 0
)

/**
 * الحالة محفوظة على القرص: من غيرها إعادة تشغيل التطبيق بترجع تضرب مزوّد قال «استنى ١٠ دقايق»
 * من أول وجديد.
 */
class ProviderHealthStore(private val prefs: RawPrefs) {

    fun get(id: String): ProviderHealth {
        val raw = prefs.get(PREFS_KEY) ?: return ProviderHealth()
        return try {
            val o = JSONObject(raw).optJSONObject(id) ?: return ProviderHealth()
            ProviderHealth(
                fails = o.optInt("fails", 0),
                retryAtMs = o.optLong("retryAt", 0L),
                day = o.optString("day", ""),
                callsToday = o.optInt("calls", 0)
            )
        } catch (t: Throwable) {
            ProviderHealth()
        }
    }

    fun put(id: String, h: ProviderHealth) {
        val all = try {
            JSONObject(prefs.get(PREFS_KEY) ?: "{}")
        } catch (t: Throwable) {
            JSONObject()
        }
        all.put(
            id,
            JSONObject().put("fails", h.fails).put("retryAt", h.retryAtMs).put("day", h.day).put("calls", h.callsToday)
        )
        prefs.put(PREFS_KEY, all.toString())
    }

    fun cooling(id: String, now: Long): Boolean = get(id).retryAtMs > now

    /** نجاح: الفشل بيتصفّر، والعداد اليومي بيزيد (وبيتصفّر مع يوم جديد). */
    fun success(id: String, now: Long): ProviderHealth {
        val old = get(id)
        val h = ProviderHealth(fails = 0, retryAtMs = 0L, day = day(now), callsToday = if (old.day == day(now)) old.callsToday + 1 else 1)
        put(id, h)
        return h
    }

    /** فشل: عدّاد الفشل بيزيد، ومدة الانتظار بتتحسب من [waitMs]. */
    fun failed(id: String, now: Long, waitMs: Long): ProviderHealth {
        val old = get(id)
        val h = old.copy(fails = old.fails + 1, retryAtMs = now + waitMs, day = day(now))
        put(id, h)
        return h
    }

    companion object {
        const val PREFS_KEY = "provider_health"

        fun day(now: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date(now))
    }
}

/**
 * ترتيب المزوّدين للطلب الواحد.
 *
 * قاعدتان مش بينفكوا: الوضع بدون نت أو سياق حساس = **محلي بس** (فشل مقفول، مش رجوع لبعيد)،
 * والمزوّد اللي قال «استنى» بيتخطى لحد ما وقته ييجي.
 */
class CandidateRouter(private val vault: KeyVault, private val health: ProviderHealthStore, private val now: () -> Long) {

    fun all(): List<ProviderKey> = vault.load().filter { it.usable }.sortedBy { it.priority }

    /** المزوّدين اللي ينفع نبعتها دلوقتي، بالترتيب. */
    fun candidates(offline: Boolean, privacyBlocked: Boolean): List<ProviderKey> {
        val usable = all()
        if (offline || privacyBlocked) return usable.filter { isLocal(it) }
        val t = now()
        return usable.filter { !health.cooling(it.id, t) }
    }

    /** السيرفر المحلي على نفس الجهاز أو الشبكة: ده اللي بيشتغل والنت مقفول. */
    fun isLocal(k: ProviderKey): Boolean {
        val u = k.baseUrl.lowercase()
        return k.id == ID_LOCAL || u.contains("127.0.0.1") || u.contains("localhost") || u.contains("0.0.0.0") || u.contains("10.0.2.2")
    }

    companion object {
        const val ID_LOCAL = "local"
    }
}

/**
 * النداء: بيجرّب المزوّدين بالترتيب، وبيتصرف حسب نوع الفشل.
 *
 * - 401/403: المفتاح غلط → المزوّد بيتقفل، وبنكمّل على اللي بعده.
 * - 429: كوتة → بنستنى المدة اللي المزوّد قالها (أو انتظار متزايد)، وبعدها اللي بعده.
 * - 5xx/شبكة: محاولة واحدة زيادة لنفس المزوّد، وبعدها اللي بعده.
 * - نجاح: الفشل بيتصفّر، والرد بيرجع مع اسم اللي رد.
 *
 * ومفيش مزوّد بيتنادى أكتر من مرتين في الطلب الواحد.
 */
class ProviderCaller(
    private val vault: KeyVault,
    private val router: CandidateRouter,
    private val health: ProviderHealthStore,
    private val now: () -> Long,
    private val call: (ProviderKey) -> CallResult
) {

    fun run(offline: Boolean, privacyBlocked: Boolean): RouteResult {
        val t = now()
        val usable = router.all()
        if (offline || privacyBlocked) {
            val local = usable.filter { router.isLocal(it) }
            if (local.isEmpty()) {
                return RouteResult(false, "الوضع بدون نت شغال، ومفيش موديل محلي متاح. مفيش أي اتصال خارجي اتعمل.", "", 0)
            }
            return tryEach(local, t)
        }
        val ready = usable.filter { !health.cooling(it.id, t) }
        if (ready.isEmpty()) return RouteResult(false, waitingMessage(usable, t), "", 0)
        return tryEach(ready, t)
    }

    private fun tryEach(list: List<ProviderKey>, t: Long): RouteResult {
        var attempts = 0
        for (k in list) {
            var tries = 0
            while (tries < MAX_TRIES_PER_PROVIDER) {
                tries++
                attempts++
                val r = try {
                    call(k)
                } catch (e: Throwable) {
                    CallResult(false, "", 0)
                }
                when (ProviderError.classify(r.code)) {
                    Failure.NONE -> {
                        if (r.ok && r.text.isNotBlank()) {
                            health.success(k.id, t)
                            return RouteResult(true, r.text, k.id, attempts)
                        }
                        /* 2xx بنص فاضي مش رد: مفيش حاجة نقولها للمستخدم، فبنكمّل على اللي بعده. */
                        health.failed(k.id, t, ProviderError.backoffMs(health.get(k.id).fails))
                    }
                    Failure.AUTH -> {
                        disable(k.id)
                        health.failed(k.id, t, ProviderError.MAX_WAIT_MS)
                        break
                    }
                    Failure.QUOTA -> {
                        val wait = ProviderError.retryAfterMs(r.retryAfter, t, ProviderError.backoffMs(health.get(k.id).fails))
                        health.failed(k.id, t, wait)
                        break
                    }
                    Failure.TRANSIENT -> {
                        health.failed(k.id, t, ProviderError.backoffMs(health.get(k.id).fails))
                        if (tries >= MAX_TRIES_PER_PROVIDER) break
                        continue
                    }
                }
                break
            }
        }
        return RouteResult(false, waitingMessage(router.all(), t), "", attempts)
    }

    /** المفتاح اللي رفضه المزوّد بيتقفل — وبيفضل في السجل عشان فا يشوفه ويغيّره. */
    private fun disable(id: String) {
        val all = vault.load()
        if (all.none { it.id == id && it.enabled }) return
        vault.save(all.map { if (it.id == id) it.copy(enabled = false) else it })
    }

    /** كل المزوّدين مستنيين: بنقول مين وامتى، مش «خطأ من مزوّد النموذج». */
    fun waitingMessage(usable: List<ProviderKey>, t: Long): String {
        if (usable.isEmpty()) return "مفيش مزوّد متظبط. ضيف مفتاح من الإعدادات، أو خلّي الموديل المحلي شغال."
        val f = SimpleDateFormat("HH:mm", Locale.US)
        val parts = usable.map { k ->
            val left = health.get(k.id).retryAtMs - t
            if (left <= 0) k.label + " جاهز" else k.label + " مستني لحد " + f.format(java.util.Date(health.get(k.id).retryAtMs))
        }
        return "مفيش مزوّد رد: " + parts.joinToString(" · ") + "."
    }

    companion object {
        /** أقصى عدد نداءات لمزوّد واحد في الطلب: محاولة وواحدة زيادة للفشل المؤقت. */
        const val MAX_TRIES_PER_PROVIDER = 2
    }
}
