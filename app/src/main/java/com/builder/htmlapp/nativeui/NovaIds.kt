package com.builder.htmlapp.nativeui

import java.util.concurrent.atomic.AtomicInteger

/**
 * أرقام الإشعارات والتنبيهات.
 *
 * العيب القديم: كل الإشعارات كانت بتروح برقم ١، فإشعار بيغطي على اللي قبله؛ وكل تنبيه مكاني
 * كان بيروح بنفس الرقم، فالتاني بيلغي الأول بصمت.
 *
 * القاعدة: رقم لكل طلب، وبيتولّد من مكان واحد.
 */
object NovaIds {

    /** أول رقم للإشعارات العادية (بعيد عن أرقام التطبيق التانية زي ٧٠٠٠٠ للوعود). */
    private const val NOTIFY_BASE = 100_000

    /** أول رقم للتنبيهات المكانية. */
    private const val PLACE_BASE = 200_000

    private val notifySeq = AtomicInteger(NOTIFY_BASE)
    private val placeSeq = AtomicInteger(PLACE_BASE)

    fun notification(): Int = notifySeq.incrementAndGet()

    /** رقم التنبيه المكاني مشتق من المكان نفسه: نفس المكان = نفس الرقم (بيتحدّث)، ومكان تاني = رقم تاني. */
    fun place(label: String, lat: Double, lon: Double): Int {
        val h = (label + "|" + Math.round(lat * 10_000) + "|" + Math.round(lon * 10_000)).hashCode()
        return PLACE_BASE + (h and 0x3FFF)
    }

    /** رقم متسلسل للتنبيهات المكانية اللي مش مربوطة بمكان معيّن. */
    fun nextPlace(): Int = placeSeq.incrementAndGet()
}
