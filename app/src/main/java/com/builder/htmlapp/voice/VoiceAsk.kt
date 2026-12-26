package com.builder.htmlapp.voice

/**
 * الكلام اللي نوفا بتقوله في الطبقة الصوتية.
 *
 * السؤال اللي جاي من الموزّع (ArabicRouter) بينتهي بـ«(قول اه أو لا)» لأن ده اللي الصفحة
 * بتعرضه. في الصوت ده مش سؤال بنقوله: بنشيله، وبنحط اسم فتحي في الأول، وبنقفل السؤال بعلامة
 * استفهام واحدة. الباقي زي ما هو — نفس الكلام اللي الشات بيقوله، عشان الشخص نفسه يسمع نفس
 * الجملة في المكانين.
 */
object VoiceAsk {

    /** الاسم اللي نوفا بتنادي بيه. */
    const val NAME = "يا فتحي"

    private val CONFIRM_SUFFIX = Regex("\\s*\\(\\s*قول[^)]*\\)\\s*$")

    /** سؤال الموزّع من غير لاحقة «قول اه أو لا» وبدون نقطة في الآخر. */
    fun clean(ask: String): String {
        var s = CONFIRM_SUFFIX.replace(ask.trim(), "").trim()
        s = s.trimEnd('.', '،', ',', ' ', '؟', '?')
        return s
    }

    /** سؤال تأكيد منطوق: «يا فتحي، أتصل بماما؟» */
    fun question(ask: String): String {
        val q = clean(ask)
        if (q.isEmpty()) return ""
        return NAME + "، " + q + "؟"
    }

    /** إعلان نتيجة فعل اتنفّذ: «يا فتحي، ظبطت المنبه على ٧:٠٠». */
    fun done(reply: String): String {
        val r = reply.trim()
        if (r.isEmpty()) return ""
        return r
    }

    /** سؤال الواتساب: «يا فتحي، أفتح واتساب ماما؟» */
    fun whatsapp(who: String, body: String): String {
        val w = who.trim()
        return if (body.isBlank()) NAME + "، أفتح واتساب " + w + "؟"
        else NAME + "، أفتح واتساب " + w + " وأكتب «" + body.trim() + "»؟"
    }
}
