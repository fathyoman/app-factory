package com.builder.htmlapp.share

import com.builder.htmlapp.share.core.FrameSignature
import com.builder.htmlapp.share.core.LiveGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveGateTest {

    private val gate = LiveGate(minIntervalMs = 4_000L, cellDelta = 12, minChangedRatio = 0.02, minChangedCells = 2)

    /** A frame whose cells are all [base] except the given indices set to [value]. */
    private fun frame(base: Int = 100, vararg changed: Pair<Int, Int>): FrameSignature {
        val cells = MutableList(16 * 28) { base }
        for ((i, v) in changed) cells[i] = v
        return FrameSignature(16, 28, cells)
    }

    private fun frameChanging(count: Int, base: Int = 100): FrameSignature =
        frame(base, *Array(count) { it to 200 })

    @Test fun firstFrameAlwaysGoes() {
        val d = gate.decide(frame(), 0L, null, null)
        assertTrue(d is LiveGate.Decision.Send)
        assertEquals(LiveGate.SendReason.FIRST_FRAME, (d as LiveGate.Decision.Send).reason)
    }

    @Test fun identicalFrameIsDropped() {
        val a = frameChanging(20)
        val d = gate.decide(frameChanging(20), 10_000L, 0L, a)
        assertEquals(LiveGate.SkipReason.IDENTICAL, (d as LiveGate.Decision.Skip).reason)
    }

    @Test fun oneCellTickIsDropped() {
        val sent = frameChanging(20)
        val d = gate.decide(frameChanging(21), 10_000L, 0L, sent)
        assertEquals(LiveGate.SkipReason.SMALL_CHANGE, (d as LiveGate.Decision.Skip).reason)
    }

    @Test fun realChangeIsSentWithBand() {
        val sent = frame()
        val changed = frame(100, *Array(40) { it to 200 })
        val d = gate.decide(changed, 10_000L, 0L, sent)
        assertTrue(d is LiveGate.Decision.Send)
        val send = d as LiveGate.Decision.Send
        assertEquals(LiveGate.SendReason.CHANGED, send.reason)
        assertEquals(LiveGate.Band.TOP, send.band)
        assertTrue(send.changedRatio > 0.0)
    }

    @Test fun cooldownHoldsTheBurst() {
        var lastSentAt: Long? = null
        var lastSent: FrameSignature? = null
        var sends = 0
        var throttled = 0
        for (t in 0..10) {
            val now = t * 1_000L
            // every frame differs from every other by 20 in all cells: always a real change
            val frame = frame(20 + t * 20)
            when (val d = gate.decide(frame, now, lastSentAt, lastSent)) {
                is LiveGate.Decision.Send -> {
                    sends++
                    lastSentAt = now
                    lastSent = frame
                }
                is LiveGate.Decision.Skip -> if (d.reason == LiveGate.SkipReason.RATE_LIMITED) throttled++
            }
        }
        assertEquals(3, sends)   // t=0, t=4s, t=8s
        assertTrue(throttled >= 6)
    }

    @Test fun changeDuringCooldownIsNotLost() {
        val first = frame()
        val second = frame(100, *Array(40) { it to 200 })
        // 1s after the first send: real change but too soon
        assertEquals(
            LiveGate.SkipReason.RATE_LIMITED,
            (gate.decide(second, 1_000L, 0L, first) as LiveGate.Decision.Skip).reason
        )
        // 5s after: same frame is still a change against what was last sent, so it goes out
        assertTrue(gate.decide(second, 5_000L, 0L, first) is LiveGate.Decision.Send)
    }

    @Test fun pausedSendsNothing() {
        val d = gate.decide(frameChanging(100), 10_000L, 0L, frame(), paused = true)
        assertEquals(LiveGate.SkipReason.PAUSED, (d as LiveGate.Decision.Skip).reason)
    }

    @Test fun bandFollowsTheChangedRows() {
        val w = 16
        assertEquals(LiveGate.Band.TOP, gate.bandOf(listOf(0, 1, w, w + 1), w, 28))
        assertEquals(LiveGate.Band.MIDDLE, gate.bandOf(listOf(12 * w, 12 * w + 1), w, 28))
        assertEquals(LiveGate.Band.BOTTOM, gate.bandOf(listOf(26 * w, 26 * w + 1), w, 28))
        assertEquals(LiveGate.Band.FULL, gate.bandOf(listOf(0, 12 * w, 26 * w), w, 28))
    }

    @Test fun signatureAveragesGrayBlocks() {
        val w = 4
        val h = 4
        val gray = IntArray(w * h) { 200 }
        gray[0] = 0
        gray[1] = 0
        gray[w] = 0
        gray[w + 1] = 0
        val sig = FrameSignature.fromGray(gray, w, h, 2, 2)
        assertEquals(listOf(0, 200, 200, 200), sig.cells)
        assertEquals(4, sig.cellCount)
    }

    @Test fun differentGridSizesCountAsFullChange() {
        val a = FrameSignature.fromGray(IntArray(16) { 10 }, 4, 4, 2, 2)
        val b = FrameSignature.fromGray(IntArray(64) { 10 }, 8, 8, 4, 4)
        assertEquals(a.cellCount, a.changedCells(b, 5).size)
    }
}
