package com.builder.htmlapp;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.webkit.JavascriptInterface;

/* Silences the speech recognizer start beep by muting a few streams for a very short time.
   JS bridge name: MicQuiet. mute() mutes for at most ~1.6 s and always restores itself.
   Only streams that were NOT already muted are touched, and a flag in SharedPreferences lets
   the next app start restore them if the process was killed in the middle. */
public class MicQuiet {
    private static final int[] STREAMS = new int[] {
        AudioManager.STREAM_MUSIC, AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_SYSTEM
    };
    private final Activity act;
    private final AudioManager am;
    private final SharedPreferences sp;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final boolean[] ours = new boolean[STREAMS.length];
    private final Runnable auto = new Runnable() { public void run() { doRestore(); } };

    public MicQuiet(Activity a) {
        act = a;
        am = (AudioManager) a.getSystemService(Context.AUDIO_SERVICE);
        sp = a.getSharedPreferences("micquiet", 0);
        int mask = sp.getInt("mask", 0);
        if (mask != 0) {
            for (int i = 0; i < STREAMS.length; i++) {
                if ((mask & (1 << i)) != 0) { unmuteOne(STREAMS[i]); }
            }
            sp.edit().putInt("mask", 0).apply();
        }
    }

    private void unmuteOne(int st) {
        try {
            if (Build.VERSION.SDK_INT >= 23) { am.adjustStreamVolume(st, AudioManager.ADJUST_UNMUTE, 0); }
        } catch (Exception ignored) {}
    }

    private void doRestore() {
        h.removeCallbacks(auto);
        for (int i = 0; i < STREAMS.length; i++) {
            if (ours[i]) { unmuteOne(STREAMS[i]); ours[i] = false; }
        }
        sp.edit().putInt("mask", 0).apply();
    }

    @JavascriptInterface public void mute() {
        h.post(new Runnable() { public void run() {
            try {
                if (Build.VERSION.SDK_INT < 23 || am == null) { return; }
                // Never silence a stream that is already playing. The mic reopens right after a reply
                // (and every cycle in wake mode), and a mute landing while Nova is still speaking
                // cuts the tail of the answer. Nothing playing: quiet the streams as before.
                try { if (am.isMusicActive()) { return; } } catch (Exception ignored) {}
                doRestore();
                int mask = 0;
                for (int i = 0; i < STREAMS.length; i++) {
                    boolean already = false;
                    try { already = am.isStreamMute(STREAMS[i]); } catch (Exception ignored) {}
                    if (!already) {
                        try {
                            am.adjustStreamVolume(STREAMS[i], AudioManager.ADJUST_MUTE, 0);
                            ours[i] = true;
                            mask |= (1 << i);
                        } catch (Exception ignored) {}
                    }
                }
                sp.edit().putInt("mask", mask).apply();
                h.postDelayed(auto, 1600);
            } catch (Exception e) { doRestore(); }
        } });
    }

    @JavascriptInterface public void restore() {
        h.post(new Runnable() { public void run() { doRestore(); } });
    }
}
