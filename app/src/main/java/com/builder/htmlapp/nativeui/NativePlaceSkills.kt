package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.ToolSkill

/**
 * تنبيه مكاني: لما فا يوصل مكان (أو يخرج منه) يوصله إشعار.
 *
 * محتاج إحداثيات صريحة ([ARG_LAT], [ARG_LON]) — مفيش تخمين لاسم مكان من غير خريطة.
 * ومحتاج إذن الموقع الدقيق. لو الإذن مش مدّي، الأداة بتقول كده ومابتظبطش حاجة، لأن تنبيه
 * مكاني من غير موقع = وعد مش هيتنفّذ.
 */
object NativePlaceSkills {

    const val ARG_LABEL = "place"
    const val ARG_LAT = "lat"
    const val ARG_LON = "lon"
    const val ARG_RADIUS = "radius"
    const val DEFAULT_RADIUS = 150f

    /** اللي الأداة محتاجاه من النظام. */
    interface Places {
        /** إذن الموقع الدقيق مدّي؟ */
        fun permitted(): Boolean

        /** إذن الموقع «دائماً» (الخلفية) مدّي؟ من غيره التنبيه مايشتغلش والتطبيق مقفول. */
        fun backgroundPermitted(): Boolean = false

        /** بيظبّط التنبيه ويرجّع true لو النظام قبله. */
        fun arm(label: String, lat: Double, lon: Double, radius: Float): Boolean
    }

    fun build(enabled: Boolean, places: Places?, now: () -> Long): List<ToolSkill> {
        if (!enabled || places == null) return emptyList()
        return listOf(object : ToolSkill {
            override val id: String = "add_place_alert"

            override val description: String
                get() = "نبّهني لما أوصل مكان. الوسايط: " + ARG_LABEL + " (اسم المكان)، " +
                    ARG_LAT + " و" + ARG_LON + " (إحداثيات)، " + ARG_RADIUS + " (متر، اختياري)."

            override fun risk(args: Map<String, String>): Risk = Risk.SAFE

            override fun execute(args: Map<String, String>): Pair<Boolean, String> {
                val label = args[ARG_LABEL]?.trim().orEmpty()
                if (label.isEmpty()) return false to "محتاج اسم المكان."
                val lat = args[ARG_LAT]?.trim()?.toDoubleOrNull()
                    ?: return false to "محتاج خط العرض (lat) كرقم."
                val lon = args[ARG_LON]?.trim()?.toDoubleOrNull()
                    ?: return false to "محتاج خط الطول (lon) كرقم."
                if (lat < -90 || lat > 90) return false to "خط العرض لازم يكون بين -90 و90."
                if (lon < -180 || lon > 180) return false to "خط الطول لازم يكون بين -180 و180."
                val radius = (args[ARG_RADIUS]?.trim()?.toFloatOrNull() ?: DEFAULT_RADIUS)
                    .coerceIn(50f, 5_000f)

                if (!places.permitted()) {
                    return false to "إذن الموقع الدقيق مش مدّي، فما ظبطتش تنبيه مكاني. " +
                        "فا يفتحه من إعدادات التطبيق ← الأذونات ← الموقع."
                }

                val desc = "أنبّهك لما توصل «" + label + "» في نطاق " + radius.toInt() + " متر"
                val card = PendingActions.create("تنبيه مكاني", desc, now()) {
                    if (places.arm(label, lat, lon, radius)) {
                        val caveat = if (places.backgroundPermitted()) ""
                        else " — بس إذن الموقع «دائماً» مش مدّي، فالتنبيه مايشتغلش والتطبيق مقفول. " +
                            "لو عايزه يشتغل في أي وقت: إعدادات التطبيق ← الأذونات ← الموقع ← السماح دائماً."
                        true to ("التنبيه المكاني اتظبط: «" + label + "» في نطاق " + radius.toInt() +
                            " متر. (النظام قبل التنبيه.)" + caveat)
                    } else {
                        false to "النظام رفض التنبيه المكاني، فما اعتبرتوش اتظبط."
                    }
                }
                return false to ("مستني موافقتك: " + desc + ".\n" +
                    "دوس «" + card.approveLabel + "» وأنا أنفّذ، أو «" + card.cancelLabel + "» وأنا ألغي.")
            }
        })
    }

    fun ids(enabled: Boolean, places: Places?): List<String> = build(enabled, places) { 0L }.map { it.id }
}
