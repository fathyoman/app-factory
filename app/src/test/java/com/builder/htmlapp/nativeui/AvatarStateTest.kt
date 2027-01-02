package com.builder.htmlapp.nativeui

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
}
