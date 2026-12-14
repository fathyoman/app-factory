package com.builder.htmlapp.localbrain

/**
 * Bounds native local inference to one submitted or running job. The model runtime does not always
 * support interruption, so freeing the UI's wait must not queue unbounded work behind that call.
 */
internal class LocalJobSlot {
    private val lock = Any()
    private var occupied = false
    private var startedAtMs = 0L

    fun tryAcquire(nowMs: Long = System.currentTimeMillis()): Boolean = synchronized(lock) {
        if (occupied) return@synchronized false
        occupied = true
        startedAtMs = nowMs
        true
    }

    fun release() = synchronized(lock) {
        occupied = false
        startedAtMs = 0L
    }

    fun isOccupied(): Boolean = synchronized(lock) { occupied }

    fun startedAtMillis(): Long = synchronized(lock) { startedAtMs }
}
