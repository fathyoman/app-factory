package com.builder.htmlapp.localbrain

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * The one place the tool loop asks the phone owner before it acts.
 *
 * Only three kinds of tool get here — send, delete, and a change to the device; money is refused
 * outright before the question is even asked, and everything else runs without asking. That split
 * lives in [ToolSkillAdapter.needsApproval]; this object only carries the question and the wait.
 *
 * Three outcomes, and the difference matters:
 *  - APPROVED: the owner tapped «موافق».
 *  - DENIED: the owner tapped «رفض», or the question could not be shown at all (fail-closed).
 *  - NO_ANSWER: nobody tapped inside [WAIT_MS]. The loop stops with one Arabic line instead of
 *    reading silence as consent, and the notification stays where it is until it is tapped.
 *
 * The answer travels back as a broadcast this object listens for only while it is waiting, so a tap
 * after the wait reaches nobody: no tool runs late in a conversation that has moved on. The screen
 * is not involved at all — nothing in the page can answer a question the owner was asked.
 */
object ToolApproval {
    /** Three minutes: enough time to pick the phone up, short enough that a task never hangs. */
    const val WAIT_MS = 3L * 60L * 1000L

    private const val ACTION = "com.builder.htmlapp.TOOL_APPROVAL"
    private const val CHANNEL = "gate"
    private const val NOTIFICATION_ID = 7105
    private const val EXTRA_ID = "tool_qid"
    private const val EXTRA_TOKEN = "tool_token"
    private const val EXTRA_YES = "tool_yes"

    private class Ask(val token: String) {
        val latch = CountDownLatch(1)

        @Volatile
        var answer: Approval = Approval.NO_ANSWER
    }

    private val asks = ConcurrentHashMap<String, Ask>()
    private val seq = AtomicLong(0)

    /**
     * Asks, and blocks this tool step until the owner answers or the wait runs out.
     * A question that cannot be shown is a refusal, never a pass.
     */
    @JvmStatic
    fun ask(ctx: Context, label: String): Approval = ask(ctx, label, WAIT_MS)

    /**
     * The same question with a caller-chosen wait. The cloud path passes a shorter one: it is rare,
     * and blocking its thread for three minutes is not worth it.
     */
    @JvmStatic
    fun ask(ctx: Context, label: String, waitMs: Long): Approval {
        val app = ctx.applicationContext
        val qid = "tool-" + seq.incrementAndGet()
        val a = Ask(UUID.randomUUID().toString().replace("-", "").substring(0, 16))
        asks[qid] = a
        val recv = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                val got = i ?: return
                if (got.getStringExtra(EXTRA_ID) != qid) return
                answer(qid, got.getStringExtra(EXTRA_TOKEN) ?: "", got.getBooleanExtra(EXTRA_YES, false))
            }
        }
        val shown = try {
            if (Build.VERSION.SDK_INT >= 33) {
                app.registerReceiver(recv, IntentFilter(ACTION), Context.RECEIVER_NOT_EXPORTED)
            } else {
                app.registerReceiver(recv, IntentFilter(ACTION))
            }
            show(app, qid, a.token, text(label))
        } catch (t: Throwable) {
            false
        }
        if (!shown) {
            asks.remove(qid)
            try { app.unregisterReceiver(recv) } catch (_: Throwable) { }
            return Approval.DENIED
        }
        val got = try {
            a.latch.await(waitMs, TimeUnit.MILLISECONDS)
        } catch (t: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        asks.remove(qid)
        try { app.unregisterReceiver(recv) } catch (_: Throwable) { }
        /* المهلة خلصت: الإشعار بيتشال كمان. إشعار بزرارين مابيعملوش حاجة بيكسّر ثقة صاحبه. */
        if (!got) cancel(app)
        return if (got) a.answer else Approval.NO_ANSWER
    }

    private fun cancel(c: Context) {
        try {
            (c.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)?.cancel(NOTIFICATION_ID)
        } catch (_: Throwable) { }
    }

    /** A tap on the notification. The token binds it to the exact question that was asked. */
    private fun answer(id: String, token: String, approved: Boolean) {
        val a = asks[id] ?: return
        if (a.token != token) return
        asks.remove(id)
        a.answer = if (approved) Approval.APPROVED else Approval.DENIED
        a.latch.countDown()
    }

    private fun show(c: Context, qid: String, token: String, body: String): Boolean {
        return try {
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(NotificationChannel(
                    CHANNEL, "الموافقة على الأفعال", NotificationManager.IMPORTANCE_HIGH))
            }
            val b = if (Build.VERSION.SDK_INT >= 26) {
                Notification.Builder(c, CHANNEL)
            } else {
                Notification.Builder(c)
            }
            b.setContentTitle("Nova مستني موافقتك")
                .setContentText(body)
                .setStyle(Notification.BigTextStyle().bigText(body))
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                /* جسم الإشعار مش موافقة: دوسة عابرة عشان تشوف إيه ده مش إذن بتنفيذ إرسال أو حذف.
                   الموافقة من زرار «موافق» بس، والرفض من «رفض» بس. */
                .addAction(Notification.Action.Builder(null, "موافق", tap(c, qid, token, true, 7107)).build())
                .addAction(Notification.Action.Builder(null, "رفض", tap(c, qid, token, false, 7108)).build())
            nm.notify(NOTIFICATION_ID, b.build())
            true
        } catch (t: Throwable) {
            false
        }
    }

    private fun tap(c: Context, qid: String, token: String, yes: Boolean, code: Int): PendingIntent {
        val i = Intent(ACTION)
        i.setPackage(c.packageName)
        i.putExtra(EXTRA_ID, qid)
        i.putExtra(EXTRA_TOKEN, token)
        i.putExtra(EXTRA_YES, yes)
        return PendingIntent.getBroadcast(c, code, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** اللي بيظهر في الإشعار: اسم الأداة والوسايط اللي الموديل طلبها، من غير أي تنفيذ. */
    private fun text(label: String): String =
        "نوفا عايز ينفّذ: " + label + "\nمن غير موافقتك مش هيتنفّذ حاجة."
}
