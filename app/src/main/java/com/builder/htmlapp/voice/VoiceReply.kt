package com.builder.htmlapp.voice

/**
 * اللي بيتقال بالصوت لما الكلام مش أمر معروف وبيروح للموديل المحلي. منطق نقي عشان يتختبر على الـJVM.
 */
object VoiceReply {

    /* الخدمة مالهاش أدوات هنا: الموديل ممنوع يقول إنه عمل حاجة هو ماعملهاش. */
    const val SYSTEM = "أنت نوفا، مساعدة صوتية على تليفون فتحي. ردّي بالعامية المصرية في جملة أو اتنين، " +
        "من غير قوايم ولا رموز عشان الرد هيتقال بصوت. لو مش متأكدة قولي إنك مش متأكدة. " +
        "إنتي هنا مابتنفّذيش أفعال، فمتقوليش إنك عملتي حاجة."

    const val THINKING = "ثانية واحدة."
    const val LOADING = "بحمّل الموديل، ثواني."
    const val BUSY = "لحظة، أنا لسه برد على حاجة تانية. قولها تاني كمان شوية."
    const val EMPTY = "الموديل ماطلّعش رد. قولها تاني."
    const val NO_MODEL = "مفيش موديل جاهز على التليفون. نزّله من إعدادات نوفا."
    const val NO_RAM = "الرام مش مكفية للموديل دلوقتي. اقفل تطبيقات وقولها تاني."
    const val FAILED = "مش قادرة أرد من الموديل اللي على التليفون دلوقتي."

    /** اللي بيتقال قبل التوليد: التحميل ياخد ثواني، والسكوت فيها شكله عطل. */
    fun waiting(loaded: Boolean): String = if (loaded) THINKING else LOADING

    /** [kind] هو اسم FailureKind بتاع LocalBrainManager. */
    fun failure(kind: String): String = when (kind) {
        "BUSY" -> BUSY
        "MODEL_FILE" -> NO_MODEL
        "OUT_OF_MEMORY" -> NO_RAM
        else -> FAILED
    }

    /** نص الرد من غير كتلة التفكير ولا علامات التنسيق اللي محرك الصوت هيقراها حرف حرف. */
    fun spoken(reply: String): String {
        var s = Regex("(?s)<think>.*?</think>").replace(reply, "")
        val close = s.indexOf("</think>")
        if (close >= 0) s = s.substring(close + "</think>".length)
        val open = s.indexOf("<think>")
        if (open >= 0) s = s.substring(0, open)
        s = s.replace(Regex("[*_#`>]+"), " ").replace(Regex("\\s+"), " ").trim()
        return if (s.isEmpty()) EMPTY else s
    }

    /** مهلة فك الميك لو محرك الصوت ما بلّغش: بتطول مع الرد، عشان الميك مايتفتحش ونوفا لسه بتتكلم. */
    fun watchdogMs(text: String, floorMs: Long): Long = maxOf(floorMs, text.length * 150L)
}
