package com.builder.htmlapp.engine.wake

/**
 * One listening cycle, with the microphone and the recogniser injected.
 *
 * The Android side of this is an adapter: record one utterance, hand the samples to the offline
 * recogniser, give back text. Keeping that behind [Engine] means the loop can be stated and tested
 * here — when it may listen, what it does with a transcript, and what it does when the recogniser
 * returns nothing — without pretending a phone has been involved.
 *
 * One cycle does at most one of these: open the microphone and listen, or hand one transcript to
 * [WakeListener]. Nothing loops on its own; the caller owns the cadence, so a stalled recogniser
 * cannot spin here.
 */
object WakeSession {

    /** What the Android adapter must provide. Both may throw; a throw is a failed cycle, not a crash. */
    interface Engine {
        /** Record one utterance of speech and return it as 16-bit mono PCM at [sampleRate]. */
        fun recordUtterance(): ByteArray?

        /** Transcribe one utterance. Empty when nothing was understood. */
        fun transcribe(pcm: ByteArray): String

        /** The rate the recorder and the recogniser agree on. */
        val sampleRate: Int
    }

    /** What one cycle did, for the log and for the tests. */
    data class Cycle(val listened: Boolean, val transcript: String, val woke: Boolean, val note: String)

    /**
     * Run one cycle. [nowMs] is passed in so the cooldown is testable.
     *
     * Returns [Cycle.listened] = false when the microphone was not ours to take; that is not an error,
     * it means a live session or a dictation is running and the wake word waits.
     */
    fun tick(engine: Engine, nowMs: Long = System.currentTimeMillis()): Cycle {
        if (!WakeListener.start(nowMs)) {
            return Cycle(listened = false, transcript = "", woke = false, note = "الميك مشغول أو في تهدئة")
        }
        val pcm = try {
            engine.recordUtterance()
        } catch (t: Throwable) {
            WakeListener.stop()
            return Cycle(false, "", false, "التسجيل فشل: " + (t.message ?: t.javaClass.simpleName))
        }
        if (pcm == null || pcm.isEmpty()) {
            /* Silence, or the capture ended with nothing in it: keep listening, say nothing. */
            return Cycle(true, "", false, "مفيش كلام")
        }
        val text = try {
            engine.transcribe(pcm)
        } catch (t: Throwable) {
            WakeListener.stop()
            return Cycle(true, "", false, "المحدّد السمعي فشل: " + (t.message ?: t.javaClass.simpleName))
        }
        if (text.isBlank()) {
            return Cycle(true, "", false, "مفيش نص")
        }
        val woke = WakeListener.onTranscript(text, nowMs)
        return Cycle(true, text, woke, if (woke) "نداء" else "مش نداء")
    }
}
