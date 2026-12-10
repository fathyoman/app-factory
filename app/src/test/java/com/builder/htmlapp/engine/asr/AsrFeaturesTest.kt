package com.builder.htmlapp.engine.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/**
 * Golden values come from the model card's own front end (torchaudio kaldi fbank: per-frame DC
 * removal, per-frame preemphasis, povey window, plain mel, no per-feature normalisation) run on
 * the 2 s / 220 Hz / 0.3 amplitude tone. The same recipe transcribes real Arabic speech word for
 * word; the earlier normalised version produced zero tokens on that same audio.
 */
class AsrFeaturesTest {

    private fun tone(seconds: Double = 2.0, hz: Double = 220.0, amp: Double = 0.3): ShortArray {
        val n = (16000 * seconds).toInt()
        return ShortArray(n) { i ->
            (amp * sin(2.0 * PI * hz * i / 16000.0) * 32767.0).toInt().toShort()
        }
    }

    @Test
    fun shapeMatchesTheEncoderContract() {
        val f = AsrFeatures().compute(tone())
        assertEquals(AsrFeatures.MEL_BINS, f[0].size)
        assertEquals(201, f.size)
    }

    @Test
    fun frameZeroMatchesTheReference() {
        val f = AsrFeatures().compute(tone())
        val want = doubleArrayOf(
            -23.025851, 16.254018, 15.068114, 16.319153,
            15.811014, 16.914962, 16.639825, 18.064854
        )
        for (m in want.indices) assertEquals("mel $m", want[m], f[0][m], 1e-3)
    }

    @Test
    fun frameFiveMatchesTheReference() {
        val f = AsrFeatures().compute(tone())
        val want = doubleArrayOf(
            -23.025851, 15.006902, 13.820998, 11.331645,
            10.823506, 13.228924, 12.953787, 15.443609
        )
        for (m in want.indices) assertEquals("mel $m", want[m], f[5][m], 1e-3)
    }

    @Test
    fun flatLayoutIsMelFirst() {
        val s = tone(0.5)
        val f = AsrFeatures()
        val flat = f.flatMelFirst(s)
        val grid = f.compute(s)
        assertEquals(AsrFeatures.MEL_BINS * grid.size, flat.size)
        for (t in 0 until grid.size) {
            for (m in 0 until AsrFeatures.MEL_BINS) {
                assertEquals(grid[t][m].toFloat(), flat[m * grid.size + t], 1e-4f)
            }
        }
    }

    @Test
    fun silenceIsFiniteAndShortAudioDoesNotCrash() {
        val f = AsrFeatures()
        val quiet = f.compute(ShortArray(1600))
        for (row in quiet) for (v in row) assertTrue(!v.isNaN() && !v.isInfinite())
        assertEquals(1, f.compute(ShortArray(0)).size) // the reference pads a 25 ms window, so an empty clip is one frame
    }
}
