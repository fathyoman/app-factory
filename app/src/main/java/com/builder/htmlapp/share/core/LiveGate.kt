package com.builder.htmlapp.share.core

/**
 * A cheap fingerprint of one frame: the screen shrunk to a small grid of average
 * brightness cells. Comparing two of these answers "did the screen really change?"
 * without keeping two bitmaps around.
 */
data class FrameSignature(val gridW: Int, val gridH: Int, val cells: List<Int>) {

    val cellCount: Int get() = cells.size

    /** Which cells differ by more than [delta] from [other]. Empty when the frames match. */
    fun changedCells(other: FrameSignature, delta: Int): List<Int> {
        if (other.gridW != gridW || other.gridH != gridH || other.cells.size != cells.size) {
            return cells.indices.toList()
        }
        val out = ArrayList<Int>()
        for (i in cells.indices) {
            if (kotlin.math.abs(cells[i] - other.cells[i]) > delta) out.add(i)
        }
        return out
    }

    companion object {
        const val DEFAULT_GRID_W = 16
        const val DEFAULT_GRID_H = 28

        /**
         * Averages a full-resolution grayscale frame ([gray], 0..255, row-major, [width] x [height])
         * down to a gridW x gridH signature.
         */
        fun fromGray(
            gray: IntArray,
            width: Int,
            height: Int,
            gridW: Int = DEFAULT_GRID_W,
            gridH: Int = DEFAULT_GRID_H
        ): FrameSignature {
            require(width > 0 && height > 0) { "empty frame" }
            require(gridW > 0 && gridH > 0) { "empty grid" }
            require(gray.size >= width * height) { "gray shorter than width*height" }
            val cells = ArrayList<Int>(gridW * gridH)
            for (gy in 0 until gridH) {
                val y0 = gy * height / gridH
                val y1 = (((gy + 1) * height / gridH)).coerceAtLeast(y0 + 1).coerceAtMost(height)
                for (gx in 0 until gridW) {
                    val x0 = gx * width / gridW
                    val x1 = (((gx + 1) * width / gridW)).coerceAtLeast(x0 + 1).coerceAtMost(width)
                    var sum = 0L
                    var n = 0
                    for (y in y0 until y1) {
                        val row = y * width
                        for (x in x0 until x1) {
                            sum += gray[row + x]
                            n++
                        }
                    }
                    cells.add(if (n == 0) 0 else (sum / n).toInt())
                }
            }
            return FrameSignature(gridW, gridH, cells)
        }
    }
}

/**
 * Decides whether a captured frame is worth sending to the chat.
 *
 * The rule the user pays for: identical frames are dropped, small changes (a clock tick,
 * a cursor) are dropped, a real change is sent, and never more than one frame per
 * [minIntervalMs]. A change that arrives during the cooldown is not lost: the last sent
 * signature stays put, so the next frame still counts as changed and goes out when the
 * window opens.
 *
 * Pure: the clock and the previous frame are passed in, nothing is read from the system.
 */
class LiveGate(
    val minIntervalMs: Long = 4_000L,
    val cellDelta: Int = 12,
    val minChangedRatio: Double = 0.02,
    val minChangedCells: Int = 2
) {

    enum class Band { TOP, MIDDLE, BOTTOM, FULL }

    enum class SendReason { FIRST_FRAME, CHANGED }

    enum class SkipReason { PAUSED, IDENTICAL, SMALL_CHANGE, RATE_LIMITED }

    sealed class Decision {
        data class Send(
            val reason: SendReason,
            val changedCells: Int,
            val changedRatio: Double,
            val band: Band
        ) : Decision()

        data class Skip(val reason: SkipReason, val changedRatio: Double) : Decision()
    }

    fun decide(
        frame: FrameSignature,
        now: Long,
        lastSentAt: Long?,
        lastSent: FrameSignature?,
        paused: Boolean = false
    ): Decision {
        if (paused) return Decision.Skip(SkipReason.PAUSED, 0.0)
        if (lastSent == null) return Decision.Send(SendReason.FIRST_FRAME, frame.cellCount, 1.0, Band.FULL)

        val changed = frame.changedCells(lastSent, cellDelta)
        val ratio = if (frame.cellCount == 0) 0.0 else changed.size.toDouble() / frame.cellCount
        if (changed.isEmpty()) return Decision.Skip(SkipReason.IDENTICAL, 0.0)
        if (changed.size < minChangedCells || ratio < minChangedRatio) {
            return Decision.Skip(SkipReason.SMALL_CHANGE, ratio)
        }
        if (lastSentAt != null && now - lastSentAt < minIntervalMs) {
            return Decision.Skip(SkipReason.RATE_LIMITED, ratio)
        }
        return Decision.Send(SendReason.CHANGED, changed.size, ratio, bandOf(changed, frame.gridW, frame.gridH))
    }

    /** Where on the screen the change is, in thirds. Used for the caption. */
    fun bandOf(changed: List<Int>, gridW: Int, gridH: Int): Band {
        if (changed.isEmpty() || gridW <= 0 || gridH <= 0) return Band.FULL
        val third = gridH / 3.0
        var top = 0
        var middle = 0
        var bottom = 0
        for (i in changed) {
            val row = i / gridW
            when {
                row < third -> top++
                row < third * 2 -> middle++
                else -> bottom++
            }
        }
        val total = changed.size
        if (top > 0 && middle > 0 && bottom > 0) return Band.FULL
        return when {
            top >= middle && top >= bottom -> Band.TOP
            middle >= bottom -> Band.MIDDLE
            else -> Band.BOTTOM
        }
    }
}
