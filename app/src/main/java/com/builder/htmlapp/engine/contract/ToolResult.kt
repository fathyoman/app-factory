package com.builder.htmlapp.engine.contract

/**
 * The tool result contract, v4: the joint v1 core plus optional fields. v1 is the part both sides
 * agreed to rely on (CORE_FIELDS, CORE_STATES); everything else is ours and may be ignored.
 *
 * One shape for every tool, on both execution paths. Pure Kotlin, no Android imports, so the rules
 * below are compiled and tested off the phone.
 *
 * The three rules the states are built on:
 *  - SUCCESS requires evidence of the exact effect claimed.
 *  - DISPATCHED requires evidence of the handoff itself.
 *  - A callback or a JSON shape proves neither.
 */

enum class ToolState {
    SUCCEEDED,
    /** Handed to a system that will act. Not true yet. */
    DISPATCHED,
    /** A draft was produced for the owner to send. Nova never claims it was sent. */
    DRAFTED,
    /** Nothing could be determined. Not a failure. */
    UNKNOWN,
    FAILED,
    REFUSED,
    NEEDS_PERMISSION,
    NEEDS_CONFIRMATION,
    TIMEOUT,
    CANCELLED,
    UNAVAILABLE,
    /**
     * Never attempted. A repeat inside the same task, or a call the guard stopped before it started.
     * Not a failure (nothing was tried) and not an outcome (nothing happened). Kept apart from
     * CANCELLED on purpose: cancelled means something was going to happen and was stopped, and a
     * reader who has to know which of the two a record means has lost the contract.
     */
    SKIPPED;

    val terminal: Boolean get() = this != DISPATCHED
}

enum class Verdict { SELF, INDEPENDENT, UNVERIFIABLE, CONTRADICTED }

/** The registry's vocabulary for the evidence behind a verdict. */
enum class Checker {
    READ_BACK, FILE_STAT, ROW_STATE, ALARM_ARMED, ALARM_FIRED, FOREGROUND,
    VERSION_CODE, BUILD_STATUS, JOB_STATE, AGENT_STATE, SCREEN_EFFECT, HTTP_STATUS, NONE
}

enum class CheckedBy { TOOL, BRIDGE, SCREEN, OUTBOX, NONE }

data class Evidence(val kind: String, val ref: String)

/** A promise to check, never a claim. The deadline belongs to the verifier. */
data class Pending(val handle: String, val deadlineAt: Long, val deadlineOwner: String = DEADLINE_OWNER) {
    companion object { const val DEADLINE_OWNER = "verifier" }
}

data class Verification(
    val verdict: Verdict,
    val checker: Checker,
    /** Who ran the check: "central-verifier", or "tool:<id>" when a tool checked itself. */
    val verifier: String,
    val checkedBy: CheckedBy
)

data class ToolError(val code: String, val message: String, val retryable: Boolean)

data class ToolResult(
    val callId: String,
    val capabilityId: String,
    val tool: String,
    val state: ToolState,
    val startedAt: Long,
    val endedAt: Long?,
    val summary: String,
    val data: Map<String, String> = emptyMap(),
    val evidence: Evidence? = null,
    val pending: Pending? = null,
    val verification: Verification,
    val error: ToolError? = null,
    val gate: Map<String, String> = emptyMap(),
    val sideEffects: List<String> = emptyList(),
    val version: Int = VERSION
) {
    companion object {
        const val VERSION = 4

        /**
         * The joint v1 core, in wire names: the fields every result carries and a consumer that
         * knows only v1 may rely on. Everything outside this list is optional, and a consumer must
         * ignore what it does not know. The rename and nesting map for the other side is in the
         * contract document we share with them; this list is the code's copy of it.
         */
        val CORE_FIELDS: List<String> = listOf(
            "call_id", "tool", "state", "effect.summary", "verification.verdict", "verification.checked_by"
        )

        /** The seven states v1 needs. The other four are in the enum and mean what they say. */
        val CORE_STATES: List<ToolState> = listOf(
            ToolState.SUCCEEDED, ToolState.DISPATCHED, ToolState.DRAFTED, ToolState.UNKNOWN,
            ToolState.FAILED, ToolState.REFUSED, ToolState.NEEDS_CONFIRMATION
        )

        /** A result nobody could classify. The honest answer, not a success. */
        fun unknown(callId: String, capabilityId: String, tool: String, at: Long, why: String): ToolResult =
            ToolResult(
                callId = callId, capabilityId = capabilityId, tool = tool, state = ToolState.UNKNOWN,
                startedAt = at, endedAt = at, summary = why,
                verification = Verification(Verdict.UNVERIFIABLE, Checker.NONE, "tool:$tool", CheckedBy.NONE)
            )
    }

    /**
     * The rules that make the states mean something. A result that fails any of them must not be
     * promoted, stored as an outcome, or shown as done.
     */
    fun isValid(): Boolean {
        if (callId.isEmpty() || tool.isEmpty()) return false
        if (state == ToolState.SUCCEEDED && evidence == null) return false
        if (state == ToolState.DISPATCHED) {
            val p = pending ?: return false
            if (evidence == null) return false
            if (p.handle.isEmpty()) return false
            // 0 means "no deadline": the verifier takes it from the registry.
            if (p.deadlineAt != 0L && p.deadlineAt < startedAt) return false
            if (HandleRegistry.specFor(p.handle) == null) return false
        }
        if (state == ToolState.FAILED && error == null) return false
        // A policy refusal is terminal: retrying it is exactly what must never happen automatically.
        if (state == ToolState.REFUSED && error?.retryable == true) return false
        // Nothing was attempted, so there is nothing to retry automatically either.
        if (state == ToolState.SKIPPED && error?.retryable == true) return false
        // Nothing was attempted, so nothing may look checked.
        if (state == ToolState.NEEDS_CONFIRMATION &&
            (verification.verdict != Verdict.UNVERIFIABLE || verification.checkedBy != CheckedBy.NONE)) return false
        return true
    }

    fun toJson(): String {
        val b = StringBuilder(320)
        b.append('{')
        b.append("\"v\":").append(version).append(',')
        str(b, "call_id", callId).append(',')
        str(b, "capability_id", capabilityId).append(',')
        str(b, "tool", tool).append(',')
        str(b, "state", state.name.lowercase()).append(',')
        b.append("\"started_at\":").append(startedAt).append(',')
        if (endedAt != null) b.append("\"ended_at\":").append(endedAt).append(',')
        b.append("\"effect\":{\"summary\":")
        quote(b, summary)
        b.append(",\"data\":")
        obj(b, data)
        b.append("},")
        b.append("\"evidence\":")
        if (evidence == null) b.append("null") else {
            b.append('{'); str(b, "kind", evidence.kind).append(','); str(b, "ref", evidence.ref); b.append('}')
        }
        b.append(',')
        b.append("\"pending\":")
        if (pending == null) b.append("null") else {
            b.append('{'); str(b, "handle", pending.handle).append(',')
            b.append("\"deadline_at\":").append(pending.deadlineAt).append(',')
            str(b, "deadline_owner", pending.deadlineOwner); b.append('}')
        }
        b.append(',')
        b.append("\"verification\":{")
        str(b, "verdict", verification.verdict.name.lowercase()).append(',')
        str(b, "checker", verification.checker.name.lowercase()).append(',')
        str(b, "verifier", verification.verifier).append(',')
        str(b, "checked_by", verification.checkedBy.name.lowercase())
        b.append("},")
        b.append("\"error\":")
        if (error == null) b.append("null") else {
            b.append('{'); str(b, "code", error.code).append(',')
            str(b, "message", error.message).append(',')
            b.append("\"retryable\":").append(error.retryable); b.append('}')
        }
        b.append(',')
        b.append("\"gate\":")
        obj(b, gate)
        b.append(',')
        b.append("\"side_effects\":[")
        for ((i, s) in sideEffects.withIndex()) { if (i > 0) b.append(','); quote(b, s) }
        b.append("]}")
        return b.toString()
    }

    private fun str(b: StringBuilder, k: String, v: String): StringBuilder {
        quote(b, k); b.append(':'); quote(b, v); return b
    }

    private fun obj(b: StringBuilder, m: Map<String, String>) {
        b.append('{')
        var first = true
        for ((k, v) in m) { if (!first) b.append(','); first = false; quote(b, k); b.append(':'); quote(b, v) }
        b.append('}')
    }

    /** Minimal JSON escaping. Kept here so the contract has no dependency at all. */
    private fun quote(b: StringBuilder, s: String) {
        b.append('"')
        for (c in s) {
            when {
                c == '"' -> b.append("\\\"")
                c == '\\' -> b.append("\\\\")
                c == '\n' -> b.append("\\n")
                c == '\r' -> b.append("\\r")
                c == '\t' -> b.append("\\t")
                c < ' ' -> b.append("\\u").append(String.format("%04x", c.code))
                else -> b.append(c)
            }
        }
        b.append('"')
    }
}
