package com.builder.htmlapp.localbrain

/**
 * Keeps the manager whose unload was deferred, so its cleanup cannot be lost.
 *
 * `unload()` on a manager with an active native generation is deferred: it returns while the engine is
 * still owned by that call. Dropping the last reference at that moment lost both the engine and the
 * heavy-model slot. This holder keeps the reference until the worker has finished, retries the cleanup
 * at the next load if it failed, and answers the two refusals: "hung" the moment the worker is late,
 * and "busy" before that (بيان، ٣١ ديسمبر).
 */
class RetiringManager {
    private val lock = Any()
    private var kept: LocalBrainManager? = null

    /** Keeps [m] when its unload was deferred, and lets it go when there is nothing left to clean. */
    fun hold(m: LocalBrainManager?) = synchronized(lock) {
        if (m != null && m.isGenerating) kept = m
        else if (kept === m) kept = null
    }

    fun held(): LocalBrainManager? = synchronized(lock) { kept }

    /**
     * Cleanup retry: the worker has finished, so unload again and let go. Returns the manager that was
     * cleaned, or null when nothing was ready.
     */
    fun cleanupFinished(): LocalBrainManager? = synchronized(lock) {
        val m = kept ?: return@synchronized null
        if (m.isGenerating) return@synchronized null
        m.unload()
        kept = null
        m
    }

    /** The refusal while the held worker may still be running, in words; null when nothing is held. */
    fun refusal(now: Long = System.nanoTime() / 1_000_000L): GenResult.Failed? = synchronized(lock) {
        val m = kept ?: return@synchronized null
        val msg = m.stalledMessage(now)
        when {
            msg != null -> GenResult.Failed(msg, FailureKind.ENGINE)
            m.isGenerating -> GenResult.Failed("busy with another reply", FailureKind.BUSY)
            else -> null
        }
    }

    /** True when a worker is held and has hung: the screen has to say so now. */
    fun hung(now: Long = System.nanoTime() / 1_000_000L): Boolean =
        synchronized(lock) { kept?.isStalled(now) == true }
}
