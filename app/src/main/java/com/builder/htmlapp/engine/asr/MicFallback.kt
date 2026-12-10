package com.builder.htmlapp.engine.asr

/**
 * The microphone has three answers, and they run in a fixed order, one at a time.
 *
 * 1. release-before-grant: let go of everything this app holds before the page is allowed to open the
 *    input (done at the permission request, not here).
 * 2. close-and-retry: the page reported a failure, so close the recogniser again and let the page's
 *    own retry, which waits a second, be the retry.
 * 3. ask-to-close-others: say what is known and ask the owner to close anything else using the mic.
 *
 * A step moves on only after the step before it failed, and a failure is counted once: the page asks
 * for the reason twice per failed open, so two questions within [SAME_FAILURE_MS] belong to one
 * failure. Nothing here ever runs two steps at the same time, and the chain never goes back.
 */
object MicFallback {

    enum class Step(val label: String) { RELEASE_BEFORE_GRANT("release-before-grant"), CLOSE_AND_RETRY("close-and-retry"), ASK_TO_CLOSE_OTHERS("ask-to-close-others") }

    /** Two asks for the reason closer together than this are the same failure, not a new one. */
    const val SAME_FAILURE_MS = 400L

    data class Result(val step: Step, val advanced: Boolean)

    @Volatile private var step: Step = Step.RELEASE_BEFORE_GRANT
    @Volatile private var lastFailureMs: Long = Long.MIN_VALUE
    private val lines = ArrayList<String>()

    /** The step running right now. */
    fun current(): Step = step

    /** Every step that ran and every step that failed, oldest first. */
    fun log(): List<String> = synchronized(lines) { ArrayList(lines) }

    /** Back to the first step, for a fresh session. */
    fun reset() {
        synchronized(lines) { lines.clear() }
        step = Step.RELEASE_BEFORE_GRANT
        lastFailureMs = Long.MIN_VALUE
    }

    /**
     * The page could not open the microphone and is asking why. [nowMs] is the caller's clock, so the
     * de-duplication can be tested without waiting.
     */
    fun afterFailure(nowMs: Long): Result {
        val sameFailure = lastFailureMs != Long.MIN_VALUE && nowMs - lastFailureMs in 0 until SAME_FAILURE_MS
        if (sameFailure) { return Result(step, false) }
        note(step.label + " failed")
        lastFailureMs = nowMs
        val next = when (step) {
            Step.RELEASE_BEFORE_GRANT -> Step.CLOSE_AND_RETRY
            Step.CLOSE_AND_RETRY -> Step.ASK_TO_CLOSE_OTHERS
            Step.ASK_TO_CLOSE_OTHERS -> Step.ASK_TO_CLOSE_OTHERS
        }
        step = next
        note(next.label + " running")
        return Result(next, true)
    }

    private fun note(line: String) { synchronized(lines) { lines.add(line) } }

    /** What the panel shows at the step that is running. Known facts only. */
    fun message(step: Step): String = when (step) {
        Step.RELEASE_BEFORE_GRANT -> "\u0627\u0644\u0635\u0644\u0627\u062d\u064a\u0629 \u0645\u0648\u062c\u0648\u062f\u0629 \u0648\u0627\u0644\u062a\u0637\u0628\u064a\u0642 \u0645\u0634 \u0645\u0627\u0633\u0643 \u0627\u0644\u0645\u0627\u064a\u0643"
        Step.CLOSE_AND_RETRY -> "\u0627\u0644\u0645\u0627\u064a\u0643 \u0645\u0642\u0641\u0648\u0644 \u062c\u0648\u0647 \u0627\u0644\u062a\u0637\u0628\u064a\u0642\u060c \u0628\u0646\u062c\u0631\u0628 \u062a\u0627\u0646\u064a"
        Step.ASK_TO_CLOSE_OTHERS -> "\u0627\u0644\u0635\u0644\u0627\u062d\u064a\u0629 \u0645\u0648\u062c\u0648\u062f\u0629 \u0648\u0627\u0644\u062a\u0637\u0628\u064a\u0642 \u0642\u0627\u0641\u0644 \u0627\u0644\u0645\u0627\u064a\u0643\u061b \u0627\u0642\u0641\u0644 \u0623\u064a \u062a\u0637\u0628\u064a\u0642 \u062a\u0627\u0646\u064a \u0628\u064a\u0633\u062a\u062e\u062f\u0645\u0647 \u0648\u062c\u0631\u0628 \u062a\u0627\u0646\u064a"
    }
}
