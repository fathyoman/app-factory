package com.builder.htmlapp.engine.contract

/**
 * The event timeline: one append-only record of every tool result and every state transition, plus
 * the handles that are still open.
 *
 * The Android implementation is SQLite in its own file. This file holds the interface and an
 * in-memory implementation, so the verifier's rules can be tested without a phone.
 */
data class TimelineEvent(
    val callId: String,
    val tool: String,
    val state: ToolState,
    val at: Long,
    val note: String
)

data class OpenHandle(
    val callId: String,
    val handle: String,
    val kind: HandleKind,
    /** Absolute epoch ms, or 0 for a handle with no deadline. */
    val deadlineAt: Long,
    val state: ToolState,
    /** When the handle was opened. Evidence older than this cannot belong to this call. */
    val openedAt: Long = 0L,
    /** Why the last probe could not answer, if it could not. Kept for the deadline record. */
    val note: String = ""
)

interface Timeline {
    fun append(event: TimelineEvent)
    fun open(): List<OpenHandle>
    fun openHandle(h: OpenHandle)
    fun close(handle: String, state: ToolState, at: Long, evidenceRef: String)
}

class InMemoryTimeline : Timeline {
    private val events = ArrayList<TimelineEvent>()
    private val handles = LinkedHashMap<String, OpenHandle>()
    val closed: MutableList<Pair<String, ToolState>> = ArrayList()

    override fun append(event: TimelineEvent) { events.add(event) }

    override fun open(): List<OpenHandle> = ArrayList(handles.values)

    override fun close(handle: String, state: ToolState, at: Long, evidenceRef: String) {
        if (handles.remove(handle) != null) closed.add(handle to state)
    }

    override fun openHandle(h: OpenHandle) { handles[h.handle] = h }

    fun events(): List<TimelineEvent> = ArrayList(events)
    fun eventCount(): Int = events.size
}
