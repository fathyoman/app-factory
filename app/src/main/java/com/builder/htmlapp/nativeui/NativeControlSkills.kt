package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.ToolSkill

/**
 * تحكم من غير ما فا يدخل الإعدادات: أمر واحد كل مرة.
 *
 * الأفعال المتاحة (وكلها فوق حاجات موجودة في التطبيق، مفيش مسار جديد):
 * - `dev_options` · `notif_access`: بيفتحوا شاشات نظام. **بيوسّعوا صلاحيات**، فبيتقال صريح
 *   في الكارت إن اللي جوه الشاشة دي إذن واسع، وفا هو اللي بيقرر.
 * - `labs_run` · `labs_undo`: تشغيل/تراجع أداة Labs بمعرّفها (اللي في `Labs`).
 * - `labs_list`: قراءة قايمة أدوات Labs المتاحة — قراءة بس، مفيش كارت.
 *
 * أي فعل بيغيّر حاجة على الجهاز بيمر من [PendingActions].
 */
object NativeControlSkills {

    const val ARG_ACTION = "action"
    const val ARG_ID = "id"
    const val ARG_ARG = "arg"

    /** نتيجة فعل. */
    data class Done(val ok: Boolean, val text: String)

    /** اللي الأداة محتاجاه من الجهاز. */
    interface Control {
        fun openDevOptions(): Boolean
        fun openNotifAccess(): Boolean
        fun labsList(): String
        fun labsRun(id: String, arg: String): LabResult
        fun labsUndo(id: String, arg: String): LabResult
    }

    val ACTIONS = listOf("dev_options", "notif_access", "labs_list", "labs_run", "labs_undo")

    fun build(enabled: Boolean, control: Control?, now: () -> Long): List<ToolSkill> {
        if (!enabled || control == null) return emptyList()
        return listOf(object : ToolSkill {
            override val id: String = "phone_control"

            override val description: String
                get() = "نفّذ أمر تحكم واحد من غير ما تفتح الإعدادات. الوسيط " + ARG_ACTION + " واحد من: " +
                    ACTIONS.joinToString(", ") + ". وlabs_run/labs_undo بياخدوا " + ARG_ID +
                    " و" + ARG_ARG + " كمان."

            override fun risk(args: Map<String, String>): Risk = Risk.SAFE

            override fun execute(args: Map<String, String>): Pair<Boolean, String> {
                val action = args[ARG_ACTION]?.trim()?.lowercase().orEmpty()
                if (action.isEmpty()) return false to ("محتاج الأمر: " + ACTIONS.joinToString(", "))
                return when (action) {
                    "labs_list" -> {
                        val list = try { control.labsList() } catch (t: Throwable) { "" }
                        if (list.isBlank()) false to "مقدرتش أقرا قايمة أدوات Labs."
                        else true to list
                    }
                    "dev_options", "notif_access" -> {
                        val (title, what, warn) = if (action == "dev_options") {
                            Triple("خيارات المطور", "أفتح شاشة خيارات المطور", "الشاشة دي فيها إعدادات تخريبية للنظام.")
                        } else {
                            Triple("إذن الإشعارات", "أفتح شاشة الوصول للإشعارات",
                                "الشاشة دي بتدي تطبيق يقدر يقرا كل إشعاراتك — إذن واسع.")
                        }
                        val card = PendingActions.create(title, what + " — " + warn, now()) {
                            val opened = if (action == "dev_options") control.openDevOptions() else control.openNotifAccess()
                            if (opened) true to ("فتحت " + title + ". الباقي بإيدك إنت.")
                            else false to ("مقدرتش أفتح شاشة " + title + "، فما اعتبرتوش حصل.")
                        }
                        false to ("مستني موافقتك: " + what + ".\n" + warn + "\n" +
                            "دوس «" + card.approveLabel + "» وأنا أفتح، أو «" + card.cancelLabel + "» وأنا ألغي.")
                    }
                    "labs_run", "labs_undo" -> {
                        val id = args[ARG_ID]?.trim().orEmpty()
                        if (id.isEmpty()) return false to "محتاج معرّف الأداة (id) من labs_list."
                        val arg = args[ARG_ARG]?.trim().orEmpty()
                        val what = if (action == "labs_run") "أشغّل أداة Labs «" + id + "»" else "أتراجع عن «" + id + "»"
                        val card = PendingActions.create("Labs", what, now()) {
                            val r = try {
                                if (action == "labs_run") control.labsRun(id, arg) else control.labsUndo(id, arg)
                            } catch (t: Throwable) {
                                LabResult(false, "الأداة وقعت: " + (t.message ?: t.javaClass.simpleName))
                            }
                            /* النتيجة من التنفيذ نفسه (LabResult)، مش من كلمات في النص. */
                            r.ok to r.text
                        }
                        false to ("مستني موافقتك: " + what + ".\n" +
                            "دوس «" + card.approveLabel + "» وأنا أنفّذ، أو «" + card.cancelLabel + "» وأنا ألغي.")
                    }
                    else -> false to ("الأمر «" + action + "» مش موجود. المتاح: " + ACTIONS.joinToString(", "))
                }
            }
        })
    }

    fun ids(enabled: Boolean, control: Control?): List<String> = build(enabled, control) { 0L }.map { it.id }
}
