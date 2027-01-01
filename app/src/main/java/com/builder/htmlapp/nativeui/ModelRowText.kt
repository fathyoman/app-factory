package com.builder.htmlapp.nativeui

import com.builder.htmlapp.localbrain.BrainModelState

/**
 * كلام صف الموديل، من غير أندرويد: التست بيقيسه على الكمبيوتر.
 *
 * السبب إنه ملف لوحده: الشاشة بتعرض الحالة، والحالة الغلط (مثلاً «بينزل» وهي واقفة، أو
 * «جاهز» والملف مش سليم) هي اللي بتخلي فا يدوس على زرار مش هيعمل حاجة.
 */
object ModelRowText {

    /** حالة الموديل بكلام مفهوم. [reason] بيتقال بس لما يكون فيه سبب حقيقي. */
    fun state(state: BrainModelState, percent: Int, reason: String): String = when (state) {
        BrainModelState.READY -> "جاهز"
        BrainModelState.DOWNLOADING -> "بينزل " + clamp(percent) + "٪"
        BrainModelState.PARTIAL -> "نزل جزء (" + clamp(percent) + "٪) — دوس نزّل يكمّل"
        BrainModelState.FAILED -> if (reason.isBlank()) "فشل التنزيل" else "فشل: " + reason
        BrainModelState.ABSENT -> "مش منزّل"
        BrainModelState.LEGACY -> "نسخة قديمة على الموبايل — نزّل الجديدة"
        BrainModelState.NOT_CONFIGURED -> "مش متظبط"
    }

    /** «بيشتغل» أو «متاح» أو «مش هينفع على الرام دي» — من غير ما الشاشة تخمّن. */
    fun fit(needsRam: Boolean, ready: Boolean): String = when {
        ready -> "جاهز للتشغيل"
        needsRam -> "الرام تكفي"
        else -> "الرام مش مكفية"
    }

    private fun clamp(percent: Int): Int = when {
        percent < 0 -> 0
        percent > 100 -> 100
        else -> percent
    }
}
