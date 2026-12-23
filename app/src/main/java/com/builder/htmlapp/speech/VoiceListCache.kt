package com.builder.htmlapp.speech

/**
 * The phone's speech lists (Arabic voices, installed engines), handed back without waiting.
 *
 * The caller is the WebView bridge, so a read that waits is a frozen screen. On 23 December
 * Settings hung until the app was force-closed: one open called the Arabic-voice list four times,
 * and each call waited on a latch for up to three seconds while the engine was queried on the UI
 * thread. Four of those is up to twelve seconds of a dead screen, and an engine that never answers
 * blocks the UI thread for good.
 *
 * Here the caller gets what is known right now — [empty] until the first read lands — and the read
 * runs on the worker the owner supplies, never on the caller's thread.
 *
 * @param read the real read; runs on the worker, may return null to mean "not ready yet"
 * @param worker runs one read off the caller's thread
 * @param empty what a caller sees before anything is known
 * @param clock milliseconds, for the recorded read time
 */
class VoiceListCache(
    private val read: () -> String?,
    private val worker: (Runnable) -> Unit,
    private val empty: String = "[]",
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    @Volatile private var cached: String? = null
    @Volatile private var running = false

    /** Reads that finished, whatever they returned. A test asserts on this, a person never sees it. */
    @Volatile var reads: Int = 0
        private set

    /** How long the last finished read took, or -1 before the first one. */
    @Volatile var lastReadMs: Long = -1L
        private set

    /** What is known now. Starts one background read when nothing is cached yet. */
    fun get(): String {
        val c = cached
        if (c != null) { return c }
        kick()
        return empty
    }

    /**
     * Start a read now, whatever is cached. The engine calls this the moment it reports ready, so
     * the list is there before the screen asks again.
     */
    fun refresh() { kick() }

    /** Forget what is cached: the engine changed, so a list's "on" flag is no longer the truth. */
    fun clear() { cached = null }

    /** The cached list without starting anything. */
    fun peek(): String = cached ?: empty

    /** Seed the cache with a list that came from somewhere else. Blank is ignored, never cached. */
    fun put(json: String?) {
        if (!json.isNullOrBlank()) { cached = json }
    }

    /** True while a read is in flight. */
    fun isRunning(): Boolean = running

    private fun kick() {
        if (running) { return }
        running = true
        worker(Runnable {
            try {
                val t0 = clock()
                val v = try { read() } catch (_: Throwable) { null }
                if (!v.isNullOrBlank()) { cached = v }
                lastReadMs = clock() - t0
            } finally {
                reads++
                running = false
            }
        })
    }
}
