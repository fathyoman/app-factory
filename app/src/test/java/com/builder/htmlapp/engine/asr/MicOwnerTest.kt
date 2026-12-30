package com.builder.htmlapp.engine.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Collections

/**
 * The rules the microphone owner has to keep, from the order of 19 December:
 * one owner, no open before the previous release finished, no double release, and a failure that
 * says so instead of a 120 ms sleep pretending everything is fine.
 */
class MicOwnerTest {

    private val lines = Collections.synchronizedList(mutableListOf<String>())

    @Before
    fun setUp() {
        MicOwner.reset()
        lines.clear()
        MicOwner.log = { lines.add(it) }
    }

    @Test
    fun reset_clears_stop_callbacks_from_the_previous_session() {
        var stopped = false
        val oldThread = Thread { Thread.sleep(500) }
        oldThread.isDaemon = true
        oldThread.start()
        assertTrue(MicOwner.acquire("old-live", MicOwner.State.LIVE_SESSION, oldThread))
        MicOwner.onStopRequested("old-live") { stopped = true; oldThread.interrupt() }
        MicOwner.reset()

        // Recreate the stale holder after reset. A new owner must fail safely, not invoke
        // the callback retained from the previous session.
        assertTrue(MicOwner.acquire("old-live", MicOwner.State.LIVE_SESSION, oldThread))
        assertFalse(MicOwner.acquire("new-live", MicOwner.State.COMMAND_CAPTURE, timeoutMs = 50))
        assertFalse("reset must clear the old stop callback", stopped)
        oldThread.interrupt()
    }

    @Test
    fun one_owner_at_a_time() {
        assertTrue(MicOwner.acquire("live", MicOwner.State.LIVE_SESSION))
        assertEquals("live", MicOwner.holderToken())
        assertEquals(MicOwner.State.LIVE_SESSION, MicOwner.state())

        /* A second path asks while the first holds it with no thread: it takes over and says so. */
        assertTrue(MicOwner.acquire("asr", MicOwner.State.COMMAND_CAPTURE))
        assertEquals("asr", MicOwner.holderToken())
        assertTrue(lines.any { it.startsWith("MIC_CONFLICT") && it.contains("held by live") })
    }

    @Test
    fun a_new_capture_waits_for_the_previous_thread() {
        val ended = java.util.concurrent.CountDownLatch(1)
        val t = Thread {
            Thread.sleep(120)
            MicOwner.release("live")
            ended.countDown()
        }
        t.start()
        assertTrue(MicOwner.acquire("live", MicOwner.State.LIVE_SESSION, t))
        assertTrue(MicOwner.acquire("asr", MicOwner.State.COMMAND_CAPTURE, timeoutMs = 2000))
        assertTrue("the previous thread had to end first", ended.count == 0L)
        assertEquals("asr", MicOwner.holderToken())
    }

    @Test
    fun a_timeout_stops_the_stuck_capture_instead_of_only_naming_it() {
        /* The stuck capture ends when it is asked to stop, so the next one gets the microphone in
           the same call instead of failing for the whole timeout and leaving it held (30 December). */
        val stop = java.util.concurrent.CountDownLatch(1)
        val holderThread = Thread {
            try { stop.await() } catch (e: InterruptedException) { }
            MicOwner.release("live", "stopped")
        }
        holderThread.isDaemon = true
        holderThread.start()
        assertTrue(MicOwner.acquire("live", MicOwner.State.LIVE_SESSION, holderThread))
        MicOwner.onStopRequested("live") { stop.countDown() }
        assertTrue(MicOwner.acquire("asr", MicOwner.State.COMMAND_CAPTURE, timeoutMs = 100))
        assertEquals("asr", MicOwner.holderToken())
        assertTrue(lines.any { it.startsWith("MIC_STOP_REQUEST") })
    }

    @Test
    fun a_thread_that_never_ends_is_a_failure_not_a_wait() {
        val stuck = Thread { Thread.sleep(3000) }
        stuck.isDaemon = true
        stuck.start()
        assertTrue(MicOwner.acquire("live", MicOwner.State.LIVE_SESSION, stuck))
        assertFalse(MicOwner.acquire("asr", MicOwner.State.COMMAND_CAPTURE, timeoutMs = 100))
        assertEquals(MicOwner.State.ERROR, MicOwner.state())
        assertTrue(MicOwner.lastError.contains("did not finish"))
        assertTrue(lines.any { it.startsWith("MIC_STOP_REQUEST") })
        stuck.interrupt()
    }

    @Test
    fun only_the_holder_can_release_it() {
        assertTrue(MicOwner.acquire("live", MicOwner.State.LIVE_SESSION))
        assertFalse(MicOwner.release("asr"))
        assertEquals("live", MicOwner.holderToken())
        assertTrue(lines.any { it.startsWith("MIC_CONFLICT") && it.contains("release refused") })
        assertTrue(MicOwner.release("live"))
        assertTrue(MicOwner.isFree())
    }

    @Test
    fun release_twice_does_not_release_someone_else() {
        assertTrue(MicOwner.acquire("live", MicOwner.State.LIVE_SESSION))
        assertTrue(MicOwner.release("live"))
        assertTrue(MicOwner.acquire("asr", MicOwner.State.COMMAND_CAPTURE))
        assertFalse("a second release from the old path must not free the new holder", MicOwner.release("live"))
        assertEquals("asr", MicOwner.holderToken())
    }

    @Test
    fun the_states_move_with_the_work() {
        assertTrue(MicOwner.acquire("live", MicOwner.State.LIVE_SESSION))
        MicOwner.moveTo("live", MicOwner.State.PROCESSING)
        assertEquals(MicOwner.State.PROCESSING, MicOwner.state())
        MicOwner.moveTo("live", MicOwner.State.TTS_PLAYBACK)
        assertEquals(MicOwner.State.TTS_PLAYBACK, MicOwner.state())
        MicOwner.moveTo("stranger", MicOwner.State.IDLE)
        assertEquals("a move from a non-owner is refused", MicOwner.State.TTS_PLAYBACK, MicOwner.state())
    }

    @Test
    fun a_read_error_is_recorded_with_its_code() {
        assertTrue(MicOwner.acquire("live", MicOwner.State.LIVE_SESSION))
        MicOwner.readError("live", -3)
        assertTrue(MicOwner.lastError.contains("-3"))
        assertTrue(lines.any { it.startsWith("MIC_READ_ERROR") })
    }

    @Test
    fun every_line_names_the_path_and_state_and_carries_no_audio() {
        assertTrue(MicOwner.acquire("live", MicOwner.State.LIVE_SESSION))
        MicOwner.moveTo("live", MicOwner.State.PROCESSING)
        MicOwner.release("live")
        assertTrue(lines.isNotEmpty())
        assertTrue(lines.all { it.contains("path=") && it.contains("state=") })
        assertTrue("log lines must not carry samples or text", lines.none { it.length > 200 })
    }
}
