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
 * ملاحظة مفتوحة (اتقالت للأب): فتحي قال قبل كده (٢٤ ديسمبر) «التنزيل يشتغل على الداتا، مش شرط
 * واي فاي». فالخيار موجود ومفتوح بدوسة (`allowMobile`)، والافتراضي هنا = يستنى الواي فاي زي مسار
 * التنزيل التاني في التطبيق (`nova_parts/allowMobile=false`). الافتراضي ده قرار الأب ومرجعه في
 * AUTH-2026-12-25-65، ولو فتحي قال غير كده بيتغيّر في سطر واحد.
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
        failed: String
    ): String = when {
        ready -> ""
        kind == NONE -> NO_NET
        kind == UNKNOWN -> UNKNOWN_NET
        kind == MOBILE && !allowMobile -> WAIT_WIFI
        failed.isNotBlank() -> "وقف: " + failed
        downloading -> "بيكمّل من " + percent.coerceIn(0, 100) + "%"
        else -> READY
    }

    /** هل نبدأ التنزيل دلوقتي؟ الشبكة لازم تكون مسموحة، والملف ناقص. */
    fun mayDownload(kind: String, allowMobile: Boolean): Boolean = when (kind) {
        WIFI -> true
        MOBILE -> allowMobile
        else -> false
    }
}
