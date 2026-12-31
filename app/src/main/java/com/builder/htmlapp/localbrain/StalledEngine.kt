package com.builder.htmlapp.localbrain

/**
 * A native generation that has not come back.
 *
 * The engine's own budget ends the *wait*; it does not stop the native call. So a timeout proves the
 * fault and nothing else: the worker may still be running, holding the engine and the heavy-model
 * slot. Nothing here frees a reservation or starts a second call (بيان، ٣١ ديسمبر).
 */
object StalledEngine {
    /** How long past its own budget a generation counts as hung rather than slow. */
    const val GRACE_MS = 15_000L

    fun stalled(startedAt: Long, now: Long, timeoutMs: Long, graceMs: Long = GRACE_MS): Boolean =
        startedAt > 0L && now - startedAt > timeoutMs + graceMs

    /** The sentence the screen shows the moment the hang is known — while the slot is still held. */
    fun message(waitedMs: Long): String {
        val secs = if (waitedMs > 0) waitedMs / 1000 else 0
        return "المحرك علّق: آخر رد شغال من " + secs + " ثانية من غير نتيجة. مش هبدأ رد تاني وهو ممكن يكون " +
            "لسه شغال، فالحجز فاضل مكانه. اقفل التطبيق وافتحه تاني — المحرك بيبدأ نضيف."
    }
}
