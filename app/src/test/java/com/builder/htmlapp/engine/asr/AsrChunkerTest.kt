package com.builder.htmlapp.engine.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Window arithmetic and the boundary stitch. Pure Kotlin, so the rule that keeps a one-minute
 * recording from taking a gigabyte is checked here rather than hoped for on the phone.
 */
class AsrChunkerTest {

    private val rate = 16_000

    @Test fun aSixtySecondRecordingIsSplitIntoWindowsWithinTheLimit() {
        val total = 60 * rate
        val w = AsrChunker.windows(total, rate)
        assertTrue("expected several passes, got " + w.size, w.size > 1)
        for (win in w) assertTrue("window of " + win.count + " samples", win.count <= AsrChunker.maxSamples(rate))
        assertEquals(4, w.size)
    }

    @Test fun onePassIsTwentySecondsBecauseThatIsWhatFits() {
        // Measured on Nawah-1.1 int8 over a 128 s Egyptian recording: 10 s chunks give 36.7
        // percent word error, 15 s 35.7, 20 s 33.1, 30 s 31.2, and the whole file 31.2 but at
        // 1043 MB of working memory. 20 s is the one that fits a 2 GB phone (464 MB).
        assertEquals(20, AsrFiles.MAX_WINDOW_SECONDS)
        assertEquals(20 * rate, AsrChunker.maxSamples(rate))
    }

    @Test fun theLiveCutsCoverASixtySecondRecordingInFourSegments() {
        // The rule AsrBridge's capture thread runs while recording: fill a pass, hand it over,
        // keep the overlap, never hold more than one pass of samples.
        val total = 60 * rate
        val pass = AsrChunker.maxSamples(rate)
        val carry = AsrChunker.overlapSamples(rate)
        val cuts = ArrayList<Pair<Int, Int>>()
        var segStart = 0
        var pos = 0
        while (pos < total) {
            pos = minOf(pos + 100, total)
            if (pos - segStart >= pass) {
                cuts.add(segStart to segStart + pass)
                segStart = pos - carry
            }
        }
        if (pos - segStart >= rate / 2) cuts.add(segStart to pos)
        assertEquals(4, cuts.size)
        assertEquals(0, cuts.first().first)
        assertEquals(total, cuts.last().second)
        for (c in cuts) assertTrue("segment of " + (c.second - c.first) + " samples", c.second - c.first in 1..pass)
        for (i in 1 until cuts.size) {
            val shared = cuts[i - 1].second - cuts[i].first
            assertTrue("segments " + (i - 1) + " and " + i + " share " + shared, shared >= carry)
        }
    }

    @Test fun noRecordingLengthEverProducesAnOversizedWindow() {
        val max = AsrChunker.maxSamples(rate)
        for (seconds in 1..90) {
            val w = AsrChunker.windows(seconds * rate, rate)
            assertTrue("no windows for " + seconds + " s", w.isNotEmpty())
            for (win in w) assertTrue(seconds.toString() + " s gave " + win.count, win.count in 1..max)
        }
    }

    @Test fun windowsCoverTheWholeRecordingWithoutAGap() {
        for (seconds in listOf(3, 15, 16, 28, 31, 60, 61, 600)) {
            val total = seconds * rate
            val w = AsrChunker.windows(total, rate)
            assertEquals("first window starts at 0 for " + seconds + " s", 0, w.first().startSample)
            assertEquals("last window ends at the end for " + seconds + " s", total, w.last().endSample)
            for (i in 1 until w.size) {
                assertTrue(
                    "gap before window " + i + " at " + seconds + " s",
                    w[i].startSample <= w[i - 1].endSample
                )
                assertTrue(
                    "windows run backwards at " + seconds + " s",
                    w[i].startSample > w[i - 1].startSample
                )
            }
        }
    }

    @Test fun consecutiveWindowsOverlapSoAWordCutInHalfIsStillHeard() {
        val w = AsrChunker.windows(60 * rate, rate)
        for (i in 1 until w.size) {
            val shared = w[i - 1].endSample - w[i].startSample
            assertTrue("windows " + (i - 1) + " and " + i + " share " + shared, shared >= AsrChunker.overlapSamples(rate))
        }
    }

    @Test fun aShortRecordingIsOneWindow() {
        val w = AsrChunker.windows(3 * rate, rate)
        assertEquals(1, w.size)
        assertEquals(0, w[0].startSample)
        assertEquals(3 * rate, w[0].endSample)
    }

    @Test fun aTailShorterThanTheOverlapDoesNotBecomeItsOwnWindow() {
        // 30.5 s: the last half second is folded into a full final window, not sent alone.
        val total = 30 * rate + rate / 2
        val w = AsrChunker.windows(total, rate)
        assertEquals(total, w.last().endSample)
        for (win in w) assertTrue(win.count <= AsrChunker.maxSamples(rate))
        val last = w.last()
        assertTrue("last window is a sliver: " + last.count, last.count > AsrChunker.overlapSamples(rate))
    }

    @Test fun nothingToTranscribeMeansNoWindows() {
        assertTrue(AsrChunker.windows(0, rate).isEmpty())
        assertTrue(AsrChunker.windows(-5, rate).isEmpty())
        assertTrue(AsrChunker.windows(1000, 0).isEmpty())
    }

    @Test fun theStitchDropsTheWordsTheOverlapRepeated() {
        val joined = AsrChunker.stitch(
            listOf(
                "السلام عليكم ورحمة",
                "ورحمة الله وبركاته"
            )
        )
        assertEquals("السلام عليكم ورحمة الله وبركاته", joined)
    }

    @Test fun theStitchKeepsWordsThatOnlyLookAlike() {
        val joined = AsrChunker.stitch(
            listOf("رحت السوق امبارح", "وجبت خضار كتير")
        )
        assertEquals("رحت السوق امبارح وجبت خضار كتير", joined)
    }

    @Test fun theStitchSkipsAnEmptyWindowInsteadOfLeavingADoubleSpace() {
        val joined = AsrChunker.stitch(listOf("كلمة", "   ", "تانية"))
        assertEquals("كلمة تانية", joined)
    }

    @Test fun theStitchDoesNotDropWordsBeyondItsLimit() {
        // Five repeated words exceed the four-word allowance: only the four are dropped.
        val joined = AsrChunker.stitch(
            listOf("واحد اتنين تلاتة اربعة خمسة", "اتنين تلاتة اربعة خمسة ستة"),
            maxOverlapWords = 4
        )
        assertEquals("واحد اتنين تلاتة اربعة خمسة ستة", joined)
    }

    @Test fun fortyEightKhzIsBroughtDownToTheModelRate() {
        val pcm = ShortArray(48_000) { 1000 }
        val out = AsrChunker.resample(pcm, 48_000, AsrFiles.MODEL_SAMPLE_RATE)
        assertEquals(16_000, out.size)
        assertTrue(out.all { it.toInt() == 1000 })
    }

    @Test fun aMinuteOfMicAudioBecomesAMinuteOfModelAudio() {
        val out = AsrChunker.resample(ShortArray(60 * 48_000), 48_000, AsrFiles.MODEL_SAMPLE_RATE)
        assertEquals(60 * AsrFiles.MODEL_SAMPLE_RATE, out.size)
    }

    @Test fun resampleLeavesAudioAlreadyAtTheModelRateUntouched() {
        val pcm = ShortArray(1600) { (it % 100).toShort() }
        assertSame(pcm, AsrChunker.resample(pcm, AsrFiles.MODEL_SAMPLE_RATE, AsrFiles.MODEL_SAMPLE_RATE))
    }

    @Test fun resampleNeverInventsSamplesByUpsampling() {
        val pcm = ShortArray(1600) { 5 }
        assertEquals(1600, AsrChunker.resample(pcm, 8_000, AsrFiles.MODEL_SAMPLE_RATE).size)
    }
}
