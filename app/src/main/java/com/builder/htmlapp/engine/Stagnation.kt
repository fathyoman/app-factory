package com.builder.htmlapp.engine

/**
 * How long the loop has been standing still.
 *
 * Two different kinds of standing still, from droidpilot's harness (MIT), rewritten here:
 *
 *  - **the same screen for four steps**: something is on the screen that the loop is not getting past.
 *    A warning goes into the transcript, so the model is told rather than left to guess.
 *  - **the same action on the same screen**: two is a warning, three is a stop. Doing the same thing
 *    again and expecting a different result is how a budget disappears; the loop stops and says what
 *    it kept doing.
 *
 * A missing fingerprint is not progress: a screen that could not be read has an empty shape like any
 * other unreadable screen, and that counts as standing still, not as having moved.
 */
class Stagnation(
    private val idleWarn: Int = IDLE_WARN,
    private val repeatWarn: Int = REPEAT_WARN,
    private val repeatStop: Int = REPEAT_STOP
) {

    enum class Verdict { PROGRESS, IDLE_WARNING, REPEAT_WARNING, STOP }

    private var lastShape: String? = null
    private var idle = 0
    private val seen = HashMap<String, Int>()

    /**
     * Called after an action ran and the screen was read again. [action] is what was done, [screen] is
     * what the screen looks like now.
     */
    fun step(action: String, screen: ScreenSignature): Verdict {
        /* Steps on one screen, counting this one. A screen whose text keeps changing is still the same
           screen: a clock, a counter, a feed. */
        idle = if (lastShape == screen.shape) idle + 1 else 1
        lastShape = screen.shape
        /* The repeat is the whole reading, text included: if the content moved, the action did
           something and pressing again is not the same dead end. */
        val key = action + "\n" + screen.shape + "\n" + screen.values
        val times = (seen[key] ?: 0) + 1
        seen[key] = times
        return when {
            times >= repeatStop -> Verdict.STOP
            times >= repeatWarn -> Verdict.REPEAT_WARNING
            idle >= idleWarn -> Verdict.IDLE_WARNING
            else -> Verdict.PROGRESS
        }
    }

    /** What the model is told, in one line, when the loop is standing still. */
    fun note(verdict: Verdict, action: String): String = when (verdict) {
        Verdict.REPEAT_WARNING ->
            "(نفس الفعل على نفس الشاشة اتعمل $repeatWarn مرات. الطريقة دي مش بتوصل؛ جرّب طريقة تانية)"
        Verdict.IDLE_WARNING ->
            "(الشاشة ما اتغيرتش $idleWarn خطوات. إنت واقف في نفس المكان)"
        Verdict.STOP ->
            "(وقفت: نفس الفعل على نفس الشاشة $repeatStop مرات)"
        Verdict.PROGRESS -> ""
    }

    companion object {
        /** Four steps on the same screen is a warning. */
        const val IDLE_WARN = 4

        /** The second time the same action meets the same screen, the model is warned. */
        const val REPEAT_WARN = 2

        /** The third time, the loop stops. */
        const val REPEAT_STOP = 3
    }
}
