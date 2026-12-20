package com.builder.htmlapp.engine

/**
 * One job at a time, and the newest one wins when that is the right answer.
 *
 * Two bridges needed this and neither had it. A second tap on download started a second writer on
 * the same `.part` file, and a second speak started a second audio track while the first was still
 * writing, with the shared stop flag reset by the newer call — so "stop" could stop nothing.
 *
 * Two policies, because the two are not the same question:
 *  - [tryStart] refuses the newcomer (a download must not run twice), and [finish] lets the next one
 *    in only when the current one is done.
 *  - [startPreempting] always starts, and invalidates whatever ran before it, so the older loop sees
 *    [isCurrent] false and stops writing.
 */
class JobGate(private val name: String) {

    private val busy = java.util.concurrent.atomic.AtomicBoolean(false)
    private val generation = java.util.concurrent.atomic.AtomicLong(0L)

    /** True when this call took the gate. False means a job is already running. */
    fun tryStart(): Boolean = busy.compareAndSet(false, true)

    fun finish() { busy.set(false) }

    fun running(): Boolean = busy.get()

    /** Starts a job that replaces any earlier one. The returned token is what [isCurrent] checks. */
    fun startPreempting(): Long {
        busy.set(true)
        return generation.incrementAndGet()
    }

    fun isCurrent(token: Long): Boolean = generation.get() == token && busy.get()

    /** Invalidates the running job without waiting for it to notice. */
    fun cancel() {
        generation.incrementAndGet()
        busy.set(false)
    }

    override fun toString(): String = name + " running=" + busy.get() + " gen=" + generation.get()
}
