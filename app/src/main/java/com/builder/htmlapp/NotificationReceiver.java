package com.builder.htmlapp;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
public class NotificationReceiver extends BroadcastReceiver {
    private static final String[] MORNING = {
        "\u0623\u0635\u0628\u062d\u0646\u0627\u0020\u0648\u0623\u0635\u0628\u062d\u0020\u0627\u0644\u0645\u0644\u0643\u0020\u0644\u0644\u0647\u060c\u0020\u0648\u0627\u0644\u062d\u0645\u062f\u0020\u0644\u0644\u0647\u060c\u0020\u0644\u0627\u0020\u0625\u0644\u0647\u0020\u0625\u0644\u0627\u0020\u0627\u0644\u0644\u0647\u0020\u0648\u062d\u062f\u0647\u0020\u0644\u0627\u0020\u0634\u0631\u064a\u0643\u0020\u0644\u0647",
        "\u0627\u0644\u0644\u0647\u0645\u0020\u0628\u0643\u0020\u0623\u0635\u0628\u062d\u0646\u0627\u0020\u0648\u0628\u0643\u0020\u0623\u0645\u0633\u064a\u0646\u0627\u0020\u0648\u0628\u0643\u0020\u0646\u062d\u064a\u0627\u0020\u0648\u0628\u0643\u0020\u0646\u0645\u0648\u062a\u0020\u0648\u0625\u0644\u064a\u0643\u0020\u0627\u0644\u0646\u0634\u0648\u0631",
        "\u0633\u0628\u062d\u0627\u0646\u0020\u0627\u0644\u0644\u0647\u0020\u0648\u0628\u062d\u0645\u062f\u0647\u0020\u0645\u0627\u0626\u0629\u0020\u0645\u0631\u0629",
        "\u062d\u0633\u0628\u064a\u0020\u0627\u0644\u0644\u0647\u0020\u0644\u0627\u0020\u0625\u0644\u0647\u0020\u0625\u0644\u0627\u0020\u0647\u0648\u0020\u0639\u0644\u064a\u0647\u0020\u062a\u0648\u0643\u0644\u062a\u0020\u0648\u0647\u0648\u0020\u0631\u0628\u0020\u0627\u0644\u0639\u0631\u0634\u0020\u0627\u0644\u0639\u0638\u064a\u0645",
        "\u0627\u0644\u0644\u0647\u0645\u0020\u0625\u0646\u064a\u0020\u0623\u0633\u0623\u0644\u0643\u0020\u0627\u0644\u0639\u0641\u0648\u0020\u0648\u0627\u0644\u0639\u0627\u0641\u064a\u0629\u0020\u0641\u064a\u0020\u0627\u0644\u062f\u0646\u064a\u0627\u0020\u0648\u0627\u0644\u0622\u062e\u0631\u0629"
    };
    private static final String[] EVENING = {
        "\u0623\u0645\u0633\u064a\u0646\u0627\u0020\u0648\u0623\u0645\u0633\u0649\u0020\u0627\u0644\u0645\u0644\u0643\u0020\u0644\u0644\u0647\u060c\u0020\u0648\u0627\u0644\u062d\u0645\u062f\u0020\u0644\u0644\u0647\u060c\u0020\u0644\u0627\u0020\u0625\u0644\u0647\u0020\u0625\u0644\u0627\u0020\u0627\u0644\u0644\u0647\u0020\u0648\u062d\u062f\u0647\u0020\u0644\u0627\u0020\u0634\u0631\u064a\u0643\u0020\u0644\u0647",
        "\u0627\u0644\u0644\u0647\u0645\u0020\u0628\u0643\u0020\u0623\u0645\u0633\u064a\u0646\u0627\u0020\u0648\u0628\u0643\u0020\u0623\u0635\u0628\u062d\u0646\u0627\u0020\u0648\u0628\u0643\u0020\u0646\u062d\u064a\u0627\u0020\u0648\u0628\u0643\u0020\u0646\u0645\u0648\u062a\u0020\u0648\u0625\u0644\u064a\u0643\u0020\u0627\u0644\u0645\u0635\u064a\u0631",
        "\u0623\u0639\u0648\u0630\u0020\u0628\u0643\u0644\u0645\u0627\u062a\u0020\u0627\u0644\u0644\u0647\u0020\u0627\u0644\u062a\u0627\u0645\u0627\u062a\u0020\u0645\u0646\u0020\u0634\u0631\u0020\u0645\u0627\u0020\u062e\u0644\u0642",
        "\u0633\u0628\u062d\u0627\u0646\u0020\u0627\u0644\u0644\u0647\u0020\u0648\u0628\u062d\u0645\u062f\u0647\u0020\u0639\u062f\u062f\u0020\u062e\u0644\u0642\u0647\u0020\u0648\u0631\u0636\u0627\u0020\u0646\u0641\u0633\u0647\u0020\u0648\u0632\u0646\u0629\u0020\u0639\u0631\u0634\u0647\u0020\u0648\u0645\u062f\u0627\u062f\u0020\u0643\u0644\u0645\u0627\u062a\u0647",
        "\u0627\u0644\u0644\u0647\u0645\u0020\u0639\u0627\u0641\u0646\u064a\u0020\u0641\u064a\u0020\u0628\u062f\u0646\u064a\u060c\u0020\u0627\u0644\u0644\u0647\u0645\u0020\u0639\u0627\u0641\u0646\u064a\u0020\u0641\u064a\u0020\u0633\u0645\u0639\u064a\u060c\u0020\u0627\u0644\u0644\u0647\u0645\u0020\u0639\u0627\u0641\u0646\u064a\u0020\u0641\u064a\u0020\u0628\u0635\u0631\u064a"
    };

    @Override public void onReceive(final Context c, final Intent i) {
        String title = i.getStringExtra("title");
        String body = i.getStringExtra("body");
        int id = i.getIntExtra("id", 1);
        boolean speak = i.getBooleanExtra("speak", false);
        String kind = i.getStringExtra("kind");
        if ("adhkar_m".equals(kind)) {
            if (title == null) { title = "\u0623\u0630\u0643\u0627\u0631\u0020\u0627\u0644\u0635\u0628\u0627\u062d"; }
            if (body == null || body.length() == 0) { body = MORNING[(int) (System.currentTimeMillis() % MORNING.length)]; }
        } else if ("adhkar_e".equals(kind)) {
            if (title == null) { title = "\u0623\u0630\u0643\u0627\u0631\u0020\u0627\u0644\u0645\u0633\u0627\u0621"; }
            if (body == null || body.length() == 0) { body = EVENING[(int) (System.currentTimeMillis() % EVENING.length)]; }
        }
        if ("morning_nudge".equals(kind)) {
            if (body == null || body.length() == 0) { body = "\u0627\u0636\u063a\u0637 \u0639\u0644\u0634\u0627\u0646 \u062a\u0634\u0648\u0641 \u0645\u0644\u062e\u0635 \u064a\u0648\u0645\u0643 \u0645\u0646 Nova"; }
            try {
                android.content.SharedPreferences p2 = c.getSharedPreferences("nova", 0);
                if (p2.getBoolean("morning", false)) { MainActivity.scheduleMorningAlarm(c, p2.getInt("morning_min", 450)); }
            } catch (Exception ignored) {}
        }
        // الأذان: كل مرة بيضرب بيعيد ضرب اللي بعده (بكرة كمان)، فمش محتاج يفتح التطبيق.
        if ("prayer".equals(kind)) {
            try {
                android.content.SharedPreferences p4 = c.getSharedPreferences("nova", 0);
                if (p4.getBoolean("pray", false)) {
                    double la = 30.79, lo = 31.0;
                    try { la = Double.parseDouble(p4.getString("pray_lat", "30.79")); } catch (Throwable ignored) {}
                    try { lo = Double.parseDouble(p4.getString("pray_lon", "31.0")); } catch (Throwable ignored) {}
                    MainActivity.schedulePrayerAlarms(c, la, lo);
                }
            } catch (Throwable ignored) {}
        }
        /* A plain reminder (no kind) ringing: record the second fact, and tell the contract. */
        if (kind == null && i.hasExtra("id")) {
            try {
                long at = System.currentTimeMillis();
                MainActivity.markReminderFired(c, id, at);
                com.builder.htmlapp.engine.contract.NovaContractGlue.INSTANCE.noteReminderFired(c, id, at);
            } catch (Throwable ignored) { }
        }
        if (kind != null && kind.startsWith("adhkar")) {
            try {
                android.content.SharedPreferences p = c.getSharedPreferences("nova", 0);
                if (p.getBoolean("adhkar", false)) {
                    MainActivity.scheduleAdhkarAlarms(c, p.getInt("adhkar_m", 360), p.getInt("adhkar_e", 1020));
                }
            } catch (Exception ignored) {}
        }
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel("alerts", "App alerts", NotificationManager.IMPORTANCE_HIGH));
        }
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, "alerts") : new Notification.Builder(c);
        b.setContentTitle(title).setContentText(body).setSmallIcon(android.R.drawable.ic_dialog_info).setAutoCancel(true);
        if ("morning_nudge".equals(kind)) {
            try {
                Intent li = c.getPackageManager().getLaunchIntentForPackage(c.getPackageName());
                if (li != null) { b.setContentIntent(android.app.PendingIntent.getActivity(c, 7003, li, android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE)); }
            } catch (Exception ignored) {}
        }
        nm.notify(id, b.build());
        if (speak && body != null && body.length() > 0) {
            final PendingResult pr = goAsync();
            final String text = body;
            new Thread(new Runnable() { public void run() {
                try {
                    speakChain(c, text);
                } catch (Exception ignored) {}
                pr.finish();
            }}).start();
        }
    }

    private static void speakChain(Context c, String text) {
        try {
            java.util.List<String> chunks = chunkText(text, 180);
            for (String ch : chunks) {
                speakChunkOnline(c, ch);
            }
            return;
        } catch (Exception e) {}
        speakDevice(c, text);
    }

    private static java.util.List<String> chunkText(String text, int max) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        String t = text == null ? "" : text.trim();
        while (t.length() > max) {
            int cut = t.lastIndexOf(' ', max);
            if (cut < 40) { cut = max; }
            out.add(t.substring(0, cut));
            t = t.substring(cut).trim();
        }
        if (t.length() > 0) { out.add(t); }
        return out;
    }

    private static void speakChunkOnline(Context c, String ch) throws Exception {
        String url = "https://translate.google.com/translate_tts?ie=UTF-8&client=tw-ob&tl=ar&q=" + java.net.URLEncoder.encode(ch, "UTF-8");
        java.net.HttpURLConnection conn = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 15)");
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(8000);
        if (conn.getResponseCode() != 200) { throw new Exception("http"); }
        java.io.InputStream in = conn.getInputStream();
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096]; int r;
        while ((r = in.read(buf)) != -1) { bos.write(buf, 0, r); }
        in.close();
        conn.disconnect();
        if (bos.size() < 200) { throw new Exception("empty"); }
        final java.io.File f = java.io.File.createTempFile("novar", ".mp3", c.getCacheDir());
        java.io.FileOutputStream fos = new java.io.FileOutputStream(f);
        fos.write(bos.toByteArray());
        fos.close();
        try { playFileSync(f); } finally { f.delete(); }
    }

    private static void playFileSync(final java.io.File f) throws Exception {
        final Object lock = new Object();
        final boolean[] done = new boolean[]{false};
        final boolean[] failed = new boolean[]{false};
        final android.media.MediaPlayer mp = new android.media.MediaPlayer();
        try {
            mp.setDataSource(f.getAbsolutePath());
            mp.prepare();
            mp.setOnCompletionListener(new android.media.MediaPlayer.OnCompletionListener() {
                public void onCompletion(android.media.MediaPlayer m) { synchronized (lock) { done[0] = true; lock.notifyAll(); } }
            });
            mp.setOnErrorListener(new android.media.MediaPlayer.OnErrorListener() {
                public boolean onError(android.media.MediaPlayer m, int what, int extra) {
                    synchronized (lock) { failed[0] = true; done[0] = true; lock.notifyAll(); }
                    return true;
                }
            });
            mp.start();
        } catch (Exception e) {
            mp.release();
            throw e;
        }
        synchronized (lock) {
            long until = System.currentTimeMillis() + 30000;
            while (!done[0] && System.currentTimeMillis() < until) {
                try { lock.wait(1000); } catch (InterruptedException ie) { break; }
            }
        }
        try { mp.stop(); } catch (Exception e) {}
        mp.release();
        if (!done[0] || failed[0]) { throw new Exception("playback"); }
    }

    private static void speakDevice(final Context c, final String text) {
        final Object lock = new Object();
        final boolean[] done = new boolean[]{false};
        new Handler(Looper.getMainLooper()).post(new Runnable() { public void run() {
            final android.speech.tts.TextToSpeech[] holder = new android.speech.tts.TextToSpeech[1];
            holder[0] = new android.speech.tts.TextToSpeech(c, new android.speech.tts.TextToSpeech.OnInitListener() {
                public void onInit(int status) {
                    if (status == android.speech.tts.TextToSpeech.SUCCESS && holder[0] != null) {
                        holder[0].setLanguage(new java.util.Locale("ar"));
                        holder[0].setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
                            public void onStart(String id) {}
                            public void onDone(String id) { synchronized (lock) { done[0] = true; lock.notifyAll(); } }
                            public void onError(String id) { synchronized (lock) { done[0] = true; lock.notifyAll(); } }
                        });
                        holder[0].speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "nova-reminder");
                    } else {
                        synchronized (lock) { done[0] = true; lock.notifyAll(); }
                    }
                }
            });
        }});
        synchronized (lock) {
            long until = System.currentTimeMillis() + 45000;
            while (!done[0] && System.currentTimeMillis() < until) {
                try { lock.wait(1000); } catch (InterruptedException ie) { break; }
            }
        }
    }
}
