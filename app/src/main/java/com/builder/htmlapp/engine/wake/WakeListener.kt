package com.builder.htmlapp.engine.wake

import com.builder.htmlapp.engine.asr.MicOwner

/**
 * The listening policy for the wake phrase, and nothing else.
 *
 * What it decides: whether the microphone may be opened for listening (one owner, through
 * [MicOwner], in the WAKE_LISTENING state), what a transcript means, and when a wake is a wake. What
 * it does not do: record audio or run a recogniser. Those are wired next, and this is the part that
 * can be stated and tested without a phone.
 *
 * Two rules that keep it from being annoying: a transcript wakes Nova only if it starts with the
 * phrase (see [WakePhrase]), and after a wake there is a cooldown, so the tail of the same sentence
 * cannot wake it twice.
 */
object WakeListener {

    /** How long after a wake a second one is refused. */
    const val COOLDOWN_MS = 3000L

    private const val TOKEN = "wake"

    enum class State { IDLE, LISTENING, COOLDOWN }

    @Volatile private var state: State = State.IDLE
    @Volatile private var cooldownUntil = 0L

    /** Called with the words after the phrase; empty when the phrase was heard with no command. */
    @Volatile var onWake: ((String) -> Unit)? = null

    fun state(): State = state

    fun isListening(): Boolean = state == State.LISTENING

    /**
     * Open the microphone for listening. False when another capture owns it, or when the cooldown
     * after the last wake has not passed: in both cases nothing is opened.
     */
    fun start(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (state == State.LISTENING) { return true }
        if (nowMs < cooldownUntil) { state = State.COOLDOWN; return false }
        /* Listening never takes the microphone from a capture that is running: a live session or a
           dictation matters more than an idle wake word. */
        if (!MicOwner.isFree()) { return false }
        /* A real timeout, not 0: MicOwner.acquire joins the previous holder's thread, and join(0)
           waits forever. isFree() above is not atomic with this call, so a holder that appeared in
           between would have hung the caller instead of returning "busy". */
        if (!MicOwner.acquire(TOKEN, MicOwner.State.WAKE_LISTENING, null, 800L)) { return false }
        state = State.LISTENING
        return true
    }

    /** Stop listening and let go of the microphone. Safe to call when not listening. */
    fun stop() {
        if (state == State.LISTENING) { MicOwner.release(TOKEN, "wake-stop") }
        if (state != State.COOLDOWN) { state = State.IDLE }
    }

    /**
     * A transcript from the recogniser. Returns true when it woke Nova, and then the microphone is
     * released and the cooldown starts, because the command is being handled now.
     */
    fun onTranscript(text: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (state == State.COOLDOWN) {
            if (nowMs >= cooldownUntil) { state = State.IDLE } else { return false }
        }
        if (state != State.LISTENING) { return false }
        val command = WakePhrase.strip(text) ?: return false
        MicOwner.release(TOKEN, "wake-heard")
        state = State.COOLDOWN
        cooldownUntil = nowMs + COOLDOWN_MS
        try { onWake?.invoke(command) } catch (t: Throwable) { }
        return true
    }

    /** Test seam: forget the state without logging. */
    fun reset() {
        state = State.IDLE
        cooldownUntil = 0L
        onWake = null
    }
}
