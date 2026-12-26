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

    /**
     * [pin] is null when no tier on this phone fits its RAM: the caller refuses in words instead of
     * loading a tier that cannot run. [refusal] carries the number that refused it.
     */
    data class Result(
        val pin: GgufPin?,
        val step: Step,
        val log: List<String>,
        val refusal: String = ""
    ) {
        /** True when the held number was not the tier that will run. */
        fun changed(held: GgufPin): Boolean = pin != null && pin.tier != held.tier
    }

    fun resolve(
        held: GgufPin,
        exists: (GgufPin) -> Boolean,
        certain: (GgufPin) -> Boolean,
        /**
         * هل رقم الرام بتاع التير ده متحسوب من ملفه؟
         *
         * التير اللي رقمه مش معروف مابنوعدش بيه. واللي رقمه معروف بيفتح حتى لو الرام الفاضية
         * أقل منه: الأوزان بتتقرا mmap من القرص، فبيشتغل أبطأ مش بيقف. اللي كان بيت منع قبل كده
         * كان رقم غلط (٦ جيجا للـ4B)، والغلط ده اتصلّح من راس الملف نفسه.
         */
        ramKnown: (GgufPin) -> Boolean = { true },
        /** Free RAM and the per-tier need, only so a refusal can state the number it refused on. */
        freeRamBytes: Long = 0L,
        needOf: (GgufPin) -> Long = { it.needFreeRamBytes }
    ): Result {
        /* The held tier wins only when its file is complete, not merely present, and only when this
           phone can hold it. A partial download that kept the final file name used to win here, and so
           did a complete file too big for the phone; either way the engine refused it at the first
           question and nothing fell back, because the number in the job pin kept winning. */
        if (exists(held) && certain(held) && ramKnown(held)) { return Result(held, Step.END_JOB, emptyList()) }
        val lines = ArrayList<String>()
        lines.add(
            if (exists(held)) Step.END_JOB.label + " failed: " + held.tier + " file is there but not complete"
            else Step.END_JOB.label + " failed: no file for " + held.tier
        )
        /* A complete file is a candidate even when its need is above the free RAM: it opens by
           mmap from disk and answers slower. What is refused is a tier whose RAM number is not
           known, because then the sentence would promise something nobody measured. */
        val strongestCertain = BrainPins.ALL.firstOrNull { certain(it) && ramKnown(it) }
        if (strongestCertain != null) {
            lines.add(Step.READ_FROM_DISK.label + " running")
            return Result(strongestCertain, Step.READ_FROM_DISK, lines)
        }
        lines.add(Step.READ_FROM_DISK.label + " failed: no tier has a complete file")
        val smallestPresent = BrainPins.ALL.lastOrNull { exists(it) && ramKnown(it) }
        if (smallestPresent != null) {
            lines.add(Step.SMALLEST_PRESENT.label + " running")
            return Result(smallestPresent, Step.SMALLEST_PRESENT, lines)
        }
        val onDisk = BrainPins.ALL.count { exists(it) }
        val refusal = if (onDisk == 0) {
            "مفيش ملف موديل على الجهاز"
        } else {
            "مفيش موديل رقم رامه معروف على التليفون ده (" + onDisk + " ملف على الجهاز، ومقدرناش نقرا راس أي واحد فيهم" +
                (if (freeRamBytes > 0L) "؛ " + BrainPins.sizeLabel(freeRamBytes) + " رام فاضية، وأصغر واحد محتاج " +
                    BrainPins.sizeLabel(BrainPins.ALL.minOf { needOf(it) }) else "") + ")"
        }
        lines.add(Step.SMALLEST_PRESENT.label + " failed: " + refusal)
        return Result(null, Step.SMALLEST_PRESENT, lines, refusal)
    }
}
