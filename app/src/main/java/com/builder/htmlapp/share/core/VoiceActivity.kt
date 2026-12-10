package com.builder.htmlapp.share.core

/**
 * Decides whether a slice of microphone audio contains speech.
 *
 * Bias on purpose: dropping Fa's words is worse than sending a second of silence, so the
 * floor is low (350 RMS on 16-bit PCM, about -39 dBFS) and the noise floor adapts upward
 * only while the room is quiet, so a fan or a street does not keep the gate open forever.
 *
 * Pure: samples in, decision out. No AudioRecord, no clock.
 */
class VoiceActivity(
    /** Anything under this is silence whatever the room does. */
    val absoluteFloorRms: Int = 350,
    /** Speech has to be this many times louder than the quietest recent frame. */
    val speechRatio: Double = 2.5,
    /** Frames the gate stays open after speech stops, so word tails are not cut. */
    val hangoverFrames: Int = 4,
    /** Voiced frames a chunk needs before it is worth uploading. */
    val minVoicedFramesPerChunk: Int = 3,
    /** How many recent frames the room-noise estimate looks back over (100 x 100 ms = 10 s). */
    val windowFrames: Int = 100,
    /** Frames to listen to before the room estimate is trusted at all (20 x 100 ms = 2 s). */
    val warmupFrames: Int = 20
) {

    data class FrameReport(
        val rms: Int,
        val threshold: Int,
        val voiced: Boolean,
        val keepOpen: Boolean
    )

    private val recent = ArrayList<Int>(windowFrames)

    /**
     * The quietest frame in the last [windowFrames], or 0 while the room is still being measured.
     * Speech in a quiet room never drags it up; a loud room does, which is the point.
     */
    val noiseFloor: Int
        get() = if (recent.size < warmupFrames) 0 else (recent.minOrNull() ?: 0)

    private var hangover: Int = 0
    private var voicedInChunk: Int = 0

    fun onFrame(samples: ShortArray): FrameReport {
        val rms = rmsOf(samples)
        val floor = noiseFloor
        val threshold = maxOf(absoluteFloorRms, (floor * speechRatio).toInt())
        val voiced = rms >= threshold
        recent.add(rms)
        while (recent.size > windowFrames) recent.removeAt(0)
        val open = voiced || hangover > 0
        hangover = if (voiced) hangoverFrames else maxOf(0, hangover - 1)
        if (voiced) voicedInChunk++
        return FrameReport(rms, threshold, voiced, open)
    }

    /** True when the chunk that just ended held enough speech to be worth 8 KB per second. */
    fun chunkHasSpeech(): Boolean = voicedInChunk >= minVoicedFramesPerChunk

    fun startChunk() {
        voicedInChunk = 0
    }

    fun reset() {
        recent.clear()
        hangover = 0
        voicedInChunk = 0
    }

    companion object {
        /** RMS of 16-bit mono samples, ignoring the unused tail of the buffer. */
        fun rmsOf(samples: ShortArray, length: Int = samples.size): Int {
            if (length <= 0) return 0
            var sum = 0.0
            val n = length.coerceAtMost(samples.size)
            for (i in 0 until n) {
                val v = samples[i].toDouble()
                sum += v * v
            }
            return kotlin.math.sqrt(sum / n).toInt()
        }

        /** Secondary hint only: a real voice crosses zero far more often than a hum. */
        fun zeroCrossingRate(samples: ShortArray, length: Int = samples.size): Double {
            val n = length.coerceAtMost(samples.size)
            if (n < 2) return 0.0
            var crossings = 0
            for (i in 1 until n) {
                val a = samples[i - 1]
                val b = samples[i]
                if ((a < 0 && b >= 0) || (a >= 0 && b < 0)) crossings++
            }
            return crossings.toDouble() / (n - 1)
        }

        fun dbFs(rms: Int): Double = if (rms <= 0) -120.0 else 20.0 * kotlin.math.log10(rms / 32768.0)
    }
}

/**
 * What the overlay shows while a session runs: how long, how many frames, how many voice chunks.
 */
data class SessionStats(
    val startedAt: Long,
    val framesSent: Int = 0,
    val chunksSent: Int = 0,
    val bytesSent: Long = 0L
) {
    fun elapsedMs(now: Long): Long = (now - startedAt).coerceAtLeast(0L)

    fun clock(now: Long): String {
        val total = elapsedMs(now) / 1000L
        val m = total / 60
        val s = total % 60
        return "%d:%02d".format(m, s)
    }

    fun line(now: Long): String = clock(now) + " \u00B7 \uD83D\uDDBC " + framesSent + " \u00B7 \uD83C\uDFA4 " + chunksSent

    fun withFrame(bytes: Long): SessionStats = copy(framesSent = framesSent + 1, bytesSent = bytesSent + bytes)

    fun withChunk(bytes: Long): SessionStats = copy(chunksSent = chunksSent + 1, bytesSent = bytesSent + bytes)

    fun megabytes(): Double = bytesSent / (1024.0 * 1024.0)
}
