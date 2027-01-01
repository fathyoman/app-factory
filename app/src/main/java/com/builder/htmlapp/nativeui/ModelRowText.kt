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

    /**
     * «بيشتغل» ولا «نازل بس الرام مش مكفية» ولا «الرام تكفي». الترتيب مقصود: موديل نازل ورامه
     * مش مكفية مش «جاهز للتشغيل» — دي بالظبط الحالة اللي بتخلي فا يدوس وينتظر ومفيش رد.
     */
    fun fit(ramFits: Boolean, ready: Boolean): String = when {
        !ready -> if (ramFits) "الرام تكفي" else "الرام مش مكفية"
        ramFits -> "جاهز للتشغيل"
        else -> "نازل بس الرام مش مكفية"
    }

    /** سطر عنوان الصف: كل اللي بيتعرض فوق أزرار الموديل، في مكان واحد ومتست. */
    fun headline(
        label: String,
        sizeText: String,
        ramText: String,
        running: Boolean,
        chosen: Boolean,
        fitsRam: Boolean,
        ready: Boolean
    ): String {
        val sb = StringBuilder()
        sb.append(label).append(" · ").append(sizeText).append(" · محتاج رام ").append(ramText)
        sb.append(" · ").append(fit(fitsRam, ready))
        if (running) sb.append(" · شغال")
        if (chosen) sb.append(" · مختار")
        return sb.toString()
    }

    private fun clamp(percent: Int): Int = when {
        percent < 0 -> 0
        percent > 100 -> 100
        else -> percent
    }
}
