package com.builder.htmlapp.outbox

import com.builder.htmlapp.engine.Risk

/**
 * The rules of the outbox, kept apart from SQLite so they can be tested on the JVM.
 *
 * The outbox exists for one reason: a message the owner approved must not disappear because the app
 * was killed, the network was gone, or the composer took a second to open. It is never a way to defer
 * an approval — the owner's yes happens before the row is written, and the risk of that yes is stored
 * with it so a replay can tell whether the answer is still the same answer.
 */
object OutboxPolicy {

    /** After this many attempts a row stops retrying and stays failed with its last error. */
    const val MAX_ATTEMPTS = 5

    /** A row left in flight this long is not in flight any more: nobody can prove it left. */
    const val INFLIGHT_UNKNOWN_AFTER_MS = 60_000L

    const val MAX_BACKOFF_MINUTES = 60L

    /** 2^attempts minutes, capped at an hour. Attempt 1 waits 2 minutes, attempt 5 waits an hour. */
    fun backoffMinutes(attempts: Int): Long {
        if (attempts <= 0) return 0L
        if (attempts >= 16) return MAX_BACKOFF_MINUTES
        val minutes = 1L shl attempts
        return if (minutes > MAX_BACKOFF_MINUTES) MAX_BACKOFF_MINUTES else minutes
    }

    fun nextAttemptAt(nowMs: Long, attempts: Int): Long = nowMs + backoffMinutes(attempts) * 60_000L

    fun giveUp(attempts: Int): Boolean = attempts >= MAX_ATTEMPTS

    /** True when a row that says it is in flight is old enough to be declared unknown. */
    fun isStaleInflight(createdAtMs: Long, nowMs: Long): Boolean =
        nowMs - createdAtMs >= INFLIGHT_UNKNOWN_AFTER_MS

    enum class Replay {
        /** Same answer as when it was queued: send it. */
        OK,

        /** The risk got worse: the owner is asked again before anything leaves. */
        ASK_AGAIN,

        /** Never send this: money, or a refusal the gate would make again. */
        CANCEL
    }

    /**
     * Re-classified at replay, never at enqueue. A message queued while the setting said SAFE must not
     * ship after the owner changed their mind and that kind of send now needs a yes.
     */
    fun replay(queuedRisk: Risk, replayRisk: Risk): Replay = when {
        replayRisk == Risk.MONEY -> Replay.CANCEL
        replayRisk == queuedRisk -> Replay.OK
        replayRisk == Risk.SAFE -> Replay.OK
        else -> Replay.ASK_AGAIN
    }

    fun replay(queuedRisk: String, replayRisk: String): Replay =
        replay(parse(queuedRisk), parse(replayRisk))

    fun parse(name: String?): Risk = try {
        Risk.valueOf((name ?: "").trim().uppercase())
    } catch (_: Throwable) {
        Risk.SEND
    }
}
