package com.builder.htmlapp.localbrain

import java.util.LinkedHashSet

/**
 * كل تير فشل تحميله بالذاكرة في الجلسة، وقاعدة إعادة المحاولة المحدودة.
 *
 * الاستبعاد بيفضل طول الجلسة: تير وقع مرة مايتبناش تاني من نفسه، والرفض بيرجّع سبب حقيقي بدل ما
 * يفضل يحاول. اختيار المالك الصريح بيمسح الاستبعادات. وإذا الذاكرة اتحسنت بعد مهلة، فيه محاولة
 * **واحدة** كل مهلة — مش حلقة تحميل (بيان، ٣١ ديسمبر).
 */
class OomExclusions(private val retryAfterMs: Long = DEFAULT_RETRY_AFTER_MS) {
    private val lock = Any()
    private val tiers = LinkedHashSet<String>()
    private var refusedAt = 0L
    private var retried = false

    fun add(tier: String) = synchronized(lock) {
        if (tier.isNotEmpty()) tiers.add(tier)
        /* تير جديد وقع: المهلة بتبدأ من الأول، والمحاولة المحدودة بترجع متاحة. */
        refusedAt = 0L
        retried = false
    }

    fun contains(tier: String): Boolean = synchronized(lock) { tiers.contains(tier) }
    fun snapshot(): Set<String> = synchronized(lock) { LinkedHashSet(tiers) }
    fun size(): Int = synchronized(lock) { tiers.size }

    /** المالك اختار بنفسه: قراره بيمسح الاستبعادات. */
    fun clear() = synchronized(lock) {
        tiers.clear()
        refusedAt = 0L
        retried = false
    }

    /** مفيش تير فضل: بنسجّل وقت الرفض عشان المحاولة تبقى بعد مهلة، مش على طول. */
    fun noteRefused(now: Long) = synchronized(lock) { refusedAt = now }

    /**
     * محاولة واحدة كل مهلة. بترجّع true مرة واحدة بس، وبتمسح الاستبعادات — فمفيش حلقة تحميل.
     */
    fun retryDue(now: Long): Boolean = synchronized(lock) {
        if (tiers.isEmpty() || retried || refusedAt <= 0L || now - refusedAt <= retryAfterMs) {
            return@synchronized false
        }
        retried = true
        tiers.clear()
        true
    }

    companion object { const val DEFAULT_RETRY_AFTER_MS = 90_000L }
}
