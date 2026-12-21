package com.builder.htmlapp.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The arithmetic of the audio self-test: frames written, frames played, the difference, and the one
 * Arabic line the diagnostics panel shows.
 *
 * The numbers here are the ones the phone will report; this proves the sums, not the phone. What the
 * track actually reports is measured on the device when the button is pressed.
 */
class AudioProbeMathTest {

    @Test
    fun missingFramesIsTheGapAndNeverNegative() {
        assertEquals(0L, AudioProbeMath.missing(24000, 24000))
        assertEquals(6000L, AudioProbeMath.missing(24000, 18000))
        assertEquals(0L, AudioProbeMath.missing(18000, 24000))
        assertEquals(0L, AudioProbeMath.missing(0, 0))
    }

    @Test
    fun framesBecomeSecondsAtTheSampleRate() {
        assertEquals(1.0, AudioProbeMath.seconds(24000, 24000), 0.0001)
        assertEquals(0.25, AudioProbeMath.seconds(6000, 24000), 0.0001)
        assertEquals(0.0, AudioProbeMath.seconds(500, 0), 0.0001)
        assertEquals(0.0, AudioProbeMath.seconds(-5, 24000), 0.0001)
    }

    @Test
    fun aCleanRunSaysTheMissingCountIsZero() {
        val line = AudioProbeMath.line(120000, 120000, 24000)
        assertTrue("the line does not carry the written count: $line", line.contains("اتكتب 120000"))
        assertTrue("the line does not carry the played count: $line", line.contains("اتسمع 120000"))
        assertTrue("the line does not say nothing is missing: $line", line.contains("الناقص 0"))
        assertTrue("the line does not carry the duration: $line", line.contains("الزمن 5.00 ثانية"))
        assertFalse("a clean run must not talk about a missing part: $line", line.contains("من غير ما تتسمع"))
    }

    @Test
    fun aCutRunSaysHowManySecondsNeverPlayed() {
        val line = AudioProbeMath.line(120000, 87600, 24000)
        assertTrue("the missing frames are not in the line: $line", line.contains("الناقص 32400"))
        assertTrue("the missing seconds are not in the line: $line", line.contains("1.35 ثانية"))
    }

    @Test
    fun anUnreadableHeadPositionIsSaidOutLoud() {
        val line = AudioProbeMath.line(120000, 0, 24000)
        assertTrue("the line claims a number it cannot know: $line", line.contains("مابيدي رقم تشغيل موثوق"))
        assertFalse("the line still claims the frames were played: $line", line.contains("اتسمع 0"))
        assertFalse(AudioProbeMath.reliable(0))
        assertTrue(AudioProbeMath.reliable(1))
    }

    @Test
    fun theJsonCarriesTheSameNumbersAsTheLine() {
        val json = AudioProbeMath.json(120000, 87600, 24000)
        assertTrue(json.contains("\"written\":120000"))
        assertTrue(json.contains("\"played\":87600"))
        assertTrue(json.contains("\"missing\":32400"))
        assertTrue(json.contains("\"missingSeconds\":1.350"))
        assertTrue(json.contains("\"ok\":false"))
        assertTrue(json.contains("\"reliable\":true"))
        assertTrue("the line is not in the json", json.contains("الناقص 32400"))
        assertTrue("a clean run must report ok", AudioProbeMath.json(1000, 1000, 24000).contains("\"ok\":true"))
    }
}
