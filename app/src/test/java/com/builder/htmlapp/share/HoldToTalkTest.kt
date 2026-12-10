package com.builder.htmlapp.share

import com.builder.htmlapp.share.core.HoldToTalk
import com.builder.htmlapp.share.core.VoiceClip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HoldToTalkTest {

    private fun gate() = HoldToTalk(holdDelayMs = 250L, minRecordMs = 700L, maxRecordMs = 60_000L, cancelDistanceDp = 96)

    private fun started(g: HoldToTalk, at: Long = 0L) {
        g.onPress(at)
        g.onTick(at + 250L)
    }

    @Test fun quickTapNeverRecords() {
        val g = gate()
        assertEquals(HoldToTalk.Effect.None, g.onPress(0))
        assertEquals(HoldToTalk.Effect.None, g.onTick(120L))
        assertEquals(HoldToTalk.Effect.None, g.onRelease(150L))
        assertEquals(HoldToTalk.State.IDLE, g.state)
    }

    @Test fun holdingPastDelayStartsRecording() {
        val g = gate()
        g.onPress(0)
        val e = g.onTick(250L)
        assertTrue(e is HoldToTalk.Effect.Started)
        assertEquals(HoldToTalk.State.RECORDING, g.state)
    }

    @Test fun releaseAfterMinimumSends() {
        val g = gate()
        started(g)
        val e = g.onRelease(1_250L)
        assertEquals(HoldToTalk.Outcome.SENT, (e as HoldToTalk.Effect.Stopped).outcome)
        assertEquals(1_000L, e.durationMs)
    }

    @Test fun releaseTooSoonIsDiscarded() {
        val g = gate()
        started(g)
        val e = g.onRelease(500L)
        assertEquals(HoldToTalk.Outcome.TOO_SHORT, (e as HoldToTalk.Effect.Stopped).outcome)
    }

    @Test fun slidingAwayCancelsAndReleaseSendsNothing() {
        val g = gate()
        started(g)
        val e = g.onMove(1_000L, 40, 20) // distance ~45dp: still inside
        assertEquals(HoldToTalk.Effect.None, e)
        val cancelled = g.onMove(1_100L, 0, 130)
        assertEquals(HoldToTalk.Outcome.CANCELLED, (cancelled as HoldToTalk.Effect.Stopped).outcome)
        assertEquals(HoldToTalk.Effect.None, g.onRelease(1_500L))
        assertTrue(g.slidAway)
    }

    @Test fun cancelRadiusIsEuclidean() {
        val g = gate()
        started(g)
        // 70dp across and 70dp down is ~99dp away: outside the 96dp radius
        assertEquals(HoldToTalk.Outcome.CANCELLED, (g.onMove(1_000L, 70, 70) as HoldToTalk.Effect.Stopped).outcome)
    }

    @Test fun stuckFingerIsCutAtMaximum() {
        val g = gate()
        started(g)
        val e = g.onTick(250L + 60_000L)
        val stop = e as HoldToTalk.Effect.Stopped
        assertEquals(HoldToTalk.Outcome.CUT_AT_MAX, stop.outcome)
        assertEquals(60_000L, stop.durationMs)
        assertEquals(HoldToTalk.State.FINISHED, g.state)
    }

    @Test fun afterTheCutNothingKeepsRecording() {
        val g = gate()
        started(g)
        g.onTick(250L + 60_000L)
        assertEquals(HoldToTalk.Effect.None, g.onTick(250L + 90_000L))
        assertEquals(HoldToTalk.Effect.None, g.onRelease(250L + 120_000L))
    }

    @Test fun counterCountsSeconds() {
        val g = gate()
        started(g)
        val tick = g.onTick(3_250L)
        assertEquals(3, (tick as HoldToTalk.Effect.Ticking).seconds)
        assertEquals(0, g.elapsedSeconds(0L))
    }

    @Test fun systemCancelSendsNothing() {
        val g = gate()
        started(g)
        val e = g.onCancel(1_000L)
        assertEquals(HoldToTalk.Outcome.CANCELLED, (e as HoldToTalk.Effect.Stopped).outcome)
        assertEquals(HoldToTalk.Effect.None, g.onRelease(1_100L))
    }

    @Test fun secondPressWhileRecordingIsIgnored() {
        val g = gate()
        started(g)
        assertEquals(HoldToTalk.Effect.None, g.onPress(2_000L))
        assertEquals(0L, g.pressedAt)
    }

    @Test fun voiceClipIsOggOpusMono48k() {
        assertEquals("audio/ogg", VoiceClip.MIME)
        assertEquals("opus", VoiceClip.CODEC)
        assertEquals(48_000, VoiceClip.SAMPLE_RATE)
        assertEquals(1, VoiceClip.CHANNELS)
        assertEquals(64_000, VoiceClip.BITRATE)
        assertEquals("voice", VoiceClip.TELEGRAM_FIELD)
        assertEquals(80_000L, VoiceClip.estimatedBytes(10_000L))
    }

    @Test fun voiceFileNamesAreUniqueAndOgg() {
        val a = VoiceClip.fileName(1_700_000_000_000L, 1)
        val b = VoiceClip.fileName(1_700_000_000_000L, 2)
        assertTrue(a.endsWith(".ogg"))
        assertTrue(VoiceClip.isVoiceFileName(a))
        assertFalse(a == b)
        assertFalse(VoiceClip.isVoiceFileName("voice-1.opus"))
    }
}
