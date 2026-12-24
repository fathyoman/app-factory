package com.builder.htmlapp.engine

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.builder.htmlapp.NotificationReceiver
import java.io.File

/**
 * منبه الوعد (٢٤ ديسمبر).
 *
 * الهدف: الوعد اللي نوفا قالته يوصل للمستخدم في وقته من غير ما التطبيق يبقى فاتح.
 *
 * ليه مفيش receiver جديد؟ لأن `AndroidManifest.xml` ملف محمي عند الحارس، وأي
 * تسجيل receiver جديد محتاج تعديل فيه. فبنستخدم `NotificationReceiver` الموجود
 * أصلاً: بيبني نوتيفيكيشن من (title, body, id) وخلاص لما `kind` مش من الأنواع
 * المعروفة بتاعته. مش بنلمسه ولا بنغيّر فيه حاجة — بنبعتله Intent.
 *
 * Doze: بنجرّب `setExactAndAllowWhileIdle`، ولو النظام رافض (SCHEDULE_EXACT_ALARM
 * مش ممنوح على أندرويد ١٢+) بنرجع لـ`setAndAllowWhileIdle` — تقريبي، بس بيصحّي
 * الجهاز من Doze. الفرق بيتقال في التقرير، مش بيتخبّى.
 *
 * اللي المنبه مابيعملهوش: تسجيل MISSED. ده بيحصل أول ما التطبيق يفتح
 * ([armAll] بتنادي [PromiseLedger.sweepMissed])، لأن مفيش receiver بيصحّى
 * التطبيق بعد الريستارت من غير تعديل المانيفست.
 */
object PromiseAlarm {

    /** أول رقم طلب للمنبهات. بعيد عن أرقام المنبهات التانية في التطبيق. */
    private const val BASE = 70_000

    fun ledger(ctx: Context): PromiseLedger = PromiseLedger(File(ctx.filesDir, "promises.json"))

    /** بيظبّط منبه لواحد. بيرجّع false لو النظام مش سامح بأي نوع منبه. */
    fun schedule(ctx: Context, id: Int, text: String, dueAt: Long): Boolean {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        val pi = alarmIntent(ctx, id, text)
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        return try {
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, dueAt, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, dueAt, pi)
            true
        } catch (e: SecurityException) {
            /* الإذن اتسحب بين السؤال والتنفيذ: بنرجع للتقريبي بدل ما نرمي. */
            try {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, dueAt, pi)
                true
            } catch (e2: Exception) {
                false
            }
        } catch (e: Exception) {
            false
        }
    }

    /** بيلغي منبه الوعد (لما يتعمل أو يتلغى). */
    fun cancel(ctx: Context, id: Int) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        try {
            am.cancel(alarmIntent(ctx, id, ""))
        } catch (e: Exception) {
            /* مفيش منبه أصلاً: مفيش حاجة تتلغي. */
        }
    }

    /**
     * بيعيد تعميل كل الوعود المستنية، وبيسجّل اللي فات.
     * بيتنادى أول ما التطبيق يفتح، وبعد أي أمر على الوعود.
     * بيرجّع عدد المنبهات اللي اتظبّطت.
     */
    fun armAll(ctx: Context, now: Long = System.currentTimeMillis()): Int {
        val l = ledger(ctx)
        l.sweepMissed(now)
        var n = 0
        for (p in l.all()) {
            when {
                p.state != PromiseLedger.State.PENDING -> cancel(ctx, p.id)
                /* وقته جه والتطبيق كان مقفول: بيتقال دلوقتي، مش بيتجاهل. */
                p.dueAt <= now -> if (schedule(ctx, p.id, p.text, now + 1_000L)) n++
                else -> if (schedule(ctx, p.id, p.text, p.dueAt)) n++
            }
        }
        return n
    }

    /**
     * الـPendingIntent اللي بيصحّى [NotificationReceiver]. المحتوى نفسه بيتحط هنا
     * عشان النوتيفيكيشن تشتغل والتطبيق مقفول.
     */
    private fun alarmIntent(ctx: Context, id: Int, text: String): PendingIntent {
        val i = Intent(ctx, NotificationReceiver::class.java)
        i.putExtra("title", "وعدك")
        i.putExtra("body", text)
        i.putExtra("id", BASE + id)
        /* kind مش فاضي عشان NotificationReceiver ميسجّلش الوعد كتذكير عادي. */
        i.putExtra("kind", "promise")
        var flags = PendingIntent.FLAG_UPDATE_CURRENT
        if (Build.VERSION.SDK_INT >= 23) flags = flags or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(ctx, BASE + id, i, flags)
    }
}
