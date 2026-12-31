package com.builder.htmlapp.localbrain

/**
 * Keeps the manager whose unload was deferred, so its cleanup cannot be lost.
 *
 * `unload()` on a manager with an active native generation is deferred: it returns while the engine is
 * still owned by that call. Dropping the last reference at that moment lost both the engine and the
 * heavy-model slot. This holder keeps the reference until the worker has finished, retries the cleanup
 * at the next load if it failed, and answers the two refusals: "hung" the moment the worker is late,
 * and "busy" before that (بيان، ٣١ ديسمبر).
 *
 * More than one manager can be retiring at the same time (a second load while the first worker is
 * still running). Holding only the last one dropped the earlier reference — the very leak this class
 * exists to stop — so every generating manager is kept, and none replaces a running one.
 */
class RetiringManager {
    private val lock = Any()
    private val kept = ArrayList<LocalBrainManager>()

    /** Keeps [m] when its unload was deferred, and lets it go when there is nothing left to clean. */
    fun hold(m: LocalBrainManager?) = synchronized(lock) {
        if (m == null) return@synchronized
        if (m.isGenerating) {
            if (kept.none { it === m }) kept.add(m)
        } else {
            kept.removeAll { it === m }
        }
    }

    /** The manager the screen names first, or null. */
    fun held(): LocalBrainManager? = synchronized(lock) { kept.firstOrNull() }

    /** Every manager still held, oldest first — no reference is dropped by a second hold. */
    fun heldAll(): List<LocalBrainManager> = synchronized(lock) { ArrayList(kept) }

    /**
     * Cleanup retry: every held manager whose worker has finished is unloaded and let go. Returns the
     * first one cleaned, or null when nothing was ready.
     */
    fun cleanupFinished(): LocalBrainManager? = synchronized(lock) {
        val done = kept.filter { !it.isGenerating }
        if (done.isEmpty()) return@synchronized null
        for (m in done) {
            m.unload()
            kept.removeAll { it === m }
        }
        done.first()
    }

    /** The held manager that has hung, if any — the one the "still running" line is about. */
    fun stalled(now: Long = System.nanoTime() / 1_000_000L): LocalBrainManager? =
        synchronized(lock) { kept.firstOrNull { it.isStalled(now) } }

    /** The refusal while a held worker may still be running, in words; null when nothing is held. */
    fun refusal(now: Long = System.nanoTime() / 1_000_000L): GenResult.Failed? = synchronized(lock) {
        val late = kept.firstOrNull { it.isStalled(now) }
        if (late != null) {
            return@synchronized GenResult.Failed(late.stalledMessage(now) ?: StalledEngine.message(0), FailureKind.ENGINE)
        }
        if (kept.any { it.isGenerating }) return@synchronized GenResult.Failed("busy with another reply", FailureKind.BUSY)
        null
    }

    /** True when a worker is held and has hung: the screen has to say so now. */
    fun hung(now: Long = System.nanoTime() / 1_000_000L): Boolean =
        synchronized(lock) { kept.any { it.isStalled(now) } }
}
