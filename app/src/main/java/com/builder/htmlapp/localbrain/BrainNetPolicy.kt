package com.builder.htmlapp.localbrain

/**
 * What to say about the connection the phone is on before a big download.
 *
 * كان هنا منع: مفيش تنزيل على بيانات الموبايل من غير واي فاي. فتحي طلب عكس كده بالنص
 * (٢٤ ديسمبر، منقول عن الأب): «التنزيل يشتغل على الداتا، مش شرط واي فاي». فالقرار بقى ALLOW
 * دايمًا، والفرق بقى في الكلام: على الداتا بيقول الحجم بوضوح إنه على بياناته، وبيسيبه يقرر.
 * المنع مش مكانه هنا؛ الموافقة على التنزيل هي دوسة المالك.
 *
 * Pure Kotlin: the Android connectivity lookup lives in BrainModelInstall and hands its answer in
 * here, so the words are unit tested without a device.
 */
enum class BrainNetVerdict { ALLOW, NEEDS_WIFI }

/** What the system reports about the connection right now. */
data class BrainConnection(val allowed: Boolean, val metered: Boolean, val onWifi: Boolean)

object BrainNetPolicy {

    /** Decimal megabytes, the number a person reads on a data plan. */
    fun megabytes(bytes: Long): Long = bytes / 1_000_000L

    /** مفيش منع على الداتا: التنزيل مسموح على أي اتصال. اللي بيتغيّر الكلام بس. */
    fun decide(isMetered: Boolean, onWifi: Boolean): BrainNetVerdict = BrainNetVerdict.ALLOW

    /** Shown on the screen before anything starts. */
    fun sizeLine(bytes: Long): String =
        "حجم الملف ${megabytes(bytes)} ميجا ($bytes بايت)"

    /**
     * تحذير مش منع: على الداتا بيقول الحجم بوضوح، وبيكمّل لو المالك دوس.
     * ([refusal] باقية بالاسم ده لأن النداءات القديمة بتستخدمها — بقت تحذير.)
     */
    fun refusal(bytes: Long): String =
        "الموديل ${megabytes(bytes)} ميجا على بيانات الموبايل. لو تحب تستنى واي فاي اضغط استنى، وممكن تكمّل عادي."

    fun waiting(seconds: Long): String = "مستني واي فاي… ($seconds ثانية)"
}
