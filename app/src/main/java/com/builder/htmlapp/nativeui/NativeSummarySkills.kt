package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.ToolSkill

/**
 * ملخص الصبح: اللي مستني فا النهاردة، من بياناته هو — مش من كلام عام.
 *
 * بيجمع من حاجتين موجودين: التذكيرات المستنية ([NativeReminderSkills.Reminders]) والمهام
 * اللي لسه ماخلصتش + الروتين اليومي من المخزن. مفيش بيانات = بيقول «مفيش»، مش بيخترع.
 */
object NativeSummarySkills {

    const val CAP = 5

    fun build(enabled: Boolean, store: NovaStore?, reminders: NativeReminderSkills.Reminders?): List<ToolSkill> {
        if (!enabled || store == null || reminders == null) return emptyList()
        return listOf(object : ToolSkill {
            override val id: String = "morning_summary"

            override val description: String
                get() = "ملخص قصير: التذكيرات المستنية، المهام اللي ماخلصتش، والروتين. مفيش وسايط."

            override fun risk(args: Map<String, String>): Risk = Risk.SAFE

            override fun execute(args: Map<String, String>): Pair<Boolean, String> = true to text(store, reminders)
        })
    }

    fun ids(enabled: Boolean, store: NovaStore?, reminders: NativeReminderSkills.Reminders?): List<String> =
        build(enabled, store, reminders).map { it.id }

    /** النص نفسه — دالة خالصة عشان تتقاس لوحدها. */
    fun text(store: NovaStore, reminders: NativeReminderSkills.Reminders): String {
        val sb = StringBuilder("صباح الخير يا فا.")
        var anything = false

        val rem = try { reminders.pending() } catch (t: Throwable) { emptyList() }
        if (rem.isNotEmpty()) {
            anything = true
            sb.append("\nتذكيرات مستنية (").append(rem.size).append("):")
            for (r in rem.sortedBy { it.dueAt }.take(CAP)) {
                sb.append("\n- ").append(reminders.format(r.dueAt)).append(" · ").append(r.text)
            }
            if (rem.size > CAP) sb.append("\n- …و").append(rem.size - CAP).append(" كمان")
        }

        val open = try {
            store.readAll("tasks").filter { it.number("done") == 0L }
        } catch (t: Throwable) {
            emptyList()
        }
        if (open.isNotEmpty()) {
            anything = true
            sb.append("\nمهام ماخلصتش (").append(open.size).append("):")
            for (t in open.take(CAP)) sb.append("\n- ").append(t.text("title"))
            if (open.size > CAP) sb.append("\n- …و").append(open.size - CAP).append(" كمان")
        }

        val routines = try { store.readAll("routines") } catch (t: Throwable) { emptyList() }
        if (routines.isNotEmpty()) {
            anything = true
            sb.append("\nروتين اليوم (").append(routines.size).append("):")
            for (r in routines.take(CAP)) {
                sb.append("\n- ").append(r.text("time_hhmm")).append(" · ").append(r.text("prompt"))
            }
        }

        if (!anything) sb.append("\nمفيش تذكيرات مستنية ولا مهام مفتوحة ولا روتين مسجّل.")
        return sb.toString()
    }
}
