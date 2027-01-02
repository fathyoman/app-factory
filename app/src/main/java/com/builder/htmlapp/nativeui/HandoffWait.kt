package com.builder.htmlapp.nativeui

/**
 * الشات بيستنى نتيجة نقل المهارات قبل ما يقول أي حاجة.
 *
 * قبل كده كان بيستنى ٨ ثواني بالظبط وبعدها يقول السطر الاحتياطي لو العلامة لسه مش موجودة — فلو
 * النقل خلص في الثانية التاسعة، كان فا يشوف «افتح الواجهة القديمة» وهو مش محتاجها. دلوقتي
 * القرار بياخد رأي النقل نفسه ([SkillsHandoff.Verdict])، والوقت حد أقصى مش تخمين.
 */
object HandoffWait {

    const val POLL_MS = 400L
    const val MAX_MS = 20000L

    enum class Step { QUIET, WAIT, SHOW }

    /** اللي نقل المهارات وصل له. PENDING = لسه بيحاول. */
    enum class Verdict { PENDING, DONE, FAILED }

    /**
     * [imported] = المخزن الأصلي بيقول إن المفاتيح اتستلمت.
     * [verdict] = اللي النقل نفسه وصل له.
     */
    fun step(imported: Boolean, verdict: Verdict, elapsedMs: Long): Step = when {
        imported || verdict == Verdict.DONE -> Step.QUIET
        verdict == Verdict.FAILED -> Step.SHOW
        elapsedMs >= MAX_MS -> Step.SHOW
        else -> Step.WAIT
    }
}
