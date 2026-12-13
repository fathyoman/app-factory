package com.builder.htmlapp.engine.contract

/**
 * The handle registry: for every kind of "check this later" promise, what it is called, which checker
 * answers it, how long the verifier waits, and what evidence is allowed to promote it.
 *
 * A handle is a string "prefix:rest" written by the tool that dispatched the work. The tool may not
 * promote it and may not extend the deadline; that is the whole point of moving the judgement here.
 */
enum class HandleKind { OUTBOX, REMINDER, PACKAGE, INSTALLER, RUN, SCREEN, JOB, AGENT, NOTIFICATION, UI }

data class HandleSpec(
    val kind: HandleKind,
    val prefix: String,
    val checker: Checker,
    /** Longest the verifier will wait. 0 means "no deadline": the handle stays open until evidence. */
    val deadlineMs: Long,
    /** What evidence promotes this handle to. OUTBOX is DRAFTED: delivery is the human's. */
    val onEvidence: ToolState,
    val onContradiction: ToolState = ToolState.FAILED,
    val onTimeout: ToolState = ToolState.UNKNOWN
)

object HandleRegistry {

    const val SEC = 1000L
    const val MIN = 60L * SEC

    val all: List<HandleSpec> = listOf(
        /* A send row reaching "done" means handed to the messaging app, never delivered. */
        HandleSpec(HandleKind.OUTBOX, "outbox", Checker.ROW_STATE, 0L, ToolState.DRAFTED),
        /* A scheduled reminder is a success when it is registered, not when it rings: the promise
           the tool made is "this will ring", and the registration is what we can check. Android has
           no query for an armed alarm, so the evidence is our own record of arming it. Firing is a
           separate fact at a separate moment, and it is recorded as its own event. */
        HandleSpec(HandleKind.REMINDER, "reminder", Checker.ALARM_ARMED, 10 * SEC, ToolState.SUCCEEDED),
        HandleSpec(HandleKind.PACKAGE, "pkg", Checker.FOREGROUND, 3 * SEC, ToolState.SUCCEEDED),
        HandleSpec(HandleKind.INSTALLER, "installer", Checker.VERSION_CODE, 10 * MIN, ToolState.SUCCEEDED),
        HandleSpec(HandleKind.RUN, "run", Checker.BUILD_STATUS, 60 * MIN, ToolState.SUCCEEDED),
        /* A screen read may only promote when it shows the exact expected effect. */
        HandleSpec(HandleKind.SCREEN, "screen", Checker.SCREEN_EFFECT, 2 * SEC, ToolState.SUCCEEDED),
        HandleSpec(HandleKind.JOB, "job", Checker.JOB_STATE, 90 * SEC, ToolState.SUCCEEDED),
        HandleSpec(HandleKind.AGENT, "agent", Checker.AGENT_STATE, 60 * MIN, ToolState.SUCCEEDED),
        /* Handed to the UI or the notification shade. Nothing in the app can check that it was seen,
           so the honest end state is UNKNOWN at a short deadline rather than an open promise. */
        HandleSpec(HandleKind.NOTIFICATION, "notification", Checker.NONE, 2 * SEC, ToolState.SUCCEEDED),
        HandleSpec(HandleKind.UI, "ui", Checker.NONE, 2 * SEC, ToolState.SUCCEEDED)
    )

    /** Null for a handle nobody declared. An undeclared handle can never be dispatched. */
    fun specFor(handle: String): HandleSpec? {
        val i = handle.indexOf(':')
        if (i <= 0) return null
        val prefix = handle.substring(0, i)
        for (s in all) { if (s.prefix == prefix) return s }
        return null
    }

    /**
     * The deadline the verifier will use, in milliseconds from now. A tool's wish can only shorten
     * the registry's ceiling: a tool that could extend its own deadline could hide a failure for ever.
     * 0 means no deadline.
     */
    fun deadlineFor(handle: String, toolWishMs: Long?): Long {
        val spec = specFor(handle) ?: return -1L
        if (spec.deadlineMs <= 0L) return 0L
        if (toolWishMs == null || toolWishMs <= 0L) return spec.deadlineMs
        return minOf(toolWishMs, spec.deadlineMs)
    }
}
