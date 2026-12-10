package com.builder.htmlapp.localbrain

/**
 * The tier pin held for the job in hand.
 *
 * The tier is chosen from live RAM and free space, and a download changes free space as it runs, so
 * the choice is made once and held: that is what keeps the file downloaded, the file verified and the
 * file loaded the same file. The other half of that rule is that the pin ends with the job. A pin
 * that outlives its job is why the screen could read one tier while the phone ran another: the live
 * pick recomputes, the held pin does not.
 *
 * Cleared when the download finishes, when it is cancelled or fails, and when the owner changes the
 * tier himself.
 */
class JobPin {
    @Volatile private var held: GgufPin? = null

    /** The pin for this job, chosen by [choose] the first time and held until [clear]. */
    fun get(choose: () -> GgufPin): GgufPin {
        held?.let { return it }
        synchronized(this) {
            held?.let { return it }
            return choose().also { held = it }
        }
    }

    /** Ends the job: the next [get] chooses again from the numbers of that moment. */
    fun clear() { synchronized(this) { held = null } }

    /** Whether a pin is being held. For the status line: a held pin is a job in hand. */
    fun isHeld(): Boolean = held != null
}
