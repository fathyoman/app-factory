package com.builder.htmlapp.localbrain

/**
 * أنهي تير الخدمة بتنزّله: اللي المستخدم داس عليه، ولا اللي الخطة اختارته؟
 *
 * العيب: زرار «نزّل» في صف موديل كان بينادي `ModelDownloadService.start` من غير تير، والخدمة
 * بتنزّل `GgufBrain.pinForJob` — يعني خطة الرام. فلو الصف اللي داس عليه مش هو اللي الخطة اختارته،
 * التنزيل بيروح لتير تاني، والشاشة بتفضل تقول «مش منزّل» على الصف اللي داس عليه.
 *
 * القاعدة: الطلب الصريح بيكسب؛ ولو مفيش طلب (رجوع الشبكة، إعادة تشغيل الخدمة، بدء تلقائي) تبقى
 * الخطة زي ما كانت.
 */
object DownloadTier {

    /** [requested] فاضي/مش معروف = مفيش طلب، والناتج هو [planned]. */
    fun pick(requested: String?, planned: String, known: (String) -> Boolean): String {
        val r = requested?.trim().orEmpty()
        if (r.isEmpty()) return planned
        return if (known(r)) r else planned
    }
}
