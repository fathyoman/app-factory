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
        assertTrue(slot.tryAcquire(1234L))
        assertTrue(slot.isOccupied())
        assertEquals(1234L, slot.startedAtMillis())
        assertFalse(slot.tryAcquire())

        slot.release()

        assertFalse(slot.isOccupied())
        assertEquals(0L, slot.startedAtMillis())
        assertTrue(slot.tryAcquire())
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
                if (slot.tryAcquire()) winners.incrementAndGet()
            }.apply { start() }
        }
        ready.await()
        start.countDown()
        threads.forEach { it.join() }

        assertEquals(1, winners.get())
        assertTrue(slot.isOccupied())
    }
}
