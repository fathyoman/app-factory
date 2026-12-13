package com.builder.htmlapp.life

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import com.builder.htmlapp.MainActivity
import java.util.Calendar
import java.util.TimeZone

/** القلب: يسمع أحداث الجهاز، يحدّث الحالة، ويعرضها. */
class NovaPulse(private val ctx: Context, private val show: (face: String, mood: String) -> Unit) {

    /** جسر لجافا: Java ما بيعرفش يعمل lambda لـKotlin function type، فبتتنادى من الخدمة. */
    interface Show {
        fun show(face: String, mood: String)
    }

    constructor(ctx: Context, show: Show) : this(ctx, { f, m -> show.show(f, m) })

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val sense = when (i.action) {
                Intent.ACTION_POWER_CONNECTED -> Sense.PLUGGED
                Intent.ACTION_POWER_DISCONNECTED -> Sense.UNPLUGGED
                Intent.ACTION_BATTERY_LOW -> Sense.BATTERY_LOW
                Intent.ACTION_SCREEN_ON -> Sense.SCREEN_ON
                else -> Sense.TICK
            }
            beat(sense)
        }
    }
    private var on = false

    fun start() {
        if (on) return
        val f = IntentFilter()
        listOf(Intent.ACTION_POWER_CONNECTED, Intent.ACTION_POWER_DISCONNECTED, Intent.ACTION_BATTERY_LOW,
            Intent.ACTION_SCREEN_ON, Intent.ACTION_TIME_TICK).forEach { f.addAction(it) }
        ctx.registerReceiver(receiver, f)
        on = true
        beat(Sense.TICK)
    }

    fun stop() {
        if (!on) return
        ctx.unregisterReceiver(receiver)
        on = false
    }

    private fun beat(sense: Sense) {
        val b = step(ctx, sense)
        show(b.face, b.mood)
        b.say?.let { say(b.face, it) }
    }

    private fun say(face: String, text: String) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel("life", "كلام نوفا", NotificationManager.IMPORTANCE_DEFAULT))
            android.app.Notification.Builder(ctx, "life")
        } else {
            @Suppress("DEPRECATION") android.app.Notification.Builder(ctx)
        }
        val open = PendingIntent.getActivity(ctx, 1102, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        builder.setContentTitle("$face نوفا").setContentText(text)
            .setSmallIcon(android.R.drawable.ic_dialog_info).setContentIntent(open).setAutoCancel(true)
        nm.notify(1102, builder.build())
    }

    companion object {
        /** خطوة واحدة: اقرأ الحالة المحفوظة، احسب، واحفظ. */
        @JvmStatic
        fun step(ctx: Context, sense: Sense): Beat {
            val p = ctx.getSharedPreferences("nova_life", 0)
            val old = LifeState(p.getInt("energy", 80), p.getLong("seen", 0), p.getLong("spoke", 0),
                p.getLong("day", 0), p.getInt("count", 0))
            val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val battery = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            val sticky = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val charging = (sticky?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
            val now = System.currentTimeMillis()
            val day = (now + TimeZone.getDefault().getOffset(now)) / 86_400_000L
            val b = NovaLife.beat(old, sense, now, Calendar.getInstance().get(Calendar.HOUR_OF_DAY), day, battery, charging)
            val s = b.state
            p.edit().putInt("energy", s.energy).putLong("seen", s.lastSeen).putLong("spoke", s.lastSpoke)
                .putLong("day", s.day).putInt("count", s.spokenToday).apply()
            return b
        }
    }
}
