package com.builder.htmlapp;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * The approval question, outside the page.
 *
 * It used to be asked only inside the WebView: anything running in that page could answer it, because
 * the answer was a number the page itself held. The notification puts the question where the phone
 * owner is, with two buttons, and the answer travels back through an Intent that only the system can
 * send. The token rides along, so the answer is still bound to the exact action and still expires.
 */
public final class GateNotifier {

    public static final String CHANNEL = "gate";
    public static final int NOTIFICATION_ID = 7100;
    public static final String EXTRA_ID = "gate_id";
    public static final String EXTRA_TOKEN = "gate_token";
    public static final String EXTRA_HOW = "gate_how";

    private GateNotifier() { }

    /** Shows the question with «موافق» and «رفض». Failures here never block the page's own dialog. */
    public static void show(Context c, String id, String token, String text) {
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) { return; }
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(new NotificationChannel(CHANNEL, "الموافقة على الأفعال", NotificationManager.IMPORTANCE_HIGH));
            }
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
            b.setContentTitle("Nova مستني موافقتك")
                .setContentText(text == null ? "" : text)
                .setStyle(new Notification.BigTextStyle().bigText(text == null ? "" : text))
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(intent(c, id, token, "once", 7101))
                .addAction(new Notification.Action.Builder(null, "موافق", intent(c, id, token, "once", 7102)).build())
                .addAction(new Notification.Action.Builder(null, "رفض", intent(c, id, token, "reject", 7103)).build());
            nm.notify(NOTIFICATION_ID, b.build());
        } catch (Throwable ignored) { }
    }

    public static void cancel(Context c) {
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) { nm.cancel(NOTIFICATION_ID); }
        } catch (Throwable ignored) { }
    }

    private static PendingIntent intent(Context c, String id, String token, String how, int code) {
        Intent i = new Intent(c, MainActivity.class);
        i.putExtra(EXTRA_ID, id);
        i.putExtra(EXTRA_TOKEN, token);
        i.putExtra(EXTRA_HOW, how);
        i.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(c, code, i,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
