package com.builder.htmlapp.engine.contract

/**
 * The one component allowed to promote a dispatched result.
 *
 * It is independent of the tool that dispatched the work, it only reads evidence, and it owns the
 * deadline. No evidence by the deadline means UNKNOWN, never FAILED: absence of evidence is not
 * evidence of failure, and a tool that cannot be checked must not be reported as broken.
 *
 * Pure Kotlin: the clock, the timeline and the checkers are injected, so every rule below is tested
 * off the phone.
 */

sealed class Check {
    /** The exact effect was observed. The ref says what was seen, and when it was seen. */
    data class Evidence(val ref: String) : Check()
    /** The probe answered: nothing yet. The promise stays open until its deadline. */
    object None : Check()
    /**
     * The probe could not answer at all. Not a no: we do not know, and the record says so, so
     * "we could not check" can never be read as "we checked and it was not there".
     */
    data class Unavailable(val why: String) : Check()
    /** The opposite of the claim was observed. */
    data class Contradiction(val ref: String) : Check()
}

fun interface CheckerFn { fun check(h: OpenHandle): Check }

data class Transition(
    val callId: String,
    val handle: String,
    val from: ToolState,
    val to: ToolState,
    val at: Long,
    val evidenceRef: String
)

class ResultVerifier(
    private val timeline: Timeline,
    private val checkerFor: (HandleKind) -> CheckerFn?,
    private val clock: () -> Long
) {

    /**
     * Records a result. An invalid result is never stored as an outcome: it becomes UNKNOWN, which is
     * the only honest reading of "the tool answered something the contract cannot accept".
     */
    fun accept(result: ToolResult): ToolResult {
        val now = clock()
        var kept = if (result.isValid()) result else ToolResult.unknown(
            result.callId, result.capabilityId, result.tool, now,
            "result rejected by the contract: missing or contradictory fields for state " + result.state.name.lowercase()
        )
        /* The limit is checked before anything is written. A request refused admission must leave no
           admission row behind: the record and the answer have to agree. */
        if (kept.state == ToolState.DISPATCHED && timeline.open().size >= TimelineRetention.MAX_OPEN_PROMISES) {
            kept = ToolResult.unknown(
                kept.callId, kept.capabilityId, kept.tool, now,
                "too many open promises (" + TimelineRetention.MAX_OPEN_PROMISES + "), so this one was not opened"
            )
        }
        /* A read that verified itself is not an outcome: it is the answer to a question that has
           already been answered. Everything else is recorded, because something can depend on it. */
        if (worthRecording(kept)) {
            timeline.append(TimelineEvent(kept.callId, kept.tool, kept.state, now, kept.summary.take(200)))
        }

        if (kept.state == ToolState.DISPATCHED) {
            val p = kept.pending
            if (p != null) {
                val spec = HandleRegistry.specFor(p.handle)
                if (spec != null) {
                    val wish = p.deadlineAt - now
                    val wait = HandleRegistry.deadlineFor(p.handle, wish)
                    val deadline = if (wait <= 0L) 0L else now + wait
                    /* openedAt is the tool's own start: evidence older than the call cannot be
                       evidence for the call. */
                    timeline.openHandle(
                        OpenHandle(kept.callId, p.handle, spec.kind, deadline, kept.state, kept.startedAt)
                    )
                    return kept.copy(pending = p.copy(deadlineAt = deadline))
                }
            }
        }
        return kept
    }

    /** Outcomes and promises are kept. A self-verified read is not: it would only crowd them out. */
    private fun worthRecording(r: ToolResult): Boolean =
        !(r.state == ToolState.SUCCEEDED && r.verification.checkedBy == CheckedBy.TOOL)

    /**
     * One pass: every open handle is asked for evidence once. Promotions are written back to the
     * timeline; a handle that was already closed is never touched again, so two passes are safe.
     */
    fun evaluate(): List<Transition> {
        val out = ArrayList<Transition>()
        val now = clock()
        for (h in timeline.open()) {
            val spec = HandleRegistry.specFor(h.handle) ?: continue
            val checker = checkerFor(spec.kind)
            val check = try {
                checker?.check(h) ?: Check.Unavailable("no checker is registered for " + spec.kind.name.lowercase())
            } catch (t: Throwable) {
                Check.Unavailable("the checker threw: " + (t.message ?: t.javaClass.simpleName))
            }
            val expired = h.deadlineAt > 0L && now >= h.deadlineAt
            val to: ToolState? = when (check) {
                is Check.Evidence -> spec.onEvidence
                is Check.Contradiction -> spec.onContradiction
                /* Nothing yet, or nothing checkable: either way it waits for the deadline, and the
                   deadline is where the difference between the two is written down. */
                is Check.None -> if (expired) spec.onTimeout else null
                is Check.Unavailable -> if (expired) spec.onTimeout else null
            }
            if (to == null) {
                if (check is Check.Unavailable) {
                    val why = "probe unavailable: " + check.why
                    if (h.note != why) timeline.openHandle(h.copy(note = why))
                }
                continue
            }
            if (to == h.state) continue
            val ref = when (check) {
                is Check.Evidence -> check.ref
                is Check.Contradiction -> check.ref
                is Check.Unavailable -> "probe unavailable: " + check.why
                is Check.None -> if (h.note.isNotEmpty()) h.note else "no evidence by the deadline"
            }
            timeline.close(h.callId, h.handle, to, now, ref)
            timeline.append(TimelineEvent(h.callId, h.handle, to, now, ref))
            out.add(Transition(h.callId, h.handle, h.state, to, now, ref))
        }
        return out
    }
}
