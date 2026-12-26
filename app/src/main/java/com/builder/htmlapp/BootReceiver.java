package com.builder.htmlapp;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (i == null || !"android.intent.action.BOOT_COMPLETED".equals(i.getAction())) { return; }
        try {
            android.content.SharedPreferences p = c.getSharedPreferences("nova", 0);
            if (p.getBoolean("adhkar", false)) {
                MainActivity.scheduleAdhkarAlarms(c, p.getInt("adhkar_m", 360), p.getInt("adhkar_e", 1020));
            }
            if (p.getBoolean("quicktalk", false)) { MainActivity.postQuickTalk(c); }
            if (p.getBoolean("morning", false)) {
                MainActivity.scheduleMorningAlarm(c, p.getInt("morning_min", 450));
            }
            if (c.getSharedPreferences("nova_alive", 0).getBoolean("on", false)) {
                NovaAliveService.start(c);
            }
            /* خدمة الميك ما تبدأش من البوت (أندرويد ١٤+)، فبنحط دوسة واحدة بدلها. */
            com.builder.htmlapp.voice.VoiceService.onBoot(c);
            // مواقيت الصلاة: بعد إعادة التشغيل، الطبقة الأصلية بتجيب اليوم وتضرب من جديد - من الإحداثيات
            // المحفوظة بموافقتها أو من الموقع الافتراضي المعلن، مش من أي إحداثيات قديمة اتمسحت.
            MainActivity.rearmPrayerFromState(c);
            // Reminders the page scheduled: the page is not running after a reboot, so the native
            // side has to put them back from the copy scheduleReminder saved.
            MainActivity.restoreReminders(c);
        } catch (Exception e) { android.util.Log.w("Nova", "BootReceiver restore failed: " + e); }
    }
}
