package com.builder.htmlapp;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.IBinder;

/**
 * نوفا حية: خدمة أمامية واحدة بتخلي عملية التطبيق قايمة بين الفتحات، وبترجع تجدول الحاجات
 * اللي بتعتمد على وقت (الأذان، الأذكار، ملخص الصبح) كل مرة تشتغل.
 *
 * ليه: كل حاجة في الصفحة بتموت لما التطبيق يتقفل، وبوت تليجرام بيموت مع العملية. الخدمة دي مش
 * بتخلي الصفحة حية (الصفحة بتموت مع النشاط)، لكنها بتخلي الجزء الأصلي حي: المنبهات متجددة،
 * وبوت تليجرام شغال، والموديل مقيم.
 *
 * اللي مش هنا: الرسائل التلقائية وملخص الصبح (نصه بيتحسب في الصفحة) — دول لسه محتاجين فتح التطبيق
 * أو نقل الحساب للطبقة الأصلية، وده شغل جاي.
 */
public class NovaAliveService extends Service {

    private static final String CHANNEL = "alive";
    private static final int NOTIF_ID = 1101;
    private static final String PREFS = "nova_alive";

    /* الوش والمزاج: النبض بيحدّثهم، والإشعار بيعرضهم. الحالة وقواعد الكلام كلها في NovaLife.beat. */
    private com.builder.htmlapp.life.NovaPulse pulse;
    private String face = "🙂", mood = "صاحي ومعاك";

    /**
     * تليجرام مع «نوفا حية»: اختيار منفصل وواضح في الإعدادات، ومصدر واحد للحقيقة.
     * مقفول افتراضيًا حتى لو فيه توكن محفوظ: التوكن بيفضل محفوظ ومش بيتمسح، بس مش إذن بالتشغيل.
     */
    public static boolean tgWanted(Context c) {
        try { return c.getSharedPreferences(PREFS, 0).getBoolean("tg", false); } catch (Throwable t) { return false; }
    }

    public static void setTgWanted(Context c, boolean on) {
        try {
            c.getSharedPreferences(PREFS, 0).edit().putBoolean("tg", on).apply();
            if (on) {
                /* الخدمة لو شغالة بتستقبل الأمر من جديد فتقوم البوت؛ لو مقفولة، الاختيار محفوظ وبيلزم
                   أول ما تتفتح. */
                if (isOn(c)) { start(c); }
            } else {
                NovaTelegram.get(c).stopPolling();
            }
        } catch (Throwable ignored) {}
    }

    public static boolean isOn(Context c) {
        try { return c.getSharedPreferences(PREFS, 0).getBoolean("on", false); } catch (Throwable t) { return false; }
    }

    public static void start(Context c) {
        try {
            Intent i = new Intent(c, NovaAliveService.class);
            if (Build.VERSION.SDK_INT >= 26) { c.startForegroundService(i); } else { c.startService(i); }
        } catch (Throwable ignored) {}
    }

    public static void stop(Context c) {
        try {
            c.getSharedPreferences(PREFS, 0).edit().putBoolean("on", false).apply();
            c.stopService(new Intent(c, NovaAliveService.class));
        } catch (Throwable ignored) {}
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int startId) {
        getSharedPreferences(PREFS, 0).edit().putBoolean("on", true).apply();
        try { startForeground(NOTIF_ID, notif()); } catch (Throwable ignored) {}
        refreshSchedules();
        applyTg();
        startPulse();
        return START_STICKY;
    }

    @Override public void onDestroy() {
        getSharedPreferences(PREFS, 0).edit().putBoolean("on", false).apply();
        try { if (pulse != null) { pulse.stop(); pulse = null; } } catch (Throwable ignored) {}
        super.onDestroy();
    }

    /**
     * تليجرام مش جزء تلقائي من «نوفا حية»: توكن محفوظ لوحده مش إذن. الاختيار بيتفتح من الإعدادات
     * (tgWanted)، ومن غيره نوفا شغالة محلي وبس.
     */
    private void applyTg() {
        try {
            if (tgWanted(this) && isOn(this)) { NovaTelegram.get(this).startPolling(); }
            else { NovaTelegram.get(this).stopPolling(); }
        } catch (Throwable ignored) {}
    }

    /** إعادة تجديل اللي بيعتمد على الوقت، من الإعدادات المحفوظة. */
    private void refreshSchedules() {
        try {
            SharedPreferences p = getSharedPreferences("nova", 0);
            if (p.getBoolean("pray", false)) {
                double la = 30.79, lo = 31.0;
                try { la = Double.parseDouble(p.getString("pray_lat", "30.79")); } catch (Throwable ignored) {}
                try { lo = Double.parseDouble(p.getString("pray_lon", "31.0")); } catch (Throwable ignored) {}
                MainActivity.schedulePrayerAlarms(this, la, lo);
            }
            if (p.getBoolean("adhkar", false)) {
                MainActivity.scheduleAdhkarAlarms(this, p.getInt("adhkar_m", 360), p.getInt("adhkar_e", 1020));
            }
            if (p.getBoolean("morning", false)) {
                MainActivity.scheduleMorningAlarm(this, p.getInt("morning_min", 450));
            }
            MainActivity.restoreReminders(this);
        } catch (Throwable ignored) {}
    }

    /**
     * النبض: يسمع أحداث الجهاز (الشاحن، البطارية، الشاشة، الدقيقة) وبيبلّغ بالوش والمزاج.
     * الإشعار بيتغيّر بس لما الحالة تتغيّر، مش مع كل نبضة.
     */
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
            NotificationChannel ch = new NotificationChannel(CHANNEL, "نوفا شغالة", NotificationManager.IMPORTANCE_MIN);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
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
