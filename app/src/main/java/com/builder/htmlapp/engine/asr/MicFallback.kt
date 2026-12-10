package com.builder.htmlapp.engine.asr

/**
 * The microphone has three answers, and they run in a fixed order, one at a time.
 *
 * 1. release-before-grant: let go of everything this app holds before the page is allowed to open the
 *    input. This runs at the page's permission request and is the normal case.
 * 2. close-and-retry: the page's own open actually failed, so close the recogniser again, let go of
 *    the recorder, and let the page retry.
 * 3. ask-to-close-others: an open failed again, so say what is known and ask the owner to close
 *    anything else using the microphone.
 *
 * The chain moves on a failed open and on nothing else. Asking why the microphone is shut ([message])
 * is a read: it never moves the chain and never touches a recording, because the panel asks for that
 * line while a recording may be running. A step moves only after the step before it failed, and the
 * chain never goes back.
 */
object MicFallback {

    enum class Step(val label: String) {
        RELEASE_BEFORE_GRANT("release-before-grant"),
        CLOSE_AND_RETRY("close-and-retry"),
        ASK_TO_CLOSE_OTHERS("ask-to-close-others")
    }

    data class Result(val step: Step, val advanced: Boolean)

    @Volatile private var step: Step = Step.RELEASE_BEFORE_GRANT
    private val lines = ArrayList<String>()

    /** The step running right now. Reading it changes nothing. */
    fun current(): Step = step

    /** Every step that ran and every step that failed, oldest first. */
    fun log(): List<String> = synchronized(lines) { ArrayList(lines) }

    /** Back to the first step, for a fresh session. */
    fun reset() {
        synchronized(lines) { lines.clear() }
        step = Step.RELEASE_BEFORE_GRANT
    }

    /** The microphone opened: the chain starts over, because the next failure is a new one. */
    fun openedOk(): Result {
        val was = step
        synchronized(lines) {
            if (was != Step.RELEASE_BEFORE_GRANT) lines.add("opened: back to " + Step.RELEASE_BEFORE_GRANT.label)
        }
        step = Step.RELEASE_BEFORE_GRANT
        return Result(step, was != Step.RELEASE_BEFORE_GRANT)
    }

    /**
     * One attempt failed, and this is its record. An attempt that fails in more than one place — the
     * page's stream first, then the app's own recorder inside the same call — is still one attempt,
     * so this writes the reason down without moving the chain on.
     */
    fun noteFailedSameAttempt(reason: String) {
        note(step.label + " attempt failed: " + reason)
    }

    /**
     * An attempt really failed: the page got no stream, or this app's own recorder could not start.
     * One call per attempt, and it is the only thing that moves the chain on.
     */
    fun onFailedOpen(): Result {
        note(step.label + " failed")
        val next = when (step) {
            Step.RELEASE_BEFORE_GRANT -> Step.CLOSE_AND_RETRY
            Step.CLOSE_AND_RETRY -> Step.ASK_TO_CLOSE_OTHERS
            Step.ASK_TO_CLOSE_OTHERS -> Step.ASK_TO_CLOSE_OTHERS
        }
        val advanced = next != step
        step = next
        if (advanced) note(next.label + " running")
        return Result(next, advanced)
    }

    private fun note(line: String) { synchronized(lines) { lines.add(line) } }

    /**
     * What the panel shows at the step that is running. Known facts only, and empty at the first step:
     * once a capture works again the chain is back at the start, and there is nothing left to say.
     */
    fun message(step: Step): String = when (step) {
        Step.RELEASE_BEFORE_GRANT -> ""
        Step.CLOSE_AND_RETRY -> "\u0627\u0644\u0645\u0627\u064a\u0643 \u0645\u0642\u0641\u0648\u0644 \u062c\u0648\u0647 \u0627\u0644\u062a\u0637\u0628\u064a\u0642\u060c \u0628\u0646\u062c\u0631\u0628 \u062a\u0627\u0646\u064a"
        Step.ASK_TO_CLOSE_OTHERS -> "\u0627\u0644\u0635\u0644\u0627\u062d\u064a\u0629 \u0645\u0648\u062c\u0648\u062f\u0629 \u0648\u0627\u0644\u062a\u0637\u0628\u064a\u0642 \u0642\u0627\u0641\u0644 \u0627\u0644\u0645\u0627\u064a\u0643\u061b \u0627\u0642\u0641\u0644 \u0623\u064a \u062a\u0637\u0628\u064a\u0642 \u062a\u0627\u0646\u064a \u0628\u064a\u0633\u062a\u062e\u062f\u0645\u0647 \u0648\u062c\u0631\u0628 \u062a\u0627\u0646\u064a"
    }
}
