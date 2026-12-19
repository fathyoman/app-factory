package com.builder.htmlapp.share.core

/**
 * When a spoken question is over.
 *
 * The idea comes from MuseDive's VoiceEndDetector (musedive-android, Apache-2.0), which ends a
 * recording on its own instead of waiting for the finger to come off the button:
 *  - a moving noise floor learned from the room,
 *  - a speech threshold of twice that floor, held between 220 and 700,
 *  - the question is done after 1.2 s of silence, and cut at 20 s whatever happens,
 *  - and 200 ms of voice is needed before anything counts as speech, so a cough or a door does not
 *    open a recording that then waits for silence.
 *
 * Pure on purpose: the clock arrives as a parameter, so every rule below is provable on the JVM.
 * The mic loop only feeds it blocks of RMS and obeys the decision.
 */
class EndPointer(
    /** Blocks of voice shorter than this are not speech. */
    val minSpeechMs: Long = 200L,
    /** This much quiet after the last voice block ends the question. */
    val silenceMs: Long = 1_200L,
    /** A hard stop, so a stuck mic cannot record forever. */
    val maxMs: Long = 20_000L,
    /** The first stretch is spent measuring the room, not listening for a question. */
    val calibrateMs: Long = 300L,
    /** Twice the noise floor counts as speech... */
    val speechFactor: Int = 2,
    /** ...but never below this, and never above the ceiling. */
    val minThreshold: Int = 220,
    val maxThreshold: Int = 700,
    /** How fast the floor follows the room after calibration. Small: one loud word must not raise it. */
    val noiseAlpha: Double = 0.05
) {

    enum class Reason { SILENCE, CAP }

    sealed class Decision {
        object Listening : Decision()
        /** The question is over. [speech] is false when nothing in it was voice. */
        data class Ended(val reason: Reason, val speech: Boolean, val durationMs: Long) : Decision()
    }

    /** Learned from the room. Starts low so a silent room is not called speech. */
    var noiseFloor: Double = 120.0
        private set

    /** What a block has to beat to count as voice. */
    val threshold: Int
        get() = (noiseFloor * speechFactor).toInt().coerceIn(minThreshold, maxThreshold)

    var startedAt: Long = -1L
        private set

    /** Time of the last block that counted as voice. */
    var lastVoiceAt: Long = -1L
        private set

    /** How much voice has been heard in this recording, in all. */
    var speechMs: Long = 0L
        private set

    var endReason: Reason? = null
        private set

    val ended: Boolean
        get() = endReason != null

    fun reset(now: Long) {
        startedAt = now
        lastVoiceAt = -1L
        speechMs = 0L
        endReason = null
    }

    private fun end(reason: Reason, now: Long): Decision.Ended {
        endReason = reason
        return Decision.Ended(reason, speechMs >= minSpeechMs, now - startedAt)
    }

    /**
     * One block of audio. [rms] is the block's loudness, [blockMs] its length, [now] the clock at
     * the end of the block.
     */
    fun onBlock(now: Long, rms: Int, blockMs: Long): Decision {
        endReason?.let { return Decision.Ended(it, speechMs >= minSpeechMs, now - startedAt) }
        if (startedAt < 0L) reset(now - blockMs)

        if (now - startedAt <= calibrateMs) {
            // Measuring the room: follow it quickly, and hear no question yet.
            noiseFloor += (rms - noiseFloor) * 0.5
            return Decision.Listening
        }

        if (rms >= threshold) {
            lastVoiceAt = now
            speechMs += blockMs
        } else {
            // Only quiet blocks move the floor, and slowly, so a single word cannot deafen it.
            noiseFloor += (rms - noiseFloor) * noiseAlpha
        }

        val elapsed = now - startedAt
        if (elapsed >= maxMs) return end(Reason.CAP, now)
        val quietFor = if (lastVoiceAt < 0L) elapsed else now - lastVoiceAt
        if (speechMs >= minSpeechMs && quietFor >= silenceMs) return end(Reason.SILENCE, now)
        return Decision.Listening
    }
}
