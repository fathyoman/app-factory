package com.builder.htmlapp.band

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * One ongoing notification that moves while a task runs and removes itself when the task ends.
 *
 * It is low importance and silent on every update ([Notification.Builder.setOnlyAlertOnce]), because
 * it is a progress readout, not an interruption. Nothing about the task's content goes in it beyond
 * the line the page chose to show.
 *
 * If the phone will not show it - Android 13 without POST_NOTIFICATIONS, or the channel turned off -
 * [state] says [BandShape.IN_APP] and the page draws the band itself. The one thing this class never
 * does is go silent: [state] is always one of the two shapes.
 */
class LiveBand(private val context: Context) {

    companion object {
        const val CHANNEL = "nova_band"
        const val ID = 4101
        const val TITLE = "نوفا"
    }

    private val manager: NotificationManager?
        get() = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

    /** When the current task started, so the widget's state can carry the seconds it has been running. */
    private var startedAt = 0L

    private fun widgetState(running: Boolean): String {
        if (!running) return com.builder.htmlapp.NovaWidget.STATE_ANSWERED
        val seconds = if (startedAt <= 0L) 0L else (System.currentTimeMillis() - startedAt) / 1000L
        /* الحالة على الويدجت كلمة ثابتة + عدد ثواني. النص اللي الصفحة بتبعته (وممكن يكون فيه كلام
           فتحي) ما بيعدّيش من هنا خالص، لأن الويدجت بيبان على شاشة القفل. */
        return if (seconds > 0L) com.builder.htmlapp.NovaWidget.STATE_THINKING + " " + seconds + " ث"
        else com.builder.htmlapp.NovaWidget.STATE_THINKING
    }

    private fun permissionGranted(): Boolean {
        if (Build.VERSION.SDK_INT < BandShape.NEEDS_PERMISSION_FROM_SDK) return true
        return context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun notificationsEnabled(): Boolean {
        val m = manager ?: return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return m.areNotificationsEnabled()
        val ch = m.getNotificationChannel(CHANNEL) ?: return m.areNotificationsEnabled()
        return m.areNotificationsEnabled() && ch.importance != NotificationManager.IMPORTANCE_NONE
    }

    /** "notification" when the status bar will show it, "inapp" when the page has to draw it. */
    fun state(): String = BandShape.choose(Build.VERSION.SDK_INT, permissionGranted(), notificationsEnabled())

    private fun channel(m: NotificationManager) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (m.getNotificationChannel(CHANNEL) == null) {
            val ch = NotificationChannel(CHANNEL, "شريط المهمة", NotificationManager.IMPORTANCE_LOW)
            ch.setShowBadge(false)
            ch.enableVibration(false)
            ch.setSound(null, null)
            m.createNotificationChannel(ch)
        }
    }

    private fun builder(m: NotificationManager, text: String, done: Int, total: Int): Notification.Builder {
        val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(context, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(context)
        b.setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(TITLE)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(BandShape.ongoing(true))
            .setShowWhen(false)
        if (total > 0) b.setProgress(100, BandShape.percent(done, total), false)
        else b.setProgress(0, 0, true)
        return b
    }

    /** Start the band, or replace the line of one already running. False when it is not on the bar. */
    fun show(text: String, done: Int = 0, total: Int = 0): Boolean {
        if (startedAt <= 0L) startedAt = System.currentTimeMillis()
        com.builder.htmlapp.NovaWidget.push(context, widgetState(true))
        if (state() != BandShape.NOTIFICATION) return false
        val m = manager ?: return false
        return try {
            channel(m)
            m.notify(ID, builder(m, BandShape.line(done, total, text), done, total).build())
            true
        } catch (t: Throwable) {
            false
        }
    }

    /** Take the band away. Called when the task ends, and safe to call when it never started. */
    fun hide() {
        startedAt = 0L
        com.builder.htmlapp.NovaWidget.push(context, com.builder.htmlapp.NovaWidget.STATE_ANSWERED)
        try { manager?.cancel(ID) } catch (t: Throwable) {}
    }
}
