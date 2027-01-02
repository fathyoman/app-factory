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

    /**
     * البوابة بتتركّب هنا كمان، مش في النشاط بس.
     *
     * السبب (تحذير سلمى، ٢٤ ديسمبر): `NovaGate.install` كان بيتنادى من `MainActivity` بس، فلو
     * الأمر وصل من تليجرام والتطبيق مقفول، `NovaGate.installed()` بيرجع false وكل نداء بيترفض
     * «البوابة مش متركّبة». التركيب هنا بنفس القواعد ونفس السجل، ومابيستبدلش بوابة مركّبة.
     */
    @Override public void onCreate() {
        super.onCreate();
        try {
            /* ملف البوابة نفسه محمي ومش بنلمسه: بنفحص ونركّب من برّه. التركيب المتزامن من
               النشاط والخدمة بيكتب نفس القواعد ونفس السجل، فمفيش خطر من تكراره. */
            if (com.builder.htmlapp.engine.NovaGate.installed()) { return; }
            com.builder.htmlapp.engine.NovaGate.install(
                new com.builder.htmlapp.engine.GateLoad() {
                    public String read() { return getSharedPreferences("nova_gate", 0).getString("rules", ""); }
                },
                new com.builder.htmlapp.engine.GateSave() {
                    public void write(String text) {
                        getSharedPreferences("nova_gate", 0).edit().putString("rules", text).apply();
                    }
                },
                new com.builder.htmlapp.engine.ActionLog(new java.io.File(getFilesDir(), "nova-gate.jsonl"), 200)
            );
        } catch (Throwable ignored) {
            /* لو التركيب فشل، البوابة تفضل غير مركّبة وكل فعل بيترفض — الفشل مقفول، مش مفتوح. */
        }
    }

    /** إجراء زر الإيقاف في الإشعار: بيوقف الأمر اللي جاي قبل ما يبدأ. */
    public static final String ACTION_STOP = "nova.alive.STOP";

    @Override public int onStartCommand(Intent i, int flags, int startId) {
        if (i != null && ACTION_STOP.equals(i.getAction())) {
            /* طلب الإيقاف عملية في الذاكرة بس: بيرجع في أقل من ثانية، والأمر اللي جاي بيرد
               «اتوقفت قبل التنفيذ» بدل ما يتنفّذ. */
            NovaTelegram.requestStop();
            return START_STICKY;
        }
        getSharedPreferences(PREFS, 0).edit().putBoolean("on", true).apply();
        try { startForeground(NOTIF_ID, notif()); } catch (Throwable ignored) {}
        refreshSchedules();
        applyTg();
        /* أوامر كانت في الطابور لما العملية اتقتلت: اللي ما بدأش بيتنفّذ، واللي انقطع بيتبلّغ. */
        try { NovaCommands.replayPending(this); } catch (Throwable ignored) {}
        return START_STICKY;
    }

    @Override public void onDestroy() {
        try { com.builder.htmlapp.engine.queue.CommandPollerAndroid.INSTANCE.stop(); } catch (Throwable ignored) {}
        getSharedPreferences(PREFS, 0).edit().putBoolean("on", false).apply();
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
        /* طابور أوامر تليجرام: بيبدأ بس لما الجهاز يكون مقرون (توكن مشفّر في الـprefs)، وبيموت
           مع الخدمة. مش مقرون = مفيش اتصال بالسوكت ولا بالبولينج خالص. */
        try {
            if (isOn(this)) { com.builder.htmlapp.engine.queue.CommandPollerAndroid.INSTANCE.start(this); }
            else { com.builder.htmlapp.engine.queue.CommandPollerAndroid.INSTANCE.stop(); }
        } catch (Throwable ignored) {}
    }

    /** إعادة تجديل اللي بيعتمد على الوقت، من الإعدادات المحفوظة. */
    private void refreshSchedules() {
        try {
            SharedPreferences p = getSharedPreferences("nova", 0);
            MainActivity.rearmPrayerFromState(this);
            if (p.getBoolean("adhkar", false)) {
                MainActivity.scheduleAdhkarAlarms(this, p.getInt("adhkar_m", 360), p.getInt("adhkar_e", 1020));
            }
            if (p.getBoolean("morning", false)) {
                MainActivity.scheduleMorningAlarm(this, p.getInt("morning_min", 450));
            }
            MainActivity.restoreReminders(this);
        } catch (Throwable ignored) {}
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
        Intent stopIt = new Intent(this, NovaAliveService.class).setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stopIt, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        b.setContentTitle("نوفا شغالة في الخلفية")
                .setContentText("المنبهات والأذان بيتجدولوا لوحدهم والتطبيق مقفول. تقفلها من الإعدادات.")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentIntent(pi)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "إيقاف", stopPi)
                .setOngoing(true);
        return b.build();
    }
}
