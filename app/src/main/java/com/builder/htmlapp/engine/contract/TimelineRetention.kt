package com.builder.htmlapp.engine.contract

/**
 * The retention rule, in one place and testable off the phone.
 *
 * Named TimelineRetention, not Retention: java.lang.annotation.Retention is auto-imported, and a
 * same-named object in our package loses to it at every call site.
 *
 * Raw events are kept for [KEEP_DAYS], then summarised by day. Two things are never summarised: a
 * record an open promise still points at, and anything inside the window. The SQL in the store
 * mirrors this rule; the tests here hold the rule itself still.
 */
object TimelineRetention {

    const val KEEP_DAYS = 30

    /**
     * A raw event goes after [KEEP_DAYS], but a small per-call index row stays for this long, so a
     * question about one older call can still be answered. Past this horizon a call is only counted
     * in the daily summaries: the document says so instead of pretending the detail is there.
     */
    const val CALL_KEEP_DAYS = 365

    const val DAY_MS = 24L * 60 * 60 * 1000L

    /**
     * A threshold, not a ceiling, and the difference is deliberate.
     *
     * The store summarises towards these numbers, but it will not delete a row it has not summarised
     * and indexed to reach them. A burst of recent activity can therefore sit above the threshold
     * until it ages past the horizon, and the export reports that as over rather than resolving it by
     * losing history. The only hard limit here is MAX_OPEN_PROMISES, because that is the one thing a
     * store can refuse to add without deleting anything.
     */
    const val MAX_RAW_EVENTS = 50_000
    const val MAX_CALL_ROWS = 200_000

    /**
     * A hard limit on the one thing the ceiling cannot age out: promises an open task owns. With this
     * many open, a new promise is refused rather than opened, so the worst case the store can reach
     * is MAX_RAW_EVENTS + MAX_OPEN_PROMISES rows, and that number is true.
     */
    const val MAX_OPEN_PROMISES = 512

    fun cutoff(now: Long, keepDays: Int = KEEP_DAYS): Long = now - keepDays.toLong() * DAY_MS

    /** True when this record may be folded into a daily summary. */
    fun isSummarisable(
        at: Long,
        callId: String,
        openCallIds: Set<String>,
        now: Long,
        keepDays: Int = KEEP_DAYS
    ): Boolean = at < cutoff(now, keepDays) && callId !in openCallIds

    /** The horizon past which even the per-call index row is gone. */
    fun callCutoff(now: Long, keepDays: Int = CALL_KEEP_DAYS): Long = now - keepDays.toLong() * DAY_MS

    /** True while a per-call index row is still worth keeping for this call. */
    fun keepsCallIndex(
        at: Long,
        callId: String,
        openCallIds: Set<String>,
        now: Long,
        keepDays: Int = CALL_KEEP_DAYS
    ): Boolean = at >= callCutoff(now, keepDays) || callId in openCallIds

    /** One recorded fact: when it happened, the order it was written in, and the state it recorded. */
    data class Fact(val at: Long, val id: Long, val state: String)

    /**
     * Which fact wins when two land in the same millisecond: the one written later. Order is the
     * store's own sequence, never the timestamp, because a dispatch and its outcome can share a
     * millisecond and the outcome is the later truth.
     */
    fun latestState(rows: List<Fact>): String? = rows.maxByOrNull { it.id }?.state

    /** What the record can and cannot answer, in one sentence, for the export to carry. */
    fun horizonNote(): String =
        "Raw events older than $KEEP_DAYS days are folded into the daily counts. A per-call row is " +
            "kept for $CALL_KEEP_DAYS days, so a call can be found by id inside that window. Older " +
            "calls exist only as daily aggregates and cannot be looked up. " +
            "The store summarises towards $MAX_RAW_EVENTS raw events and $MAX_CALL_ROWS per-call rows. " +
            "That is a threshold, not a hard ceiling: a row is only dropped once it has been summarised " +
            "and indexed, so a burst of recent activity can sit above it until those rows age out, and " +
            "the export reports over:true when it does. The one hard limit is $MAX_OPEN_PROMISES open " +
            "promises: past that a new promise is refused rather than opened."

    /** The day bucket a record belongs to, so a summary can say when it happened. */
    fun dayOf(at: Long): Long = (at / DAY_MS) * DAY_MS
}
