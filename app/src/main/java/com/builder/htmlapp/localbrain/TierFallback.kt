package com.builder.htmlapp.localbrain

/**
 * Which tier the phone actually runs, in three answers tried in this order, one at a time.
 *
 * 1. end-job: the pin held for the job is the tier, and its file is on disk. This is the normal case,
 *    and the other two do not run.
 * 2. read-from-disk: the held number has no file behind it, so the tier is read from the file that is
 *    on disk instead of from the number. The strongest tier whose file is certainly complete wins.
 * 3. smallest-present: nothing is certainly complete, so take the smallest tier that has a file at
 *    all, because that is the one most likely to load.
 *
 * Each answer knows it failed before the next starts, and every answer that ran and failed is in the
 * log. Nothing here runs two answers at the same time, and the last one is the last: there is no loop.
 */
object TierFallback {

    enum class Step(val label: String) { END_JOB("end-job"), READ_FROM_DISK("read-from-disk"), SMALLEST_PRESENT("smallest-present") }

    /** [pin] is always something to work with: the held pin comes back when nothing is on disk. */
    data class Result(val pin: GgufPin, val step: Step, val log: List<String>) {
        /** True when the held number was not the tier that will run. */
        fun changed(held: GgufPin): Boolean = pin.tier != held.tier
    }

    fun resolve(
        held: GgufPin,
        exists: (GgufPin) -> Boolean,
        certain: (GgufPin) -> Boolean,
        /** Whether this phone can hold the tier in memory right now. */
        fits: (GgufPin) -> Boolean = { true }
    ): Result {
        /* The held tier wins only when its file is complete, not merely present, and only when this
           phone can hold it. A partial download that kept the final file name used to win here, and so
           did a complete file too big for the phone; either way the engine refused it at the first
           question and nothing fell back, because the number in the job pin kept winning. */
        if (exists(held) && certain(held) && fits(held)) { return Result(held, Step.END_JOB, emptyList()) }
        val lines = ArrayList<String>()
        lines.add(
            if (exists(held)) Step.END_JOB.label + " failed: " + held.tier + " file is there but not complete"
            else Step.END_JOB.label + " failed: no file for " + held.tier
        )
        /* A complete file this phone cannot hold is not a candidate: taking it is how a 1.7b came to
           run on a phone with 2.1 GB free. Only when nothing complete fits does the smaller rule win. */
        val strongestCertain = BrainPins.ALL.firstOrNull { certain(it) && fits(it) }
            ?: BrainPins.ALL.firstOrNull { certain(it) }
        if (strongestCertain != null) {
            lines.add(Step.READ_FROM_DISK.label + " running")
            return Result(strongestCertain, Step.READ_FROM_DISK, lines)
        }
        lines.add(Step.READ_FROM_DISK.label + " failed: no tier has a complete file")
        val smallestPresent = BrainPins.ALL.lastOrNull { exists(it) && fits(it) }
            ?: BrainPins.ALL.lastOrNull { exists(it) }
        if (smallestPresent != null) {
            lines.add(Step.SMALLEST_PRESENT.label + " running")
            return Result(smallestPresent, Step.SMALLEST_PRESENT, lines)
        }
        lines.add(Step.SMALLEST_PRESENT.label + " failed: no model file on disk")
        return Result(held, Step.SMALLEST_PRESENT, lines)
    }
}
