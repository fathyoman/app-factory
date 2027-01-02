package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * قواعد الوحش: بيتحرك مع الكلام بس، بيقف في الخلفية، والمفتاح بيشيله.
 */
class AvatarStateTest {

    @Test
    fun speakingInTheForegroundMovesTheMouth() {
        val s = AvatarState.of(enabled = true, foreground = true, speaking = true)
        assertTrue(s.visible)
        assertTrue(s.talking)
        assertTrue(s.running)
    }

    @Test
    fun silenceKeepsItVisibleButStill() {
        val s = AvatarState.of(enabled = true, foreground = true, speaking = false)
        assertTrue("الوحش ظاهر وهو ساكت", s.visible)
        assertFalse("بس الفم مقفول", s.talking)
        assertTrue(s.running)
    }

    @Test
    fun theBackgroundStopsEverything() {
        val s = AvatarState.of(enabled = true, foreground = false, speaking = true)
        assertFalse(s.visible)
        assertFalse("مفيش أنيميشن في الخلفية", s.running)
        assertFalse(s.talking)
    }

    @Test
    fun theToggleTakesItOffTheScreen() {
        val s = AvatarState.of(enabled = false, foreground = true, speaking = true)
        assertFalse("المفتاح بيشيله والمساحة ترجع", s.visible)
        assertFalse(s.running)
    }

    @Test
    fun theMicPutsItInTheListeningState() {
        val s = AvatarState.of(enabled = true, foreground = true, speaking = false, listening = true)
        assertEquals(AvatarState.State.LISTENING, s.state)
        assertTrue(s.running)
    }

    @Test
    fun waitingForAnAnswerIsTheThinkingState() {
        val s = AvatarState.of(enabled = true, foreground = true, speaking = false, thinking = true)
        assertEquals(AvatarState.State.THINKING, s.state)
    }

    @Test
    fun speakingBeatsThinkingAndListening() {
        val s = AvatarState.of(enabled = true, foreground = true, speaking = true, listening = true, thinking = true)
        assertEquals(AvatarState.State.TALKING, s.state)
    }

    @Test
    fun thinkingBeatsListening() {
        val s = AvatarState.of(enabled = true, foreground = true, speaking = false, listening = true, thinking = true)
        assertEquals(AvatarState.State.THINKING, s.state)
    }

    @Test
    fun theGreetingPlaysFirstAndBeatsEverything() {
        val s = AvatarState.of(enabled = true, foreground = true, speaking = true, listening = true, thinking = true, greeting = true)
        assertEquals(AvatarState.State.GREETING, s.state)
        assertTrue(s.running)
    }

    @Test
    fun greetingIsOffWhenTheScreenIsAway() {
        val s = AvatarState.of(enabled = true, foreground = false, speaking = false, greeting = true)
        assertFalse(s.visible)
        assertFalse(s.running)
    }
}
