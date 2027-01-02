package com.builder.htmlapp.engine.asr

/**
 * One owner for the microphone.
 *
 * Before this the app had five capture paths - the live-session recorder in MainActivity, AsrBridge,
 * the voice-note recorder in AudioSession, the diagnostics recorder, and the WebView's own
 * getUserMedia - and two of them released the same AudioRecord. glMicStop only flipped a flag, so
 * "stopped" meant "asked to stop", and AsrBridge.cancel slept 120 ms and called it done. A new
 * capture could therefore open while the previous one was still reading.
 *
 * The rules this class enforces:
 *  - one holder at a time, named, with the state it is capturing for;
 *  - a new acquire waits for the previous holder's thread to actually finish, with a timeout that
 *    reports failure instead of pretending;
 *  - release is idempotent and only the owner of a token can release it, so a second path cannot
 *    free the same recorder;
 *  - every transition is logged as MIC_* with the path, state and reason - never audio content.
 *
 * Pure Kotlin on purpose: the state machine is tested on the JVM in MicOwnerTest.
 */
object MicOwner {

    /** How long a capture gets to end after it was asked to stop, before the microphone is called stale. */
    private const val STOP_GRACE_MS = 800L

    /** The states the order names, and nothing else. */
    enum class State { IDLE, WAKE_LISTENING, COMMAND_CAPTURE, PROCESSING, TTS_PLAYBACK, LIVE_SESSION, STOPPING, ERROR }

    /** Who is capturing, for which state, and the thread that has to end before the next one starts. */
    data class Holder(val token: String, val state: State, val thread: Thread?)

    /** A log line sink; the app passes android.util.Log, tests collect the lines. */
    var log: (String) -> Unit = { }

    @Volatile private var holder: Holder? = null
    @Volatile private var state: State = State.IDLE
    @Volatile var lastError: String = ""
        private set

    private val lock = Object()

    /** How to stop the capture a token holds. The owner registers it; the timeout calls it. */
    private val stoppers = HashMap<String, () -> Unit>()

    /**
     * The owner says how to stop its own capture. Without this a timeout could only name the stuck
     * holder (MIC_STOP_REQUEST) and nothing acted on the name, so the microphone stayed held and
     * every later attempt spent the whole timeout failing the same way.
     */
    fun onStopRequested(token: String, action: () -> Unit) {
        synchronized(lock) { stoppers[token] = action }
    }

    /** The capture ended on its own, so there is nothing left to stop. */
    fun clearStopRequested(token: String) {
        synchronized(lock) { stoppers.remove(token) }
    }

    /** The current state, for the diagnostics panel. */
    fun state(): State = state

    /** The holder's name, or empty when the microphone is free. */
    fun holderToken(): String = holder?.token ?: ""

    /**
     * Take the microphone for [token]. Returns false when the previous holder did not finish within
     * [timeoutMs]; the caller must not open a recorder in that case.
     */
    fun acquire(token: String, next: State, thread: Thread? = null, timeoutMs: Long = 1500): Boolean {
        var waitFor: Thread? = null
        synchronized(lock) {
            val prev = holder
            if (prev != null && prev.token == token) {
                /* Same owner asking again: keep the token, just move the state. */
                holder = prev.copy(state = next, thread = thread ?: prev.thread)
                state = next
                emit("MIC_HANDOFF", token, next, "same-owner")
                return true
            }
            if (prev == null) {
                grant(token, next, thread)
                return true
            }
            emit("MIC_CONFLICT", token, next, "held by " + prev.token + " in " + prev.state)
            val t = prev.thread
            if (t == null || t === Thread.currentThread()) {
                /* Nothing to wait for: the previous holder never registered a thread, or we are it. */
                emit("MIC_RELEASED", prev.token, prev.state, "after-thread-end-without-release")
                grant(token, next, thread)
                return true
            }
            waitFor = t
        }
        /* The wait happens outside the lock on purpose. The thread we wait for ends by calling
           release(), which needs the same lock: holding it across join() deadlocked the two of them
           until the timeout expired, and the new capture was refused for no reason. */
        val w = waitFor
        if (w == null) {
            /* Not reached: the only way past the block above is with a thread to wait for. */
            synchronized(lock) { grant(token, next, thread) }
            return true
        }
        try { w.join(timeoutMs) } catch (e: InterruptedException) { Thread.currentThread().interrupt() }
        var stopper: (() -> Unit)? = null
        var stuck: String = ""
        synchronized(lock) {
            val prev = holder
            if (prev != null && prev.token != token) {
                if (w.isAlive) {
                    stuck = prev.token
                    lastError = "previous capture (" + prev.token + ") did not finish within " + timeoutMs + " ms"
                    emit("MIC_STOP_REQUEST", prev.token, prev.state, "timeout " + timeoutMs + " ms")
                    stopper = stoppers[prev.token]
                    state = State.ERROR
                } else {
                    /* The previous holder ended without releasing (a crash in its finally): take over, but
                       say so, because that is a bug we want to see in the log rather than hide. */
                    emit("MIC_RELEASED", prev.token, prev.state, "after-thread-end-without-release")
                    holder = null
                    grant(token, next, thread)
                    return true
                }
            } else {
                grant(token, next, thread)
                return true
            }
        }
        /* Out of the lock: the stop may touch the recorder the old thread is reading. */
        val stop = stopper
        if (stop != null) {
            try { stop.invoke() } catch (t: Throwable) { }
            try { w.join(STOP_GRACE_MS) } catch (e: InterruptedException) { Thread.currentThread().interrupt() }
            synchronized(lock) {
                val prev = holder
                if (prev == null || prev.token == token || !w.isAlive) {
                    holder = null
                    emit("MIC_RELEASED", stuck, state, "after-stop-request")
                    grant(token, next, thread)
                    return true
                }
                lastError = "previous capture (" + prev.token + ") still running after a stop request"
                emit("MIC_STALE", prev.token, prev.state, "still running after stop")
                state = State.ERROR
                return false
            }
        }
        return false
    }

    /** Take the microphone for a caller that has already cleared the way. */
    private fun grant(token: String, next: State, thread: Thread?) {
        holder = Holder(token, next, thread)
        state = next
        lastError = ""
        emit("MIC_GRANTED", token, next, "acquired")
    }

    /**
     * Give the microphone back. Only the current holder's token can release it; a second call from
     * anywhere else is ignored and logged, which is what stops the double release.
     */
    fun release(token: String, reason: String = ""): Boolean {
        synchronized(lock) {
            val h = holder
            if (h == null) {
                emit("MIC_RELEASED", token, state, "already-free" + suffix(reason))
                return false
            }
            if (h.token != token) {
                emit("MIC_CONFLICT", token, state, "release refused, held by " + h.token)
                return false
            }
            holder = null
            state = State.IDLE
            stoppers.remove(token)
            emit("MIC_RELEASED", token, State.IDLE, reason)
            return true
        }
    }

    /** Attach the thread that has to end before the next capture, once the caller has it. */
    fun attachThread(token: String, thread: Thread) {
        synchronized(lock) {
            val h = holder ?: return
            if (h.token != token) { return }
            holder = h.copy(thread = thread)
        }
    }

    /** The capture moved on but still owns the microphone (processing a command, speaking a reply). */
    fun moveTo(token: String, next: State) {
        synchronized(lock) {
            val h = holder ?: return
            if (h.token != token) {
                emit("MIC_CONFLICT", token, next, "move refused, held by " + h.token)
                return
            }
            holder = h.copy(state = next)
            state = next
            emit("MIC_HANDOFF", token, next, "state change")
        }
    }

    /** A read that returned zero or a negative code, which is how a dying capture shows up. */
    fun readError(token: String, code: Int) {
        lastError = "read returned " + code
        emit("MIC_READ_ERROR", token, state, "code " + code)
    }

    /**
     * Waits until the capture of [token] has actually let go, and returns whether it did.
     *
     * The recorder is closed by the thread that owns it, so "asked to stop" is not "stopped". A
     * caller that hands the input to someone else — the WebView's getUserMedia — needs the fact,
     * not the request: answering "free" while the recorder is still open is what made the page fail
     * with NotReadableError and the diagnostics panel report that nothing of ours held the mic.
     *
     * A holder that never registered a thread has nothing to wait for, so its token is released
     * here. When the thread ended without releasing (a crash in its finally), the token is released
     * and the log says so, because that is a bug worth seeing rather than hiding.
     */
    fun waitForRelease(token: String, timeoutMs: Long = 1500): Boolean {
        val thread = synchronized(lock) {
            val h = holder ?: return true
            if (h.token != token) return false
            h.thread
        }
        if (thread != null && thread !== Thread.currentThread()) {
            try {
                thread.join(timeoutMs)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            if (thread.isAlive) {
                emit("MIC_STOP_REQUEST", token, state, "still running after " + timeoutMs + " ms")
                return false
            }
        }
        synchronized(lock) {
            val h = holder
            if (h != null && h.token == token) {
                holder = null
                state = State.IDLE
                stoppers.remove(token)
                emit("MIC_RELEASED", token, State.IDLE, "after-thread-end-without-release")
            }
        }
        return true
    }

    /** True when nobody holds the microphone. */
    fun isFree(): Boolean = holder == null

    /** One line for micOwners(), so the panel shows the owner instead of guessing. */
    fun snapshot(): String = synchronized(lock) {
        val h = holder
        if (h == null) "free" else h.token + ":" + h.state
    }

    /** Test seam: forget everything without logging. */
    fun reset() {
        synchronized(lock) { holder = null; state = State.IDLE; lastError = "" }
    }

    private fun suffix(reason: String) = if (reason.isEmpty()) "" else " " + reason

    private fun emit(kind: String, token: String, st: State, detail: String) {
        try { log(kind + " path=" + token + " state=" + st + " " + detail) } catch (t: Throwable) { }
    }
}
