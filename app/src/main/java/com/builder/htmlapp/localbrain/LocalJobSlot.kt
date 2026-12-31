package com.builder.htmlapp.localbrain

/**
 * The one native-work slot in the process, with an owner.
 *
 * Two bugs lived here. First, [release] had no owner: a worker that finished late could free the
 * slot a *newer* job had just taken, and then two native calls ran at once on the same model.
 * Second, a job that hung inside native code held the slot for the life of the process, so every
 * later question was answered "busy" and nothing ever ran again — the state a phone was found in.
 *
 * So: an acquisition carries an owner token, a release only frees the caller's own claim, and a
 * claim older than [maxHoldMs] is treated as wedged and taken over. The old worker keeps running
 * (native calls cannot be safely interrupted), but its result is dropped by the generation check
 * in NovaBrain, and it cannot free the new owner's slot when it finally returns.
 */
internal class LocalJobSlot(private val maxHoldMs: Long = 95_000L) {
    private val lock = Any()
    private var owner: Any? = null
    private var startedAtMs = 0L
    private var takeovers = 0

    /** Acquires the slot for [token]; false while a live claim is held by someone else. */
    fun tryAcquire(token: Any, nowMs: Long = System.currentTimeMillis()): Boolean = synchronized(lock) {
        val held = owner
        if (held != null) {
            val age = nowMs - startedAtMs
            if (age in 0..maxHoldMs) return@synchronized false
            /* Older than any wait the page has: the holder is wedged, not slow. */
            takeovers++
        }
        owner = token
        startedAtMs = nowMs
        true
    }

    /** Frees the slot only when [token] is the current owner. A late worker cannot free a newer claim. */
    fun release(token: Any) = synchronized(lock) {
        if (owner === token) {
            owner = null
            startedAtMs = 0L
            try { (lock as java.lang.Object).notifyAll() } catch (_: Throwable) {}
        }
    }

    /**
     * Acquires with a **bounded** wait, for the case the page abandoned a job: the decode already
     * inside native code cannot be interrupted, so the slot stays held until the worker returns —
     * usually a moment later. A bounded wait turns «مشغول» into «هينفع بعد لحظة» without ever
     * running two native calls on the same model (which is what this slot exists to prevent).
     */
    fun tryAcquireWithin(
        token: Any,
        waitMs: Long,
        nowMs: () -> Long = { System.currentTimeMillis() }
    ): Boolean {
        if (tryAcquire(token, nowMs())) return true
        val deadline = nowMs() + waitMs.coerceAtLeast(0L)
        synchronized(lock) {
            while (true) {
                val held = owner
                if (held === null) {
                    owner = token
                    startedAtMs = nowMs()
                    return true
                }
                /* ٣١ ديسمبر: نفس استيلاء tryAcquire بالعمر. من غير السطر ده، المسار اللي بيتاخد
                   بعد أي قطع ماكانش بيقدر يستولي على حجز أقدم من maxHoldMs، فنداء native اتعلق
                   كان بيسدّ المحرك للأبد بدل ما يتحسب «واقف مش بطيء». */
                if (nowMs() - startedAtMs > maxHoldMs) {
                    takeovers++
                    owner = token
                    startedAtMs = nowMs()
                    return true
                }
                    owner = token
                    startedAtMs = nowMs()
                    return true
                }
                val remaining = deadline - nowMs()
                if (remaining <= 0L) return false
                try { (lock as java.lang.Object).wait(remaining) } catch (_: InterruptedException) { return false }
            }
        }
    }

    fun isOccupied(): Boolean = synchronized(lock) { owner != null }

    fun startedAtMillis(): Long = synchronized(lock) { startedAtMs }

    fun isWedged(nowMs: Long = System.currentTimeMillis()): Boolean = synchronized(lock) {
        owner != null && (nowMs - startedAtMs) > maxHoldMs
    }

    /** How many claims were taken over from a wedged holder. Read by the diagnostic report. */
    fun takeoverCount(): Int = synchronized(lock) { takeovers }
}
