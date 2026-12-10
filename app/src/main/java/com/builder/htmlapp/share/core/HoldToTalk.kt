package com.builder.htmlapp.share.core

/**
 * The hold-to-talk brain: press, hold, slide away to cancel, release to send.
 *
 * Pure on purpose: the clock arrives as a parameter, so every rule below is provable
 * on the JVM. The overlay only draws what this returns.
 */
class HoldToTalk(
    /** How long the finger must stay down before recording starts (a tap must not record). */
    val holdDelayMs: Long = 250L,
    /** Anything shorter is a mis-press and is thrown away, never sent. */
    val minRecordMs: Long = 700L,
    /** A stuck finger stops here: the clip is cut and sent, the mic is released. */
    val maxRecordMs: Long = 60_000L,
    /** Sliding further than this from the button cancels the recording. */
    val cancelDistanceDp: Int = 96
) {

    enum class State { IDLE, PRESSING, RECORDING, FINISHED }

    enum class Outcome { NOT_A_HOLD, TOO_SHORT, CANCELLED, SENT, CUT_AT_MAX }

    sealed class Effect {
        object None : Effect()
        data class Started(val at: Long) : Effect()
        data class Stopped(val durationMs: Long, val outcome: Outcome) : Effect()
        data class Ticking(val seconds: Int) : Effect()
    }

    var state: State = State.IDLE
        private set

    var pressedAt: Long = 0L
        private set

    var recordStartedAt: Long = 0L
        private set

    /** True once the finger left the cancel radius during this recording. */
    var slidAway: Boolean = false
        private set

    fun onPress(now: Long): Effect {
        if (state == State.RECORDING || state == State.PRESSING) return Effect.None
        state = State.PRESSING
        pressedAt = now
        slidAway = false
        return Effect.None
    }

    /** Called by the overlay's timer while the finger is down. */
    fun onTick(now: Long): Effect = when (state) {
        State.PRESSING -> {
            if (now - pressedAt >= holdDelayMs) {
                state = State.RECORDING
                recordStartedAt = now
                Effect.Started(now)
            } else {
                Effect.None
            }
        }
        State.RECORDING -> {
            val elapsed = now - recordStartedAt
            if (elapsed >= maxRecordMs) {
                state = State.FINISHED
                Effect.Stopped(maxRecordMs, Outcome.CUT_AT_MAX)
            } else {
                Effect.Ticking(elapsedSeconds(now))
            }
        }
        else -> Effect.None
    }

    fun onMove(now: Long, dxDp: Int, dyDp: Int): Effect {
        if (state != State.RECORDING) return Effect.None
        val far = kotlin.math.hypot(dxDp.toDouble(), dyDp.toDouble()) > cancelDistanceDp
        if (!far) return Effect.None
        slidAway = true
        state = State.FINISHED
        return Effect.Stopped(now - recordStartedAt, Outcome.CANCELLED)
    }

    fun onRelease(now: Long): Effect {
        when (state) {
            State.PRESSING -> {
                state = State.IDLE
                return Effect.None
            }
            State.RECORDING -> {
                val duration = now - recordStartedAt
                state = State.FINISHED
                val outcome = if (duration < minRecordMs) Outcome.TOO_SHORT else Outcome.SENT
                return Effect.Stopped(duration, outcome)
            }
            else -> return Effect.None
        }
    }

    /** The system took the touch away (a call, a dialog): nothing is sent. */
    fun onCancel(now: Long): Effect {
        if (state == State.RECORDING) {
            state = State.FINISHED
            return Effect.Stopped(now - recordStartedAt, Outcome.CANCELLED)
        }
        if (state == State.PRESSING) state = State.IDLE
        return Effect.None
    }

    fun elapsedSeconds(now: Long): Int {
        if (state != State.RECORDING) return 0
        return ((now - recordStartedAt) / 1000L).toInt()
    }

    fun reset() {
        state = State.IDLE
        slidAway = false
    }
}

/**
 * The file the uploader hands to Telegram: Ogg container, Opus codec, mono 48 kHz,
 * 64 kbps, which is what Telegram plays as a voice note (not a music file).
 */
object VoiceClip {
    const val MIME = "audio/ogg"
    const val CODEC = "opus"
    const val SAMPLE_RATE = 48_000
    const val CHANNELS = 1
    const val BITRATE = 64_000
    const val TELEGRAM_FIELD = "voice"
    const val EXTENSION = "ogg"

    fun fileName(now: Long, seq: Int): String = "voice-%013d-%04d.%s".format(now, seq, EXTENSION)

    fun isVoiceFileName(name: String): Boolean =
        name.startsWith("voice-") && name.endsWith("." + EXTENSION)

    /** 64 kbps is 8 KB per second: a 10 s note is about 80 KB. */
    fun estimatedBytes(durationMs: Long): Long = BITRATE / 8L * durationMs / 1000L
}
