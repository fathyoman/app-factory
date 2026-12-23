package com.builder.htmlapp.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Opening Settings must not wait on the speech engine. On 23 December it did: four calls to the
 * Arabic-voice list, each waiting up to three seconds, and the screen died until the app was
 * force-closed. These tests hold the cache to that promise: the caller never waits, one read runs
 * at a time, and a read that never answers cannot hold the caller.
 */
class VoiceListCacheTest {

    /** A worker that runs nothing until the test says so: the read is "still going". */
    private class HeldWorker {
        val queued = ArrayList<Runnable>()
        fun post(r: Runnable) { queued.add(r) }
        fun runAll() { val copy = ArrayList(queued); queued.clear(); copy.forEach { it.run() } }
    }

    @Test
    fun `the caller never waits for the read`() {
        val worker = HeldWorker()
        var readStarted = false
        val cache = VoiceListCache(
            read = { readStarted = true; Thread.sleep(3_000); "[\"ar-eg\"]" },
            worker = worker::post,
        )
        val t0 = System.nanoTime()
        val got = cache.get()
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertEquals("[]", got)
        assertTrue("get() waited ${ms}ms on a read that had not run", ms < 50)
        assertFalse("the read must not run on the caller's thread", readStarted)
        assertEquals(1, worker.queued.size)
    }

    @Test
    fun `the finished read is what the next call sees`() {
        val worker = HeldWorker()
        val cache = VoiceListCache(read = { "[\"ar-eg\",\"ar-sa\"]" }, worker = worker::post)
        assertEquals("[]", cache.get())
        worker.runAll()
        assertEquals("[\"ar-eg\",\"ar-sa\"]", cache.get())
        assertEquals(1, cache.reads)
    }

    @Test
    fun `four calls in one screen open start one read`() {
        val worker = HeldWorker()
        val cache = VoiceListCache(read = { "[\"ar-eg\"]" }, worker = worker::post)
        repeat(4) { assertEquals("[]", cache.get()) }
        assertEquals("four calls must not queue four reads", 1, worker.queued.size)
        worker.runAll()
        assertEquals(1, cache.reads)
    }

    @Test
    fun `a read that is not ready yet does not cache and can be asked again`() {
        val worker = HeldWorker()
        var answer: String? = null
        val cache = VoiceListCache(read = { answer }, worker = worker::post)
        assertEquals("[]", cache.get())
        worker.runAll()
        assertEquals("nothing is cached from a null read", "[]", cache.peek())
        answer = "[\"ar-eg\"]"
        assertEquals("[]", cache.get())
        assertEquals("a second read is allowed after an empty one", 1, worker.queued.size)
        worker.runAll()
        assertEquals("[\"ar-eg\"]", cache.get())
    }

    @Test
    fun `a read that throws leaves the screen with the empty list, not an exception`() {
        val worker = HeldWorker()
        val cache = VoiceListCache(read = { throw IllegalStateException("engine gone") }, worker = worker::post)
        assertEquals("[]", cache.get())
        worker.runAll()
        assertEquals("[]", cache.get())
        assertEquals(1, cache.reads)
    }

    @Test
    fun `a seeded list is returned without a read`() {
        val worker = HeldWorker()
        val cache = VoiceListCache(read = { "[\"fresh\"]" }, worker = worker::post)
        cache.put("[\"seeded\"]")
        assertEquals("[\"seeded\"]", cache.get())
        assertEquals(0, worker.queued.size)
        cache.put("   ")
        assertEquals("a blank seed never replaces a real list", "[\"seeded\"]", cache.peek())
    }

    @Test
    fun `the read time is recorded for the screen`() {
        var t = 1_000L
        val worker = HeldWorker()
        val cache = VoiceListCache(read = { t += 40; "[]" }, worker = worker::post, clock = { t })
        cache.get()
        worker.runAll()
        assertEquals(40L, cache.lastReadMs)
    }

    @Test
    fun `refresh reads again after the engine comes up`() {
        val worker = HeldWorker()
        var answer: String? = null
        val cache = VoiceListCache(read = { answer }, worker = worker::post)
        cache.get()
        worker.runAll()
        assertEquals("[]", cache.peek())
        answer = "[\"ar-eg\"]"
        cache.refresh()
        worker.runAll()
        assertEquals("[\"ar-eg\"]", cache.get())
        assertEquals(2, cache.reads)
    }

    @Test
    fun `refresh never starts a second read on top of a running one`() {
        val worker = HeldWorker()
        val cache = VoiceListCache(read = { "[\"ar-eg\"]" }, worker = worker::post)
        cache.get()
        cache.refresh()
        cache.refresh()
        assertEquals(1, worker.queued.size)
    }

    @Test
    fun `clear forgets the list so the next read is fresh`() {
        val worker = HeldWorker()
        var answer = "[\"old\"]"
        val cache = VoiceListCache(read = { answer }, worker = worker::post)
        cache.get()
        worker.runAll()
        assertEquals("[\"old\"]", cache.get())
        answer = "[\"new\"]"
        cache.clear()
        assertEquals("nothing cached after clear", "[]", cache.peek())
        assertEquals("[]", cache.get())
        worker.runAll()
        assertEquals("[\"new\"]", cache.get())
    }
}
