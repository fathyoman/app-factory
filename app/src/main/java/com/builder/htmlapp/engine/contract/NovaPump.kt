package com.builder.htmlapp.engine.contract

/**
 * The verifier's periodic pass, with one schedule and only one.
 *
 * The pass has to run while the page is hidden, so it cannot be driven by the page. It also has to
 * stop when nothing is open, and stop has to mean stop: a flag that says "not running" while the
 * timer keeps firing is how a second copy appears after a restart and doubles the passes.
 *
 * The scheduling itself is injected, so the rules below (one at a time, cancellable, restartable)
 * are tested off the phone with a fake scheduler instead of with wall-clock timing.
 */
class NovaPump(
    private val intervalMs: Long,
    private val schedule: (Runnable, Long) -> Handle,
    private val task: () -> Unit,
    /**
     * Whether the contract is on right now. The pump asks before every pass: a switch that turns the
     * contract off has to stop the component it switched off, not leave it writing a terminal state
     * for a promise it was in the middle of.
     */
    private val enabled: () -> Boolean = { true }
) {

    fun interface Handle { fun cancel() }

    private var handle: Handle? = null
    private var ticks = 0L

    /** Starts the pass. A second call while one is running does nothing. */
    @Synchronized
    fun start() {
        if (handle != null) return
        handle = schedule(Runnable { tick() }, intervalMs)
    }

    /** Stops it and cancels the schedule, so nothing fires afterwards. */
    @Synchronized
    fun stop() {
        val h = handle ?: return
        handle = null
        try { h.cancel() } catch (t: Throwable) { }
    }

    @Synchronized
    fun running(): Boolean = handle != null

    /** How many passes have run. For tests and diagnostics. */
    @Synchronized
    fun passes(): Long = ticks

    private fun tick() {
        /* Switched off: stop, and write nothing. The promise stays open and frozen, which is the
           only honest state a disabled component may leave it in. */
        if (!enabled()) { stop(); return }
        /* A pass that throws stops the pump. Whoever opens the next promise starts it again, and
           start() cannot create a second one. */
        ticks++
        try {
            task()
        } catch (t: Throwable) {
            stop()
        }
    }
}
