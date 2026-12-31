package com.builder.htmlapp.localbrain

import java.util.LinkedHashSet

/**
 * كل تير فشل تحميله بالذاكرة في الجلسة، وقاعدة إعادة المحاولة المحدودة.
 *
 * الاستبعاد بيفضل طول الجلسة: تير وقع مرة مايتبناش تاني من نفسه، والرفض بيرجّع سبب حقيقي بدل ما
 * يفضل يحاول. اختيار المالك الصريح بيمسح الاستبعادات. وإعادة المحاولة بعد مهلة مش على الوقت بس:
 * لازم **تحسّن مقاس في الرام** (الرام الفاضية تكفي المطلوب)، وفي **سقف كلي** للمحاولات في الجلسة
 * ما بيتصفّرش لما تير جديد يقع — فمفيش حلقة تحميل (بيان، ٣١ ديسمبر).
 */
class OomExclusions(
    private val retryAfterMs: Long = DEFAULT_RETRY_AFTER_MS,
    private val maxRetries: Int = DEFAULT_MAX_RETRIES
) {
    private val lock = Any()
    private val tiers = LinkedHashSet<String>()
    private var refusedAt = 0L
    /** عدد المحاولات اللي اتعملت في الجلسة. `add` مابيصفّرش الرقم: السقف للجلسة كلها. */
    private var retries = 0

    fun add(tier: String) = synchronized(lock) {
        if (tier.isNotEmpty()) tiers.add(tier)
        /* تير جديد وقع: المهلة بتبدأ من الأول. السقف مابيتصفّرش — ده اللي بيمنع الحلقة. */
        refusedAt = 0L
    }

    fun contains(tier: String): Boolean = synchronized(lock) { tiers.contains(tier) }
    fun snapshot(): Set<String> = synchronized(lock) { LinkedHashSet(tiers) }
    fun size(): Int = synchronized(lock) { tiers.size }
    fun retriesUsed(): Int = synchronized(lock) { retries }

    /** المالك اختار بنفسه: قراره بيمسح الاستبعادات والسقف معاها. */
    fun clear() = synchronized(lock) {
        tiers.clear()
        refusedAt = 0L
        retries = 0
    }

    /** مفيش تير فضل: بنسجّل وقت الرفض عشان المحاولة تبقى بعد مهلة، مش على طول. */
    fun noteRefused(now: Long) = synchronized(lock) { refusedAt = now }

    /**
     * محاولة واحدة بعد المهلة، بشرطين: الرام الفاضية بقت تكفي [needBytes] (تحسّن مقاس، مش وقت
     * عدّى)، وعدد المحاولات في الجلسة أقل من [maxRetries]. بتمسح الاستبعادات عشان المحاولة تبقى
     * حقيقية، وبترجّع false في كل الحالات التانية — يعني مفيش حلقة تحميل.
     */
    fun retryDue(now: Long, freeRamBytes: Long, needBytes: Long): Boolean = synchronized(lock) {
        if (tiers.isEmpty() || retries >= maxRetries || refusedAt <= 0L || now - refusedAt <= retryAfterMs) {
            return@synchronized false
        }
        /* الرام مش مقروءة أو مش كفاية = مفيش تحسّن: المحاولة هتقع بنفس السبب. */
        if (freeRamBytes <= 0L || needBytes <= 0L || freeRamBytes < needBytes) return@synchronized false
        retries++
        tiers.clear()
        true
    }

    companion object {
        const val DEFAULT_RETRY_AFTER_MS = 90_000L
        const val DEFAULT_MAX_RETRIES = 3
    }
}
