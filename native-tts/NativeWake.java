package com.builder.htmlapp;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Build;
import android.webkit.WebView;

import com.builder.htmlapp.engine.wake.WakeListener;
import com.builder.htmlapp.engine.wake.WakeSession;

/**
 * The wake word as the page sees it: a switch, a state, and one callback when the name is heard.
 *
 * <p>The loop lives here because it is the one thing that must not run on the UI thread and must not
 * run twice: one thread, one tick at a time, a pause between ticks so a stalled recogniser cannot
 * spin. Each tick is WakeSession.tick, which takes the microphone through MicOwner and gives it
 * straight back, so a live session or a dictation simply makes the wake word wait.
 *
 * <p>The recogniser is injected: without one the switch still turns on and status() says why it
 * cannot hear, instead of pretending to listen.
 */
public final class NativeWake implements com.builder.htmlapp.engine.wake.WakeHost.Listener {

    private static final int PAUSE_MS = 200;

    private final Activity act;
    private final WebView web;
    private final WakeMic.Transcriber transcriber;

    private volatile Thread loop = null;
    private volatile boolean wanted = false;
    private volatile WakeMic mic = null;
    private volatile String lastError = "";
    private volatile String lastCycle = "";

    public NativeWake(Activity a, WebView w, WakeMic.Transcriber t) {
        this.act = a;
        this.web = w;
        this.transcriber = t;
    }

    @android.webkit.JavascriptInterface public boolean isOn() { return wanted; }

    private boolean hasMicPermission() {
        return Build.VERSION.SDK_INT < 23 ||
                act.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    @android.webkit.JavascriptInterface public String status() {
        return "{\"on\":" + wanted
                + ",\"listening\":" + WakeListener.INSTANCE.isListening()
                + ",\"state\":\"" + WakeListener.INSTANCE.state().name() + "\""
                + ",\"recogniser\":" + (transcriber != null)
                + ",\"micPermission\":" + hasMicPermission()
                + ",\"last\":" + quote(lastCycle)
                + ",\"err\":" + quote(lastError)
                + "}";
    }

    /** Turns the wake word on: one thread, and it is not started twice. */
    @android.webkit.JavascriptInterface public void start() {
        if (wanted) { return; }
        if (!hasMicPermission()) {
            lastError = "إذن الميكروفون مش ممنوح؛ مش هبدأ تسجيل من غيره";
            return;
        }
        /* The app owns the lifetime: registered here, stopped from the Activity when it pauses or
           goes away, so a closed app cannot keep opening the microphone. */
        if (!com.builder.htmlapp.engine.wake.WakeHost.INSTANCE.inFront()) {
            lastError = "التطبيق في الخلفية، فالنداء مش هيتسمع";
            return;
        }
        com.builder.htmlapp.engine.wake.WakeHost.INSTANCE.register(this);
        if (transcriber == null) {
            lastError = "المحدّد السمعي مش موجود في النسخة دي، فالنداء مش هيتسمع";
            return;
        }
        wanted = true;
        final WakeMic m = new WakeMic(transcriber);
        mic = m;
        Thread t = new Thread(new Runnable() {
            public void run() {
                while (wanted && com.builder.htmlapp.engine.wake.WakeHost.INSTANCE.inFront()) {
                    try {
                        WakeSession.Cycle c = WakeSession.INSTANCE.tick(m, System.currentTimeMillis());
                        lastCycle = c.getNote();
                        if (c.getWoke()) { onWake(c.getTranscript()); }
                    } catch (Throwable e) {
                        lastError = String.valueOf(e.getMessage() == null ? e : e.getMessage());
                    }
                    try { Thread.sleep(PAUSE_MS); } catch (InterruptedException e) { return; }
                }
            }
        }, "nova-wake");
        loop = t;
        t.start();
    }

    /** From WakeHost: the app paused, went to the background, or is being destroyed. */
    @Override public void stopFromHost(String reason) {
        stop();
    }

    @android.webkit.JavascriptInterface public void stop() {
        com.builder.htmlapp.engine.wake.WakeHost.INSTANCE.unregister(this);
        wanted = false;
        WakeMic m = mic;
        if (m != null) { m.stopCapture(); }
        Thread t = loop;
        loop = null;
        if (t != null) { t.interrupt(); }
        WakeListener.INSTANCE.stop();
    }

    private void onWake(final String command) {
        if (web == null) { return; }
        /* A wake that arrives while the Activity is finishing is dropped, not posted to a WebView
           that is already gone. */
        boolean alive = !act.isFinishing() && !act.isDestroyed();
        if (!com.builder.htmlapp.engine.wake.WakeHost.INSTANCE.mayDeliver(alive)) { return; }
        final String cmd = command == null ? "" : command;
        act.runOnUiThread(new Runnable() { public void run() {
            try {
                web.evaluateJavascript("window.__onWake&&window.__onWake(" + quote(cmd) + ")", null);
            } catch (Throwable ignored) { }
        } });
    }

    private static String quote(String s) {
        if (s == null) { return "\"\""; }
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", " ") + "\"";
    }
}
