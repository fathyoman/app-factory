package com.builder.htmlapp.localbrain

/**
 * سطر حالة التنزيل بالنص اللي بيتعرض لفتحي، وسطر «نوع الشبكة».
 *
 * الشرط (٢٦ ديسمبر، بوابة الأب): التنزيل لازم يشتغل في الخلفية · يستنى لما الشبكة تقطع (مش يفشل) ·
 * يرجع لوحده لما ترجع · يكمّل من مكانه. واللي ناقص كان **الكلام**: الصفحة مابتعرفش نوع الشبكة
 * أصلًا، فمش قادرة تقول «مستني الواي فاي» ولا «بيكمّل من ٤٢٪».
 *
 * القاعدة اللي هنا نقية (من غير أندرويد) عشان تتختبر من غير جهاز: النوع والسماح بيتاخدوا من
 * الجسر، والقرار بيتحسب هنا.
 *
 * القاعدة اللي فتحي حدّدها (٢٤ ديسمبر، بالسجل): «التنزيل فوق ١٠٠ ميجا يبقى واي فاي بس، والصغير
 * لحد الحد ده يقدر ينزل على الداتا» — وAPK 1328 اتنشر بالقيمة 100 × 1024 × 1024 بايت. فهي **عتبة
 * مش منع**: فوق العتبة يستنى الواي فاي (إلا لو المالك سمح بالداتا بنفسه)، ولحد العتبة ينزل عادي.
 * (رجّعها الأب ٢:١٤م بعد ما كنت فهمتها «واي فاي بس» لكل حاجة — AUTH-2026-12-25-66.)
 */
object BrainNetLine {

    const val WIFI = "wifi"
    const val MOBILE = "mobile"
    const val NONE = "none"
    const val UNKNOWN = "unknown"

    const val WAIT_WIFI = "مستني الواي فاي"
    const val NO_NET = "واقف: مفيش شبكة"
    const val UNKNOWN_NET = "مش عارف نوع الشبكة — مش هنزّل من غير ما أتأكد"
    const val READY = "مستعد"

    /**
     * العتبة اللي فتحي حدّدها (٢٤ ديسمبر ٥:٣٣ص): التنزيل فوق ١٠٠ ميجا واي فاي بس، واللي لحد
     * العتبة ينفع على الداتا. الرقم ده هو اللي اتنشر في APK 1328 (100 × 1024 × 1024 بايت).
     */
    const val MOBILE_LIMIT_BYTES = 100L * 1024L * 1024L

    /** نوع الشبكة من قدرات الشبكة الشغالة: wifi / mobile / none / unknown. */
    fun kind(hasWifi: Boolean, hasCellular: Boolean, hasInternet: Boolean): String = when {
        !hasInternet -> NONE
        hasWifi -> WIFI
        hasCellular -> MOBILE
        else -> UNKNOWN
    }

    /**
     * السطر الواحد اللي بيتعرض. الترتيب مقصود: «خلص» قبل أي حاجة، وبعده «مفيش شبكة»، وبعده
     * «مستني الواي فاي»، وبعده سبب الوقوف، وبعده التقدّم.
     */
    fun line(
        kind: String,
        allowMobile: Boolean,
        percent: Int,
        ready: Boolean,
        downloading: Boolean,
        failed: String,
        bytes: Long = 0L
    ): String = when {
        ready -> ""
        kind == NONE -> NO_NET
        kind == UNKNOWN -> UNKNOWN_NET
        kind == MOBILE && !mayDownload(kind, allowMobile, bytes) -> WAIT_WIFI
        failed.isNotBlank() -> "وقف: " + failed
        downloading -> "بيكمّل من " + percent.coerceIn(0, 100) + "%"
        else -> READY
    }

    /**
     * هل نبدأ التنزيل دلوقتي على الشبكة دي؟
     *
     * القاعدة (فتحي، ٢٤ ديسمبر): الواي فاي دايمًا، والداتا للّي لحد ١٠٠ ميجا. فوق العتبة لازم
     * واي فاي إلا لو المالك سمح بالداتا بنفسه (`allowMobile`).
     */
    fun mayDownload(kind: String, allowMobile: Boolean, bytes: Long = 0L): Boolean = when (kind) {
        WIFI -> true
        MOBILE -> allowMobile || (bytes > 0L && bytes <= MOBILE_LIMIT_BYTES)
        else -> false
    }
}
