package com.builder.htmlapp.engine.wake

import com.builder.htmlapp.engine.asr.MicOwner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The listening policy, on the JVM, with the real microphone owner.
 *
 * What is pinned: it opens the mic only when nobody else holds it, it wakes on the phrase and only at
 * the start, it releases the microphone as soon as it wakes, and the tail of the same sentence cannot
 * wake it again.
 */
class WakeListenerTest {

    @Before
    fun setUp() {
        MicOwner.reset()
        WakeListener.reset()
    }

    @Test
    fun listening_takes_the_microphone_in_the_wake_state() {
        assertTrue(WakeListener.start(0L))
        assertTrue(WakeListener.isListening())
        assertEquals("wake", MicOwner.holderToken())
        assertEquals(MicOwner.State.WAKE_LISTENING, MicOwner.state())
        WakeListener.stop()
        assertTrue("stopping must let go of the mic", MicOwner.isFree())
    }

    @Test
    fun it_does_not_open_while_another_capture_holds_the_mic() {
        assertTrue(MicOwner.acquire("live", MicOwner.State.LIVE_SESSION, null, 0L))
        assertFalse(WakeListener.start(0L))
        assertEquals("the live capture keeps the mic", "live", MicOwner.holderToken())
    }

    @Test
    fun the_phrase_wakes_it_and_frees_the_mic_immediately() {
        var heard: String? = null
        WakeListener.onWake = { heard = it }
        assertTrue(WakeListener.start(0L))
        assertTrue(WakeListener.onTranscript("يا نوفا افتح النت", 100L))
        assertEquals("افتح النت", heard)
        assertTrue("the mic must be free while the command runs", MicOwner.isFree())
        assertEquals(WakeListener.State.COOLDOWN, WakeListener.state())
    }

    @Test
    fun a_sentence_that_only_mentions_the_name_does_not_wake_it() {
        var woke = false
        WakeListener.onWake = { woke = true }
        assertTrue(WakeListener.start(0L))
        assertFalse(WakeListener.onTranscript("امبارح كلمت نوفا وقالت إن الشغل خلص", 100L))
        assertFalse(woke)
        assertTrue("still listening", WakeListener.isListening())
        assertEquals("the mic is still ours", "wake", MicOwner.holderToken())
    }

    @Test
    fun the_tail_of_the_same_sentence_cannot_wake_it_twice() {
        var count = 0
        WakeListener.onWake = { count++ }
        assertTrue(WakeListener.start(0L))
        assertTrue(WakeListener.onTranscript("يا نوفا افتح النت", 100L))
        assertFalse("inside the cooldown", WakeListener.onTranscript("يا نوفا افتح النت", 200L))
        assertEquals(1, count)
        assertFalse("and it does not reopen during the cooldown", WakeListener.start(300L))
        assertTrue("after the cooldown it listens again", WakeListener.start(100L + WakeListener.COOLDOWN_MS + 1))
    }

    @Test
    fun a_transcript_with_nothing_to_say_is_not_a_wake() {
        assertTrue(WakeListener.start(0L))
        assertFalse(WakeListener.onTranscript("", 100L))
        assertFalse(WakeListener.onTranscript("   ", 100L))
        assertTrue(WakeListener.isListening())
    }
}
