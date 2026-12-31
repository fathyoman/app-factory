package com.builder.htmlapp.localbrain

/**
 * A native generation that has not come back.
 *
 * The engine's own budget ends the *wait*; it does not stop the native call. So a timeout proves the
 * fault and nothing else: the worker may still be running, holding the engine and the heavy-model
 * slot. Nothing here frees a reservation or starts a second call (بيان، ٣١ ديسمبر).
 */
object StalledEngine {
    /**
     * How long past the engine's own budget a generation counts as hung rather than slow.
     *
     * مش رقم على المزاج: الشاشة نفسها بتستنى ١٦٠ ثانية (TEXTGEN_MS + BRAIN_LOAD_MS)، وميزانية
     * المحرك ١٢٠ ثانية. ٤٥ ثانية فوق ميزانية المحرك = ١٦٥ ثانية، يعني بعد ما الشاشة تكون سابت
     * الطلب. قبل كده أي توليد طويل شغال عادي مايتقالش عليه «علّق» (بيان: ممنوع false positive).
     */
    const val GRACE_MS = 45_000L

    fun stalled(startedAt: Long, now: Long, timeoutMs: Long, graceMs: Long = GRACE_MS): Boolean =
        startedAt > 0L && now - startedAt > timeoutMs + graceMs

    /** The sentence the screen shows the moment the hang is known — while the slot is still held. */
    fun message(waitedMs: Long): String {
        val secs = if (waitedMs > 0) waitedMs / 1000 else 0
        return "المحرك علّق: آخر رد شغال من " + secs + " ثانية من غير نتيجة. مش هبدأ رد تاني وهو ممكن يكون " +
            "لسه شغال، فالحجز فاضل مكانه. اقفل التطبيق وافتحه تاني — المحرك بيبدأ نضيف."
    }
}
