package com.builder.htmlapp.localbrain

import java.util.concurrent.atomic.AtomicBoolean

/**
 * Bounds native local inference to one submitted or running job. The model runtime does not always
 * support interruption, so freeing the UI's wait must not queue unbounded work behind that call.
 */
internal class LocalJobSlot {
    private val occupied = AtomicBoolean(false)

    fun tryAcquire(): Boolean = occupied.compareAndSet(false, true)

    fun release() {
        occupied.set(false)
    }

    fun isOccupied(): Boolean = occupied.get()
}
