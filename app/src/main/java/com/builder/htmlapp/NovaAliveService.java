package com.builder.htmlapp;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.IBinder;

/**
 * نوفا الحيّة: خدمة في المقدمة بإشعار ثابت بيحمل وشها ومزاجها.
 *
 * الإشعار هو اللي بيفضل ظاهر والتطبيق مقفول. الحالة نفسها وقواعد الكلام (٤ مرات في اليوم،
 * فجوة ساعتين، سكوت ٢٣:٠٠–٠٨:٠٠) كلها في NovaLife.beat؛ الخدمة بتسمع الأحداث وبتعرض اللي
 * رجع من غير ما تكرر القواعد هنا.
 */
public class NovaAliveService extends Service {
    private static final String CHANNEL = "life";
    private static final int NOTIF_ID = 1003;
    private static final String PREFS = "nova";

    private com.builder.htmlapp.life.NovaPulse pulse;
    private String face = "🙂", mood = "صاحي ومعاك";

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int startId) {
        getSharedPreferences(PREFS, 0).edit().putBoolean("on", true).apply();
        try { startForeground(NOTIF_ID, notif()); } catch (Throwable ignored) {}
        startPulse();
        return START_STICKY;
    }

    @Override public void onDestroy() {
        getSharedPreferences(PREFS, 0).edit().putBoolean("on", false).apply();
        try { if (pulse != null) { pulse.stop(); pulse = null; } } catch (Throwable ignored) {}
        super.onDestroy();
    }

    private void startPulse() {
        if (pulse != null) { return; }
        try {
            pulse = new com.builder.htmlapp.life.NovaPulse(this, new com.builder.htmlapp.life.NovaPulse.Show() {
                public void show(String f, String m) {
                    if (f.equals(face) && m.equals(mood)) { return; }
                    face = f; mood = m;
                    try {
                        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(NOTIF_ID, notif());
                    } catch (Throwable ignored) {}
                }
            });
            pulse.start();
        } catch (Throwable t) { android.util.Log.w("Nova", "pulse failed: " + t); }
    }

    private Notification notif() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "نوفا الحيّة", NotificationManager.IMPORTANCE_LOW));
        }
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        b.setContentTitle(face + " نوفا: " + mood)
                .setContentText("المنبهات والأذان بيتجدولوا لوحدهم والتطبيق مقفول. تقفلها من الإعدادات.")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentIntent(pi)
                .setOngoing(true);
        return b.build();
    }
}
