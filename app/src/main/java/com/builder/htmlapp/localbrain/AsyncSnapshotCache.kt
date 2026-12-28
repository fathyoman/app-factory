package com.builder.htmlapp.localbrain

import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Serves the last known status immediately and refreshes expensive probes off the caller thread.
 * A WebView JavaScript bridge call blocks the renderer until it returns, so status builders must
 * never perform filesystem, RAM, or model-manager probes on that call path.
 */
class AsyncSnapshotCache<T>(
    private val executor: Executor,
    private val ttlMillis: Long,
    initial: T,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val build: () -> T,
    private val onFailure: (Throwable) -> T
) {
    @Volatile private var snapshot: T = initial
    @Volatile private var updatedAt: Long = Long.MIN_VALUE
    private val refreshPending = AtomicBoolean(false)
    private val invalidation = AtomicLong(0L)

    init { require(ttlMillis >= 0L) }

    /** Returns immediately; a stale snapshot is preferable to freezing the UI for a fresh probe. */
    fun get(): T {
        refreshIfNeeded()
        return snapshot
    }

    /** Requests a fresh snapshot after a model choice, unload, or install-state transition. */
    fun invalidate() {
        invalidation.incrementAndGet()
        updatedAt = Long.MIN_VALUE
        refreshIfNeeded()
    }

    private fun refreshIfNeeded() {
        val now = clock()
        val age = now - updatedAt
        if (updatedAt != Long.MIN_VALUE && age >= 0L && age < ttlMillis) return
        if (!refreshPending.compareAndSet(false, true)) return
        val ticket = invalidation.get()
        try {
            executor.execute {
                try {
                    val fresh = try { build() } catch (t: Throwable) { onFailure(t) }
                    if (ticket == invalidation.get()) {
                        snapshot = fresh
                        updatedAt = clock()
                    } else {
                        // The selection changed while the probe ran; do not publish stale state.
                        updatedAt = Long.MIN_VALUE
                    }
                } finally {
                    refreshPending.set(false)
                    if (updatedAt == Long.MIN_VALUE && invalidation.get() != ticket) refreshIfNeeded()
                }
            }
        } catch (t: Throwable) {
            snapshot = onFailure(t)
            updatedAt = clock()
            refreshPending.set(false)
        }
    }
}
