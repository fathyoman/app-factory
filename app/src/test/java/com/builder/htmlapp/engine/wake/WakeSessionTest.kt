package com.builder.htmlapp.engine.wake

import com.builder.htmlapp.engine.asr.MicOwner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * One listening cycle, driven by a fake recorder and a fake recogniser.
 *
 * The loop must: wait while the microphone is busy, keep listening when there was no speech, wake and
 * release the microphone when the phrase is heard, and never treat a recogniser failure as a wake.
 */
class WakeSessionTest {

    private class Fake(private val pcm: ByteArray?, private val text: String, private val boom: Boolean = false) : WakeSession.Engine {
        override val sampleRate = 16000
        var recorded = 0
        override fun recordUtterance(): ByteArray? { recorded++; if (boom) throw java.io.IOException("mic died"); return pcm }
        override fun transcribe(pcm: ByteArray): String = text
    }

    @Before
    fun setUp() {
        MicOwner.reset()
        WakeListener.reset()
    }

    @Test
    fun the_phrase_wakes_and_the_microphone_is_released() {
        var heard: String? = null
        WakeListener.onWake = { heard = it }
        val cycle = WakeSession.tick(Fake(ByteArray(3200) { 1 }, "يا نوفا افتح النت"), 100L)
        assertTrue(cycle.woke)
        assertEquals("افتح النت", heard)
        assertTrue("the mic must be free after a wake", MicOwner.isFree())
        assertEquals("يا نوفا افتح النت", cycle.transcript)
    }

    @Test
    fun silence_keeps_listening_and_says_nothing() {
        val cycle = WakeSession.tick(Fake(null, ""), 100L)
        assertTrue(cycle.listened)
        assertFalse(cycle.woke)
        assertEquals("مفيش كلام", cycle.note)
        assertTrue("still listening", WakeListener.isListening())
        assertEquals("wake", MicOwner.holderToken())
    }

    @Test
    fun a_transcript_without_the_phrase_does_not_wake_it() {
        val cycle = WakeSession.tick(Fake(ByteArray(10) { 1 }, "النهارده الجو حر"), 100L)
        assertTrue(cycle.listened)
        assertFalse(cycle.woke)
        assertEquals("مش نداء", cycle.note)
    }

    @Test
    fun a_busy_microphone_means_waiting_not_failing() {
        assertTrue(MicOwner.acquire("live", MicOwner.State.LIVE_SESSION, null, 0L))
        val engine = Fake(ByteArray(10) { 1 }, "يا نوفا")
        val cycle = WakeSession.tick(engine, 100L)
        assertFalse(cycle.listened)
        assertEquals("the recorder must not even be asked", 0, engine.recorded)
        assertEquals("the live capture keeps the mic", "live", MicOwner.holderToken())
    }

    @Test
    fun a_recorder_that_throws_releases_the_microphone_instead_of_holding_it() {
        val cycle = WakeSession.tick(Fake(null, "", boom = true), 100L)
        assertFalse(cycle.woke)
        assertTrue(cycle.note.contains("التسجيل فشل"))
        assertTrue("the mic must not stay held after a failure", MicOwner.isFree())
    }

    @Test
    fun the_cooldown_holds_across_cycles() {
        var count = 0
        WakeListener.onWake = { count++ }
        assertTrue(WakeSession.tick(Fake(ByteArray(10) { 1 }, "يا نوفا"), 100L).woke)
        val second = WakeSession.tick(Fake(ByteArray(10) { 1 }, "يا نوفا"), 200L)
        assertFalse("inside the cooldown", second.woke)
        assertFalse(second.listened)
        assertEquals(1, count)
    }
}
