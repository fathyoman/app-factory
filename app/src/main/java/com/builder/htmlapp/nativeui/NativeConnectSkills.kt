package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.ToolSkill

/**
 * وصل نوفا بالموبايل عن طريق التصحيح اللاسلكي (نفس «الربط بضغطة» اللي في شاشة الإعدادات).
 *
 * مش بينجح بالكلام: بعد ما السلسلة تخلص، بنقرا الحالة الحقيقية — اتّربط؟ اتوصل؟ ولو لأ،
 * آخر مرحلة وصلها والسبب. المراحل بتتقال واحدة واحدة عشان فا يعرف وقف فين.
 */
object NativeConnectSkills {

    /** أقصى وقت بنستنى فيه السلسلة. */
    const val TIMEOUT_MS = 25_000L

    /** نتيجة محاولة الربط. */
    data class Result(
        val stages: List<String>,
        val paired: Boolean,
        val connected: Boolean,
        val why: String
    )

    /** اللي الأداة محتاجاه من مسار الربط الموجود في التطبيق. */
    interface Link {
        /** خدمة إمكانية الوصول شغالة؟ من غيرها مفيش قراءة للكود. */
        fun accessibilityOn(): Boolean

        /** بيشغّل سلسلة الربط ويرجّع النتيجة الحقيقية بعدها. */
        fun run(timeoutMs: Long): Result
    }

    fun build(enabled: Boolean, link: Link?, now: () -> Long): List<ToolSkill> {
        if (!enabled || link == null) return emptyList()
        return listOf(object : ToolSkill {
            override val id: String = "connect_phone"

            override val description: String
                get() = "وصّل نوفا بالموبايل عن طريق التصحيح اللاسلكي: بيشغّل السلسلة ويقول كل مرحلة وصلت فين. مفيش وسايط."

            override fun risk(args: Map<String, String>): Risk = Risk.SAFE

            override fun execute(args: Map<String, String>): Pair<Boolean, String> {
                if (!link.accessibilityOn()) {
                    return false to ("خدمة إمكانية الوصول مش شغالة، فما أقدرش أقرا كود الربط. " +
                        "فا يفعّلها: إعدادات الجهاز ← إمكانية الوصول ← نوفا ← تشغيل.")
                }
                /* الربط بيفتح شاشات على الجهاز، فبيمر من الكارت. */
                val card = PendingActions.create(
                    "وصل نوفا بالموبايل",
                    "أشغّل سلسلة الربط بالتصحيح اللاسلكي (لحد ٢٥ ثانية) وأقولك كل مرحلة وصلت فين",
                    now()
                ) {
                    val r = link.run(TIMEOUT_MS)
                    true to text(r)
                }
                return false to ("مستني موافقتك: أشغّل سلسلة الربط بالتصحيح اللاسلكي.\n" +
                    "دوس «" + card.approveLabel + "» وأنا أبدأ، أو «" + card.cancelLabel + "» وأنا ألغي.")
            }
        })
    }

    fun ids(enabled: Boolean, link: Link?): List<String> = build(enabled, link) { 0L }.map { it.id }

    /** نص النتيجة — دالة خالصة عشان تتقاس لوحدها. */
    fun text(r: Result): String {
        val sb = StringBuilder()
        if (r.stages.isEmpty()) sb.append("مافيش مرحلة اتسجلت.")
        else sb.append("المراحل:\n").append(r.stages.joinToString("\n") { "- " + it })
        sb.append("\n")
        sb.append(
            when {
                r.connected -> "النتيجة: نوفا متوصلة بالموبايل."
                r.paired -> "النتيجة: اتّربط، بس الاتصال مش قايم" + (if (r.why.isBlank()) "." else " (" + r.why + ").")
                else -> "النتيجة: ماحصلش ربط" + (if (r.why.isBlank()) "." else " (" + r.why + ").")
            }
        )
        return sb.toString()
    }
}
