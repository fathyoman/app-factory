package com.builder.htmlapp.alarm

/**
 * What an alarm is allowed to be on this phone, said in one place.
 *
 * Android 14 refuses an exact alarm when the user has not allowed it. Before this, the prayer
 * alarm asked for an exact alarm inside a `catch (Throwable ignored)`: the refusal vanished, the
 * alarm was never armed, and nothing on the screen said so (found in Salma's review, 23 December).
 * Now the decision is a value, the fallback is an ordinary alarm, and the note is a sentence the
 * log and the screen can both show.
 */
object AlarmPlan {

    enum class Mode { EXACT, INEXACT }

    /** Exact only when the phone says it is allowed; anything else is a real alarm, just not a sharp one. */
    fun choose(exactAllowed: Boolean): Mode = if (exactAllowed) Mode.EXACT else Mode.INEXACT

    /** One Arabic sentence for the log and for the screen. [what] is «الأذان» or «التذكير». */
    fun note(mode: Mode, what: String): String =
        if (mode == Mode.EXACT) "$what مضبوط على الدقيقة."
        else "$what مش مضبوط على الدقيقة: النظام مش مدّي إذن المنبه الدقيق، فالمنبه اتحط عادي وممكن يتأخر دقايق. الإذن من: الإعدادات ← «إذن المنبه الدقيق»."
}
