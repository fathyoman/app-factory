package com.builder.htmlapp.localbrain

/**
 * Whether the brain download may start on the connection the phone is on.
 *
 * The pinned file is 977,184,032 bytes. Fa must not pull that over mobile data, so a metered
 * connection without Wi-Fi refuses to start, says the size plainly, and the screen offers to wait
 * for Wi-Fi. Pure Kotlin: the Android connectivity lookup lives in BrainModelInstall and hands its
 * answer in here, so the decision and the words are unit tested without a device.
 */
enum class BrainNetVerdict { ALLOW, NEEDS_WIFI }

/** What the system reports about the connection right now. */
data class BrainConnection(val allowed: Boolean, val metered: Boolean, val onWifi: Boolean)

object BrainNetPolicy {

    /** Decimal megabytes, the number a person reads on a data plan. */
    fun megabytes(bytes: Long): Long = bytes / 1_000_000L

    fun decide(isMetered: Boolean, onWifi: Boolean): BrainNetVerdict =
        if (onWifi || !isMetered) BrainNetVerdict.ALLOW else BrainNetVerdict.NEEDS_WIFI

    /** Shown on the screen before anything starts. */
    fun sizeLine(bytes: Long): String =
        "حجم الملف ${megabytes(bytes)} ميجا ($bytes بايت)"

    /** Shown when a metered connection stops the download. */
    fun refusal(bytes: Long): String =
        "الموديل ${megabytes(bytes)} ميجا، ومش هينزل على بيانات الموبايل. وصّل واي فاي وابدأ تاني، أو دوس استنى الواي فاي."

    fun waiting(seconds: Long): String = "مستني واي فاي… ($seconds ثانية)"
}
