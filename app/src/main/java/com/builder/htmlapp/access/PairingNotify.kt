package com.builder.htmlapp.access

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput

/**
 * The pairing step as one notification in the top bar, the way Shizuku does it: it is posted the
 * moment the wireless-debugging page opens, it carries a text field for the six digits, and its send
 * action pairs on the spot. The owner does not go looking for another screen or another field.
 *
 * The code is the pairing secret. It is read from the reply the owner typed, used once, and never
 * stored: [PairingReplyReceiver] hands it straight to [Access.pair].
 */
internal object PairingNotify {

    const val CHANNEL = "nova_pair"
    const val ID = 4711
    const val KEY_CODE = "nova_pair_code"
    const val ACTION_REPLY = "nova.bridge.PAIR_CODE"

    /** True when the phone will actually show the notification (Android 13+ needs the grant). */
    fun allowed(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    /** Posts the notification that holds the code field. Safe to call again: it replaces itself. */
    fun post(ctx: Context, text: String = "اكتب الكود اللي على شاشة الإقران (٦ أرقام) ودوس إرسال.") {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = nm.getNotificationChannel(CHANNEL)
            if (ch == null) {
                val fresh = NotificationChannel(CHANNEL, "إقران Nova", NotificationManager.IMPORTANCE_HIGH)
                fresh.description = "خطوة إقران واحدة: الكود وبس."
                fresh.setShowBadge(false)
                nm.createNotificationChannel(fresh)
            } else if (ch.importance < NotificationManager.IMPORTANCE_HIGH) {
                // An old channel keeps its importance, so raise it or the field never appears at the top.
                ch.importance = NotificationManager.IMPORTANCE_HIGH
                nm.createNotificationChannel(ch)
            }
        }
        val reply = PendingIntent.getBroadcast(
            ctx, 2,
            Intent(ctx, PairingReplyReceiver::class.java).setAction(ACTION_REPLY),
            PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
        )
        val input = RemoteInput.Builder(KEY_CODE)
            .setLabel("الكود السداسي")
            .setAllowFreeFormInput(true)
            .build()
        val action = NotificationCompat.Action.Builder(0, "إرسال", reply)
            .addRemoteInput(input)
            .setAllowGeneratedReplies(true)
            .build()
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("إقران Nova")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(false)
            .addAction(action)
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(ID, n)
        } catch (_: Throwable) {
        }
    }

    /** Replaces the code field with the answer, so the bar tells the end of the story. */
    fun done(ctx: Context, text: String) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
        val open = if (launch != null) {
            PendingIntent.getActivity(ctx, 3, launch, PendingIntent.FLAG_IMMUTABLE)
        } else null
        val b = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("إقران Nova")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setOngoing(false)
            .setAutoCancel(true)
        if (open != null) b.setContentIntent(open)
        try {
            NotificationManagerCompat.from(ctx).notify(ID, b.build())
        } catch (_: Throwable) {
        }
    }

    fun cancel(ctx: Context) {
        try {
            NotificationManagerCompat.from(ctx).cancel(ID)
        } catch (_: Throwable) {
        }
    }
}
