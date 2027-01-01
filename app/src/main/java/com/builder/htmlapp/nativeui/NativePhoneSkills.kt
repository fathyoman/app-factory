package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.ToolSkill

/**
 * أدوات التليفون اللي بتغيّر حاجة ظاهرة: فتح تطبيق، الفلاشة، وإشعار.
 *
 * قاعدة فا: أي حاجة بتغيّر حاجة على الجهاز بتتقال قبل ما تتنفّذ. ففتح تطبيق وتشغيل الفلاشة
 * بيمروا من الكارت ([PendingActions]) — دوسة واحدة. الإشعار مش كارت: هو رسالة لفا نفسه،
 * ومحتواه هو اللي بيشوفه.
 *
 * مفيش «تم» من غير دليل: فتح التطبيق بيرجّع اسم اللي اتفتح فعلاً، والفلاشة بترجّع الحالة
 * اللي النظام قبله، والإشعار بيرجّع مرفوض لو الإشعارات مقفولة للتطبيق.
 */
object NativePhoneSkills {

    const val ARG_APP = "app"
    const val ARG_ON = "on"
    const val ARG_TITLE = "title"
    const val ARG_BODY = "body"

    /** اللي الأدوات محتاجاه من النظام. */
    interface Phone {
        /** بيفتح تطبيق بالاسم أو الحزمة ويرجّع اسم اللي اتفتح؛ null = مفيش تطبيق بالاسم ده. */
        fun openApp(name: String): String?

        /** إذن الكاميرا مقفول؟ الفلاشة على أجهزة كتير محتاجاه. */
        fun torchPermissionMissing(): Boolean = false

        /** true لو النظام قبل أمر الفلاشة (مش إثبات إن اللمبة نوّرت — مفيش قراءة للحالة هنا). */
        fun torch(on: Boolean): Boolean

        /** بيرجّع true بس لو الإشعارات مسموحة للتطبيق والإشعار اتبعت للنظام. */
        fun notify(title: String, body: String): Boolean
    }

    fun build(enabled: Boolean, phone: Phone?, now: () -> Long): List<ToolSkill> {
        if (!enabled || phone == null) return emptyList()
        return listOf(openAppTool(phone, now), torchTool(phone, now), notifyTool(phone))
    }

    fun ids(enabled: Boolean, phone: Phone?): List<String> = build(enabled, phone) { 0L }.map { it.id }

    private fun openAppTool(phone: Phone, now: () -> Long) = tool(
        "open_app",
        "افتح تطبيق على الموبايل. الوسيط " + ARG_APP + ": اسم التطبيق أو اسم الحزمة.",
        mapOf(ARG_APP to "اسم التطبيق")
    ) { args ->
        val name = args[ARG_APP]?.trim().orEmpty()
        if (name.isEmpty()) return@tool false to "محتاج اسم التطبيق."
        val card = PendingActions.create("فتح تطبيق", "أفتح «" + name + "»", now()) {
            val opened = phone.openApp(name)
            if (opened == null) false to ("مفيش تطبيق على الموبايل بالاسم «" + name + "»، فما فتحتش حاجة.")
            else true to ("فتحت " + opened + ".")
        }
        false to askFor(card, "أفتح «" + name + "»")
    }

    private fun torchTool(phone: Phone, now: () -> Long) = tool(
        "flashlight",
        "شغّل أو طفّي فلاشة الموبايل. الوسيط " + ARG_ON + ": on أو off.",
        mapOf(ARG_ON to "on أو off")
    ) { args ->
        val raw = args[ARG_ON]?.trim()?.lowercase().orEmpty()
        val on = when (raw) {
            "on", "true", "1", "شغل", "شغّل", "افتح" -> true
            "off", "false", "0", "طفي", "طفّي", "اقفل" -> false
            else -> return@tool false to "الوسيط " + ARG_ON + " لازم يكون on أو off."
        }
        if (phone.torchPermissionMissing()) {
            return@tool false to "إذن الكاميرا مقفول، والفلاشة على أجهزة كتير محتاجاه. " +
                "فا يفتحه من إعدادات التطبيق ← الأذونات ← الكاميرا."
        }
        val what = if (on) "أشغّل الفلاشة" else "أطفّي الفلاشة"
        val card = PendingActions.create("الفلاشة", what, now()) {
            if (phone.torch(on)) {
                true to ("أمر " + (if (on) "التشغيل" else "التطفية") + " وصل للنظام. " +
                    "دي مش قراءة للحالة — لو اللمبة مش نورت يبقى في تطبيق تاني ماسك الكاميرا.")
            } else {
                false to ("النظام رفض " + (if (on) "تشغيل" else "تطفية") + " الفلاشة، فما اعتبرتهاش حصلت.")
            }
        }
        false to askFor(card, what)
    }

    private fun notifyTool(phone: Phone) = tool(
        "notify",
        "اعرض إشعار على الموبايل دلوقت. الوسايط: " + ARG_TITLE + " (العنوان)، " + ARG_BODY + " (النص).",
        mapOf(ARG_TITLE to "العنوان", ARG_BODY to "النص")
    ) { args ->
        val title = args[ARG_TITLE]?.trim().orEmpty()
        val body = args[ARG_BODY]?.trim().orEmpty()
        if (title.isEmpty() && body.isEmpty()) return@tool false to "مفيش عنوان ولا نص."
        if (phone.notify(title.ifEmpty { "نوفا" }, body)) true to "الإشعار اتبعت للنظام."
        else false to "الإشعارات مقفولة للتطبيق، فالإشعار ما اتبعتش. فا يفتحها من إعدادات التطبيق ← الإشعارات."
    }

    private fun askFor(card: PendingActions.Card, desc: String): String =
        "مستني موافقتك: " + desc + ".\nالكارت جاهز — دوس «" + card.approveLabel +
            "» وأنا أنفّذ، أو «" + card.cancelLabel + "» وأنا ألغي."

    private fun tool(
        id: String,
        description: String,
        required: Map<String, String>,
        run: (Map<String, String>) -> Pair<Boolean, String>
    ): ToolSkill = object : ToolSkill {
        override val id: String get() = id
        override val description: String
            get() = if (required.isEmpty()) description
            else description + " الوسايط المطلوبة: " + required.keys.joinToString(", ") + "."
        override fun risk(args: Map<String, String>): Risk = Risk.SAFE
        override fun execute(args: Map<String, String>): Pair<Boolean, String> = run(args)
    }
}
