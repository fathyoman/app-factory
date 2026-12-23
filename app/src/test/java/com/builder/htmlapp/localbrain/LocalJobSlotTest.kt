package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

class LocalJobSlotTest {
    @Test
    fun a_second_job_is_refused_until_the_native_call_releases_its_slot() {
        val slot = LocalJobSlot()
        val first = Any()
        assertTrue(slot.tryAcquire(first, 1234L))
        assertTrue(slot.isOccupied())
        assertEquals(1234L, slot.startedAtMillis())
        assertFalse(slot.tryAcquire(Any(), 1300L))

        slot.release(first)

        assertFalse(slot.isOccupied())
        assertEquals(0L, slot.startedAtMillis())
        assertTrue(slot.tryAcquire(Any(), 2000L))
    }

    @Test
    fun concurrent_requests_cannot_claim_the_same_native_slot() {
        val slot = LocalJobSlot()
        val ready = CountDownLatch(12)
        val start = CountDownLatch(1)
        val winners = AtomicInteger()
        val threads = (0 until 12).map {
            Thread {
                ready.countDown()
                start.await()
                if (slot.tryAcquire(Any())) winners.incrementAndGet()
            }.apply { start() }
        }
        ready.await()
        start.countDown()
        threads.forEach { it.join() }

        assertEquals(1, winners.get())
        assertTrue(slot.isOccupied())
    }

    @Test
    fun a_late_worker_cannot_free_the_slot_a_newer_job_holds() {
        val slot = LocalJobSlot()
        val old = Any()
        val fresh = Any()
        assertTrue(slot.tryAcquire(old, 1_000L))
        assertTrue(slot.tryAcquire(fresh, 200_000L))
        assertEquals(1, slot.takeoverCount())
        slot.release(old)
        assertTrue(slot.isOccupied())
        slot.release(fresh)
        assertFalse(slot.isOccupied())
    }

    @Test
    fun a_claim_past_its_deadline_reads_as_wedged_and_is_taken_over() {
        val slot = LocalJobSlot(maxHoldMs = 95_000L)
        assertTrue(slot.tryAcquire(Any(), 10_000L))
        assertFalse(slot.isWedged(50_000L))
        assertFalse(slot.tryAcquire(Any(), 50_000L))
        assertTrue(slot.isWedged(200_000L))
        assertTrue(slot.tryAcquire(Any(), 200_000L))
        assertEquals(1, slot.takeoverCount())
    }
}
