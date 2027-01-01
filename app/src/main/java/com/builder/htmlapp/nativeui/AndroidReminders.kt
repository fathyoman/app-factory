package com.builder.htmlapp.nativeui

import android.app.AlarmManager
import android.content.Context
import android.os.Build
import com.builder.htmlapp.engine.PromiseAlarm
import com.builder.htmlapp.engine.PromiseLedger
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * [NativeReminderSkills.Reminders] فوق سجل الوعود والمنبه الموجودين في التطبيق.
 *
 * التسجيل في [PromiseLedger] (ملف على الجهاز)، والمنبه في [PromiseAlarm] اللي بيستخدم
 * `NotificationReceiver` الموجود. القراءة الراجعة بتيجي من السجل بعد الحفظ — لو التذكير
 * مش موجود فيه بنرجّع null، مش «اتظبط».
 */
class AndroidReminders(private val ctx: Context) : NativeReminderSkills.Reminders {

    private fun ledger(): PromiseLedger = PromiseLedger(File(ctx.filesDir, "promises.json"))

    override fun schedule(text: String, seconds: Long): NativeReminderSkills.Reminder? {
        val app = ctx.applicationContext
        val dueAt = System.currentTimeMillis() + seconds * 1000L
        val l = ledger()
        val p = try { l.add(PromiseLedger.Due(text, dueAt)) } catch (t: Throwable) { null } ?: return null

        val armed = PromiseAlarm.schedule(app, p.id, p.text, p.dueAt)

        /* القراءة الراجعة: لازم التذكير يبقى في السجل بنفس الرقم والوقت. */
        val back = try { ledger().all().firstOrNull { it.id == p.id } } catch (t: Throwable) { null }
            ?: return null
        if (back.dueAt != p.dueAt) return null
        if (!armed) {
            /* اتحفظ في السجل بس المنبه ما اتظبطش: بنشيله عشان ما يبقاش سجل بيكدب. */
            try { ledger().cancel(p.id) } catch (t: Throwable) { }
            return null
        }
        val exact = try {
            val am = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            Build.VERSION.SDK_INT < 31 || am?.canScheduleExactAlarms() == true
        } catch (t: Throwable) {
            false
        }
        return NativeReminderSkills.Reminder(back.id, back.dueAt, exact)
    }

    override fun pending(): List<NativeReminderSkills.Item> {
        return try {
            ledger().pending().map { NativeReminderSkills.Item(it.id, it.text, it.dueAt) }
        } catch (t: Throwable) {
            emptyList()
        }
    }

    override fun cancel(id: Int): Boolean {
        val app = ctx.applicationContext
        return try {
            ledger().cancel(id)
            PromiseAlarm.cancel(app, id)
            ledger().pending().none { it.id == id }
        } catch (t: Throwable) {
            false
        }
    }

    /** الوقت **بيومه**: «النهاردة ٢٢:٣٠» أو «الأحد ٣ يناير ٢٢:٣٠» — مش ساعة لوحدها. */
    override fun format(dueAt: Long): String {
        return try {
            val cal = java.util.Calendar.getInstance()
            val now = cal.timeInMillis
            val sameDay = try {
                val a = java.util.Calendar.getInstance().apply { timeInMillis = now }
                val b = java.util.Calendar.getInstance().apply { timeInMillis = dueAt }
                a.get(java.util.Calendar.YEAR) == b.get(java.util.Calendar.YEAR) &&
                    a.get(java.util.Calendar.DAY_OF_YEAR) == b.get(java.util.Calendar.DAY_OF_YEAR)
            } catch (t: Throwable) {
                false
            }
            val time = SimpleDateFormat("HH:mm", Locale("ar")).format(Date(dueAt))
            if (sameDay) "النهاردة " + time
            else SimpleDateFormat("EEEE d MMMM HH:mm", Locale("ar")).format(Date(dueAt))
        } catch (t: Throwable) {
            dueAt.toString()
        }
    }
}
