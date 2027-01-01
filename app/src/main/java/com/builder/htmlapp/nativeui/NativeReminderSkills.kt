package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.ToolSkill

/**
 * تذكير بعدد ثواني من دلوقت.
 *
 * الدليل: التذكير بيتكتب في سجل الوعود ([com.builder.htmlapp.engine.PromiseLedger]) وبيتقرا تاني
 * بعد الحفظ. الأداة بتقول إن التذكير **اتسجّل** والوقت اللي اتسجّل بيه، وبتقول كمان هل المنبه
 * دقيق ولا تقريبي (لأن إذن المنبهات الدقيقة ممكن يكون مقفول). اللي مابنقولوش: إن المنبه هيرن
 * — ده شغل النظام، ومفيش قراءة بترجّعه.
 */
object NativeReminderSkills {

    const val ARG_TITLE = "title"
    const val ARG_BODY = "body"
    const val ARG_SECONDS = "seconds"
    const val ARG_ID = "id"

    /** أقل وأكتر مدة مسموحة: من ثانية لحد ٣٠ يوم. */
    const val MIN_SECONDS = 1L
    const val MAX_SECONDS = 30L * 24 * 60 * 60

    /** اللي اتسجّل فعلاً. */
    data class Reminder(val id: Int, val dueAt: Long, val exact: Boolean)

    /** تذكير مستني زي ما هو في السجل. */
    data class Item(val id: Int, val text: String, val dueAt: Long)

    /** اللي الأداة محتاجاه من النظام. */
    interface Reminders {
        /** بيسجّل التذكير وبيقراه تاني؛ null = ماقدرش. */
        fun schedule(text: String, seconds: Long): Reminder?

        /** التذكيرات المستنية دلوقت. */
        fun pending(): List<Item>

        /** بيلغي تذكير وبيقرا السجل تاني؛ true = مش بقى مستني. */
        fun cancel(id: Int): Boolean

        /** تنسيق الوقت اللي فا يقراه. */
        fun format(dueAt: Long): String
    }

    fun build(enabled: Boolean, reminders: Reminders?): List<ToolSkill> {
        if (!enabled || reminders == null) return emptyList()
        return listOf(scheduleTool(reminders), listTool(reminders), cancelTool(reminders) { System.currentTimeMillis() })
    }

    private fun scheduleTool(reminders: Reminders) = object : ToolSkill {
            override val id: String = "schedule_reminder"

            override val description: String
                get() = "ظبّط تذكير بعد عدد ثواني من دلوقت. الوسايط: " + ARG_TITLE + " (العنوان)، " +
                    ARG_BODY + " (النص)، " + ARG_SECONDS + " (بعد كام ثانية)."

            override fun risk(args: Map<String, String>): Risk = Risk.SAFE

            override fun execute(args: Map<String, String>): Pair<Boolean, String> {
                val title = args[ARG_TITLE]?.trim().orEmpty()
                val body = args[ARG_BODY]?.trim().orEmpty()
                if (title.isEmpty() && body.isEmpty()) return false to "مفيش عنوان ولا نص للتذكير."
                val seconds = args[ARG_SECONDS]?.trim()?.toLongOrNull()
                    ?: return false to "محتاج عدد الثواني كرقم."
                if (seconds < MIN_SECONDS) return false to "المدة لازم تكون ثانية على الأقل."
                if (seconds > MAX_SECONDS) return false to "أقصى مدة ٣٠ يوم."

                val text = if (body.isEmpty()) title else title + " — " + body
                /* إضافة تذكير مش تغيير لحاجة موجودة، فمفيش كارت — بس بنقول اتسجّل إيه بالظبط. */
                val r = reminders.schedule(text, seconds)
                    ?: return false to "مقدرتش أسجّل التذكير، فما اعتبرتوش اتظبط."

                val when_ = reminders.format(r.dueAt)
                val accuracy = if (r.exact) "بالظبط" else "تقريبي (إذن المنبهات الدقيقة مقفول)"
                return true to ("اتسجّل تذكير رقم " + r.id + ": «" + text + "» بعد " + seconds + " ثانية — " + when_ +
                    "، " + accuracy + ". (اتقرا من سجل الوعود بعد الحفظ.)")
            }
    }

    private fun listTool(reminders: Reminders) = object : ToolSkill {
        override val id: String = "list_reminders"

        override val description: String
            get() = "اعرض التذكيرات المستنية. مفيش وسايط."

        override fun risk(args: Map<String, String>): Risk = Risk.SAFE

        override fun execute(args: Map<String, String>): Pair<Boolean, String> {
            val all = reminders.pending()
            if (all.isEmpty()) return true to "مفيش تذكيرات مستنية."
            val lines = all.sortedBy { it.dueAt }.map {
                "#" + it.id + " · " + reminders.format(it.dueAt) + " · " + it.text
            }
            return true to ("عندك " + all.size + " تذكير مستني:\n" + lines.joinToString("\n"))
        }
    }

    private fun cancelTool(reminders: Reminders, now: () -> Long) = object : ToolSkill {
        override val id: String = "cancel_reminder"

        override val description: String
            get() = "الغي تذكير مستني. الوسيط " + ARG_ID + " (رقم التذكير من list_reminders)."

        override fun risk(args: Map<String, String>): Risk = Risk.SAFE

        override fun execute(args: Map<String, String>): Pair<Boolean, String> {
            val id = args[ARG_ID]?.trim()?.toIntOrNull()
                ?: return false to "محتاج رقم التذكير كرقم."
            val item = reminders.pending().firstOrNull { it.id == id }
                ?: return false to ("مفيش تذكير مستني برقم " + id + ".")
            /* إلغاء تذكير بيشيل حاجة موجودة، فبيمر من الكارت. */
            val card = PendingActions.create("إلغاء تذكير", "ألغي تذكير «" + item.text + "» (" + reminders.format(item.dueAt) + ")", now()) {
                if (reminders.cancel(id) && reminders.pending().none { it.id == id }) {
                    true to ("اتلغى تذكير #" + id + " («" + item.text + "»).")
                } else {
                    false to ("التذكير #" + id + " لسه مستني، فما اعتبرتوش اتلغى.")
                }
            }
            return false to ("مستني موافقتك: ألغي تذكير «" + item.text + "» (" + reminders.format(item.dueAt) + ").\n" +
                "دوس «" + card.approveLabel + "» وأنا أنفّذ، أو «" + card.cancelLabel + "» وأنا ألغي.")
        }
    }

    fun ids(enabled: Boolean, reminders: Reminders?): List<String> = build(enabled, reminders).map { it.id }
}
