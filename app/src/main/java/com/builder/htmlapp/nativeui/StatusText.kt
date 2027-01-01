package com.builder.htmlapp.nativeui

/**
 * كلام شاشة الحالة، من غير أندرويد: التست بيقيسه على الكمبيوتر.
 *
 * السبب: أسوأ حاجة في التشخيص إنه يقول «تمام» وهو مش تمام، أو «فشل» من غير سبب. الحالتين
 * بيتقروا من نفس الدالة دي.
 */
object StatusText {

    /** حالة التفريغ: جاهز، ولا بينزل بنسبته، ولا فشل بسببه. */
    fun asr(state: String, percent: Int, ready: Boolean, reason: String): String = when {
        ready -> "جاهز"
        state == "DOWNLOADING" || state == "INSTALLING" -> "بينزل " + clamp(percent) + "٪"
        state == "FAILED" || state == "ERROR" -> if (reason.isBlank()) "فشل" else "فشل: " + reason
        state == "ABSENT" || state == "NOT_INSTALLED" -> "مش منزّل"
        state.isBlank() -> "مش معروف"
        else -> if (reason.isBlank()) state else state + " — " + reason
    }

    /**
     * سطر الموديل: التير اللي بيتكلم فعلًا وحالته. قبل كده كان «جاهز» بيتقال لو أي تير نازل،
     * حتى لو اللي شغال ناقص — والشاشة دي هدفها بالظبط «شغال ولا لأ».
     */
    fun model(tier: String, runningReady: Boolean): String = when {
        tier.isBlank() -> "مفيش موديل شغال"
        runningReady -> tier + " · جاهز"
        else -> tier + " · مش جاهز"
    }

    fun yesNo(v: Boolean): String = if (v) "أيوه" else "لأ"

    /**
     * سطر السجل: كام عنصر وكام واحد بلا وظيفة، وكام حزمة مثبتة على الجهاز. الصفر مش «تمام»
     * لوحده — لازم يتقال معاه العدد، عشان سجل فاضي ما يبانش زي سجل سليم.
     */
    fun registry(total: Int, broken: Int, packs: Int = 0, packSkills: Int = 0): String {
        if (total <= 0) return "مش مقروء"
        var line = total.toString() + " عنصر · " + broken + " بلا وظيفة"
        /* الحزم والمهارات بتتقال لما تبقى موجودة بس: صفر رقم مش خبر، وغالبًا معناه إن مفيش حزمة
           اتثبتت لسه. */
        if (packs > 0) line += " · " + packs + " حزمة"
        if (packSkills > 0) line += " · " + packSkills + " مهارة من حزم"
        return line
    }

    /** «شغال» ولا «مش شغال»: المفتاح اللي بيتقال قبل أي رقم تاني. */
    fun engine(kind: String): String = when (kind) {
        "LITERTLM", "litertlm" -> "LiteRT-LM"
        "GGUF", "gguf" -> "llama.cpp"
        else -> if (kind.isBlank()) "مش معروف" else kind
    }

    private fun clamp(percent: Int): Int = when {
        percent < 0 -> 0
        percent > 100 -> 100
        else -> percent
    }
}
