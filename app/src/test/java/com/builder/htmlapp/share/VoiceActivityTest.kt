package com.builder.htmlapp.share

import com.builder.htmlapp.share.core.SessionStats
import com.builder.htmlapp.share.core.VoiceActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceActivityTest {

    private fun silence(n: Int = 480) = ShortArray(n) { 0 }

    private fun tone(amplitude: Int, n: Int = 480): ShortArray {
        // square-ish wave at 1 kHz: plenty of zero crossings, easy to reason about
        return ShortArray(n) { i -> if ((i / 12) % 2 == 0) amplitude.toShort() else (-amplitude).toShort() }
    }

    private fun noise(amplitude: Int, n: Int = 480) = ShortArray(n) { amplitude.toShort() }

    @Test fun silenceIsNotSpeech() {
        val v = VoiceActivity()
        val r = v.onFrame(silence())
        assertEquals(0, r.rms)
        assertFalse(r.voiced)
        assertFalse(r.keepOpen)
        assertFalse(v.chunkHasSpeech())
    }

    @Test fun normalSpeechIsDetected() {
        val v = VoiceActivity()
        val r = v.onFrame(tone(4000))
        assertTrue(r.voiced)
        assertTrue(r.keepOpen)
        assertEquals(4000, r.rms)
    }

    @Test fun quietSpeechAboveTheFloorIsKept() {
        // 400 RMS is about -38 dBFS: a quiet talker across the room
        val v = VoiceActivity()
        assertTrue(v.onFrame(tone(400)).voiced)
    }

    @Test fun veryQuietSpeechIsDroppedTheKnownFalseNegative() {
        // below the 350 floor on purpose; documented in the README as the trade-off
        val v = VoiceActivity()
        assertFalse(v.onFrame(tone(150)).voiced)
    }

    @Test fun hangoverKeepsTheGateOpenAfterSpeech() {
        val v = VoiceActivity(hangoverFrames = 4)
        assertTrue(v.onFrame(tone(4000)).keepOpen)
        repeat(4) { assertTrue("still open after speech", v.onFrame(silence()).keepOpen) }
        assertFalse(v.onFrame(silence()).keepOpen)
    }

    @Test fun chunkNeedsEnoughSpeechFrames() {
        val v = VoiceActivity(minVoicedFramesPerChunk = 3)
        v.startChunk()
        repeat(2) { v.onFrame(tone(4000)) }
        assertFalse(v.chunkHasSpeech())
        v.onFrame(tone(4000))
        assertTrue(v.chunkHasSpeech())
    }

    @Test fun aChunkOfSilenceIsNeverUploaded() {
        val v = VoiceActivity()
        v.startChunk()
        repeat(50) { v.onFrame(silence()) }
        assertFalse(v.chunkHasSpeech())
    }

    @Test fun loudRoomRaisesTheThreshold() {
        val v = VoiceActivity(absoluteFloorRms = 350, speechRatio = 2.5)
        var last = v.onFrame(noise(600))
        repeat(20) { last = v.onFrame(noise(600)) }
        assertTrue("threshold rose above the steady room noise", last.threshold > 600)
        assertFalse(last.voiced)
    }

    @Test fun speechOverAQuietRoomStaysDetected() {
        val v = VoiceActivity()
        repeat(20) { v.onFrame(noise(200)) }
        assertTrue(v.onFrame(tone(4000)).voiced)
    }

    @Test fun aPauseResetsTheRoomEstimate() {
        val v = VoiceActivity()
        repeat(30) { v.onFrame(tone(4000)) }
        repeat(25) { v.onFrame(silence()) }
        assertEquals(0, v.noiseFloor)
        assertTrue(v.onFrame(tone(2000)).voiced)
    }

    @Test fun resetClearsState() {
        val v = VoiceActivity()
        repeat(10) { v.onFrame(noise(500)) }
        v.startChunk()
        v.onFrame(tone(4000))
        v.reset()
        assertEquals(0, v.noiseFloor)
        assertFalse(v.chunkHasSpeech())
    }

    @Test fun zeroCrossingSeparatesVoiceFromHum() {
        assertTrue(VoiceActivity.zeroCrossingRate(tone(3000)) > 0.05)
        assertEquals(0.0, VoiceActivity.zeroCrossingRate(noise(3000)), 0.001)
    }

    @Test fun rmsIgnoresUnusedTail() {
        val buf = ShortArray(1000)
        for (i in 0 until 100) buf[i] = 1000
        assertEquals(1000, VoiceActivity.rmsOf(buf, 100))
    }

    @Test fun dbFsIsSane() {
        assertTrue(VoiceActivity.dbFs(32767) > -1.0)
        assertTrue(VoiceActivity.dbFs(350) < -30.0)
        assertEquals(-120.0, VoiceActivity.dbFs(0), 0.001)
    }

    @Test fun statsCountAndFormat() {
        var s = SessionStats(startedAt = 1_000L)
        s = s.withFrame(100_000L).withFrame(90_000L).withChunk(80_000L)
        assertEquals(2, s.framesSent)
        assertEquals(1, s.chunksSent)
        assertEquals("1:05", s.clock(1_000L + 65_000L))
        assertTrue(s.line(1_000L + 65_000L).contains("2"))
        assertTrue(s.megabytes() > 0.2)
    }
}
