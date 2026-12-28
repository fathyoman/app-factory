package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.ArrayDeque
import java.util.concurrent.Executor

class AsyncSnapshotCacheTest {
    private class ManualExecutor : Executor {
        private val queue = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) { queue.addLast(command) }
        fun runNext() { queue.removeFirst().run() }
        fun size(): Int = queue.size
    }

    @Test fun getReturnsImmediatelyAndOnlySchedulesOneBackgroundRefresh() {
        val worker = ManualExecutor()
        var now = 10L
        var builds = 0
        val cache = AsyncSnapshotCache(
            executor = worker, ttlMillis = 1_000L, initial = "checking",
            clock = { now }, build = { builds++; "ready" },
            onFailure = { "error:" + it.message }
        )

        assertEquals("checking", cache.get())
        assertEquals("checking", cache.get())
        assertEquals(1, worker.size())
        assertEquals(0, builds)

        worker.runNext()
        assertEquals("ready", cache.get())
        assertEquals(1, builds)
        assertEquals(0, worker.size())
    }

    @Test fun staleSnapshotRefreshesAfterTtlWithoutBlockingCaller() {
        val worker = ManualExecutor()
        var now = 1L
        var value = "one"
        val cache = AsyncSnapshotCache(
            executor = worker, ttlMillis = 100L, initial = "checking",
            clock = { now }, build = { value },
            onFailure = { "error:" + it.message }
        )
        cache.get()
        worker.runNext()
        assertEquals("one", cache.get())

        value = "two"
        now = 102L
        assertEquals("one", cache.get())
        assertEquals(1, worker.size())
        worker.runNext()
        assertEquals("two", cache.get())
    }

    @Test fun invalidationRequestsFreshStateAndBuilderFailuresAreVisible() {
        val worker = ManualExecutor()
        var fail = false
        val cache = AsyncSnapshotCache(
            executor = worker, ttlMillis = 10_000L, initial = "checking",
            clock = { 1L },
            build = { if (fail) error("disk probe failed") else "ready" },
            onFailure = { "error:" + it.message }
        )
        cache.get()
        worker.runNext()
        assertEquals("ready", cache.get())

        fail = true
        cache.invalidate()
        assertEquals("ready", cache.get())
        assertEquals(1, worker.size())
        worker.runNext()
        assertEquals("error:disk probe failed", cache.get())
        assertTrue(worker.size() == 0)
    }
}
