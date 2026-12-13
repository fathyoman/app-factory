
package com.builder.htmlapp;

import android.app.Activity;
import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Build;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import com.k2fsa.sherpa.onnx.GeneratedAudio;
import com.k2fsa.sherpa.onnx.OfflineTts;
import com.k2fsa.sherpa.onnx.OfflineTtsConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.io.FileInputStream;
import java.security.MessageDigest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/* Native Nabra-82M TTS (sherpa-onnx, JNI). Runs on its own threads, never on the UI thread.
   JS bridge name: NativeTts. All methods return quickly. */
public class NativeTts {
    /* Pinned to the commit, not to "main": a branch moves and the bytes behind it move with it. The
       sizes and hashes below were read from the bytes that commit serves, so a corrupt or substituted
       file cannot pass on length alone. */
    private static final String REVISION = "434bb26dbc9e3d66b8cabaaa41bf82495545f2d4";
    private static final String BASE = "https://huggingface.co/csukuangfj/vits-piper-ar_JO-SA_dii-high-int8/resolve/" + REVISION + "/";
    private static final String MODEL = "ar_JO-SA_dii-high.onnx";
    private static final long MODEL_SIZE = 18566251L;
    private static final String MODEL_SHA256 = "7a046bb15d26051d7001db4381e5092b94f15bba25f27ca9d17c1abde2fa11ca";
    private static final String TOKENS = "tokens.txt";
    private static final long TOKENS_SIZE = 970L;
    private static final String TOKENS_SHA256 = "40e77b7d2c9c95cab233b8645db58a29df3a091ffe485a658a02aab75ec04d5e";

    private final Activity act;
    private final WebView web;
    private final File dir;
    private volatile boolean downloading = false;
    private volatile long dlDone = 0;
    private volatile long dlTotal = MODEL_SIZE;
    private volatile String msg = "";
    private volatile String err = "";
    private volatile boolean loading = false;
    private volatile boolean ready = false;
    private volatile boolean speaking = false;
    private volatile boolean stopFlag = false;
    private volatile long initMs = -1;
    private volatile long lastSynthMs = -1;
    private volatile long lastAudioMs = -1;
    private volatile String lastChunk = "";
    private volatile String bench = "";
    private volatile long played = 0;
    private volatile boolean ensuring = false;
    private volatile int threads = 4;
    private OfflineTts tts = null;
    private AudioTrack track = null;
    private final Object lock = new Object();
    private Thread worker = null;
    /* One ticket per utterance. speak() used to call stop() first, which cut the reply that was
       still playing and threw its tail away; the ticket is how a queued utterance knows it is still
       wanted, and how stop() cancels everything at once. */
    private volatile int gen = 0;

    public NativeTts(Activity a, WebView w) {
        this.act = a;
        this.web = w;
        this.dir = new File(a.getFilesDir(), "dii18");
        if (!dir.exists()) { dir.mkdirs(); }
    }

    private static String esc(String s) {
        if (s == null) { return ""; }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') { b.append('\\').append(c); }
            else if (c < 32) { b.append(' '); }
            else if (c > 126) { b.append(String.format("\\u%04x", (int) c)); }
            else { b.append(c); }
        }
        return b.toString();
    }

    private int vol(boolean max) {
        try {
            AudioManager am = (AudioManager) act.getSystemService(Context.AUDIO_SERVICE);
            return max ? am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) : am.getStreamVolume(AudioManager.STREAM_MUSIC);
        } catch (Throwable t) { return -1; }
    }

    /* One call does everything: download what is missing (with retries), then load the model.
       Safe to call many times. The page polls status() to show progress. */
    @JavascriptInterface public void ensure() {
        synchronized (lock) {
            if (ensuring || downloading || loading || ready) { return; }
            ensuring = true;
        }
        err = "";
        new Thread(new Runnable() { public void run() {
            try {
                if (!filesOk()) {
                    synchronized (lock) { downloading = true; }
                    for (int i = 0; i < 3 && !filesOk(); i++) {
                        err = "";
                        doDownload();
                        synchronized (lock) { downloading = true; }
                        if (!filesOk() && i < 2) { try { Thread.sleep(2000); } catch (Throwable t) { } }
                    }
                    synchronized (lock) { downloading = false; }
                }
                if (filesOk() && !ready) {
                    synchronized (lock) { if (loading) { return; } loading = true; }
                    err = "";
                    doInit();
                }
            } finally { ensuring = false; }
        } }, "nabra-ensure").start();
    }

    private boolean filesOk() {
        File m = new File(dir, MODEL);
        File t = new File(dir, TOKENS);
        return m.exists() && m.length() == MODEL_SIZE
            && t.isFile() && t.length() == TOKENS_SIZE
            && new File(dir, "espeak-ng-data/phontab").exists();
    }

    private String espInfo() {
        String[] keys = {"ar_dict", "phondata", "phonindex", "phontab", "intonations"};
        StringBuilder b = new StringBuilder();
        for (String k : keys) {
            if (b.length() > 0) { b.append(','); }
            b.append(k).append(new File(dir, "espeak-ng-data/" + k).exists() ? ":y" : ":NO");
        }
        return b.toString();
    }

    /** Streaming sha256 of a file, lowercase hex. */
    static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        InputStream in = new FileInputStream(f);
        try {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) { md.update(buf, 0, n); }
        } finally { in.close(); }
        StringBuilder b = new StringBuilder(64);
        for (byte x : md.digest()) { b.append(String.format("%02x", x & 0xff)); }
        return b.toString();
    }

    /** True only when the file is exactly the pinned length and the pinned bytes. */
    static boolean matches(File f, long size, String sha) {
        try {
            return f.isFile() && f.length() == size && sha256(f).equalsIgnoreCase(sha);
        } catch (Throwable t) { return false; }
    }

    /**
     * Writes [in] to [tmp], then checks the length and the sha256 of what actually landed, and only
     * then moves it onto [out]. On any failure the temporary file is deleted and [out] is left alone,
     * so an interrupted or corrupted download can never leave a file that looks ready.
     */
    void installVerified(InputStream in, File tmp, File out, long expect, String sha) throws Exception {
        try {
            OutputStream o = new FileOutputStream(tmp);
            try {
                byte[] buf = new byte[65536];
                int n;
                long done = 0;
                while ((n = in.read(buf)) > 0) {
                    o.write(buf, 0, n);
                    done += n;
                    if (expect > 0) { dlDone = done; }
                }
                o.flush();
            } finally { o.close(); }
            if (tmp.length() != expect) { throw new Exception("size mismatch for " + out.getName() + ": " + tmp.length()); }
            if (!sha256(tmp).equalsIgnoreCase(sha)) { throw new Exception("sha256 mismatch for " + out.getName()); }
            if (out.exists() && !out.delete()) { throw new Exception("old file could not be replaced: " + out.getName()); }
            if (!tmp.renameTo(out)) { throw new Exception("rename failed for " + out.getName()); }
        } catch (Throwable t) {
            tmp.delete();
            throw (t instanceof Exception) ? (Exception) t : new Exception(t.toString());
        }
    }

    @JavascriptInterface public String status() {
        String abi = "";
        try { abi = Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : ""; } catch (Throwable t) { abi = ""; }
        return "{\"native\":true,\"have\":" + filesOk()
            + ",\"downloading\":" + downloading
            + ",\"dlDone\":" + dlDone + ",\"dlTotal\":" + dlTotal
            + ",\"loading\":" + loading + ",\"ready\":" + ready
            + ",\"speaking\":" + speaking
            + ",\"initMs\":" + initMs + ",\"synthMs\":" + lastSynthMs + ",\"audioMs\":" + lastAudioMs
            + ",\"threads\":" + threads + ",\"cores\":" + Runtime.getRuntime().availableProcessors()
            + ",\"abi\":\"" + esc(abi) + "\""
            + ",\"msg\":\"" + esc(msg) + "\",\"err\":\"" + esc(err) + "\""
            + ",\"esp\":\"" + esc(espInfo()) + "\""
            + ",\"played\":" + played + ",\"vol\":" + vol(false) + ",\"volMax\":" + vol(true)
            + ",\"chunk\":\"" + esc(lastChunk) + "\",\"bench\":\"" + esc(bench) + "\"}";
    }

    /* Download the model files (about 84 MB) in the background. */
    @JavascriptInterface public void download() {
        synchronized (lock) {
            if (downloading) { return; }
            downloading = true;
        }
        err = "";
        new Thread(new Runnable() { public void run() { doDownload(); } }, "nabra-dl").start();
    }

    private void doDownload() {
        try {
            msg = "unpacking speech data";
            unpackEspeak();
            fetch(TOKENS, TOKENS_SIZE, TOKENS_SHA256);
            dlDone = 0;
            msg = "downloading model";
            fetch(MODEL, MODEL_SIZE, MODEL_SHA256);
            msg = filesOk() ? "files ready" : "files incomplete";
        } catch (Throwable t) {
            err = "download: " + t;
            msg = "download failed";
        } finally {
            downloading = false;
        }
    }

    private void unpackEspeak() throws Exception {
        File marker = new File(dir, "espeak-ng-data/phontab");
        if (marker.exists()) { return; }
        InputStream in = act.getAssets().open("nabra-esp.zip");
        ZipInputStream zin = new ZipInputStream(in);
        ZipEntry e;
        byte[] buf = new byte[65536];
        String root = dir.getCanonicalPath() + File.separator;
        while ((e = zin.getNextEntry()) != null) {
            File f = new File(dir, e.getName());
            if (!f.getCanonicalPath().startsWith(root)) { continue; }
            if (e.isDirectory()) { f.mkdirs(); continue; }
            f.getParentFile().mkdirs();
            OutputStream o = new FileOutputStream(f);
            int n;
            while ((n = zin.read(buf)) > 0) { o.write(buf, 0, n); }
            o.close();
        }
        zin.close();
    }

    private void fetch(String name, long expect, String sha) throws Exception {
        File out = new File(dir, name);
        if (matches(out, expect, sha)) {
            if (expect > 0) { dlDone = expect; }
            return;
        }
        /* A file of the wrong bytes is not a working model: it goes before the new one is asked for. */
        if (out.exists() && !out.delete()) { throw new Exception("the old " + name + " could not be removed"); }
        File tmp = new File(dir, name + ".tmp");
        if (tmp.exists() && !tmp.delete()) { throw new Exception("a stale temporary file blocks " + name); }
        HttpURLConnection c = (HttpURLConnection) new URL(BASE + name).openConnection();
        c.setInstanceFollowRedirects(true);
        c.setConnectTimeout(20000);
        c.setReadTimeout(30000);
        try {
            int code = c.getResponseCode();
            if (code != 200) { throw new Exception("http " + code + " for " + name); }
            long announced = c.getContentLengthLong();
            if (expect > 0 && announced > 0 && announced != expect) {
                throw new Exception("the server announced " + announced + " bytes for " + name + ", expected " + expect);
            }
            InputStream in = c.getInputStream();
            try {
                installVerified(in, tmp, out, expect, sha);
            } finally { in.close(); }
        } finally {
            try { c.disconnect(); } catch (Throwable ignored) { }
            if (!out.isFile()) { tmp.delete(); }
        }
    }

    /* Load the model in the background. Safe to call many times. */
    @JavascriptInterface public void init() {
        synchronized (lock) {
            if (loading || ready) { return; }
            loading = true;
        }
        err = "";
        new Thread(new Runnable() { public void run() { doInit(); } }, "nabra-init").start();
    }

    private void doInit() {
        try {
            if (!filesOk()) { throw new Exception("model files missing"); }
            /* Length is not identity. This is the last moment before the engine maps the file, so the
               bytes are checked here too: a file replaced after install must not reach the engine. */
            if (!matches(new File(dir, MODEL), MODEL_SIZE, MODEL_SHA256)) { throw new Exception("model sha256 mismatch"); }
            if (!matches(new File(dir, TOKENS), TOKENS_SIZE, TOKENS_SHA256)) { throw new Exception("tokens sha256 mismatch"); }
            msg = "loading model";
            long t0 = System.currentTimeMillis();
            int n = Runtime.getRuntime().availableProcessors();
            threads = n >= 6 ? 4 : (n >= 3 ? 3 : 2);
            OfflineTtsVitsModelConfig k = OfflineTtsVitsModelConfig.builder()
                .setModel(new File(dir, MODEL).getAbsolutePath())
                .setTokens(new File(dir, "tokens.txt").getAbsolutePath())
                .setDataDir(new File(dir, "espeak-ng-data").getAbsolutePath())
                .build();
            OfflineTtsModelConfig m = OfflineTtsModelConfig.builder()
                .setVits(k).setNumThreads(threads).setDebug(false).setProvider("cpu").build();
            OfflineTtsConfig cfg = OfflineTtsConfig.builder().setModel(m).build();
            tts = new OfflineTts(cfg);
            try {
                GeneratedAudio ga = gen("\u0645\u064e\u0631\u0652\u062d\u064e\u0628\u064b\u0627", 1.0f);
                if (ga == null || ga.getSamples() == null || ga.getSamples().length == 0) { throw new Exception("engine made no audio (front end missing)"); }
            } catch (Throwable te) {
                try { tts.release(); } catch (Throwable t2) { }
                tts = null;
                throw new Exception("selftest: " + te.getMessage());
            }
            initMs = System.currentTimeMillis() - t0;
            ready = true;
            msg = "ready";
        } catch (Throwable t) {
            err = "init: " + t;
            msg = "init failed";
            ready = false;
        } finally {
            loading = false;
        }
    }

    @JavascriptInterface public void speak(final String text, final float speed) {
        if (!ready || tts == null) { err = "speak: not ready"; return; }
        err = "";
        final String t = text == null ? "" : text;
        final float sp = (speed < 0.5f || speed > 2.0f) ? 1.0f : speed;
        final int my = ++gen;
        final Thread prev = worker;
        worker = new Thread(new Runnable() { public void run() {
            /* Queue behind whatever is playing instead of cutting it. Only stop() (the user, or a
               newer utterance that superseded this one) cancels a reply mid-sentence. */
            if (prev != null && prev != Thread.currentThread()) {
                try { prev.join(60000); } catch (Throwable ignored) { }
            }
            if (my != gen) { return; }
            stopFlag = false;
            doSpeak(t, sp, false);
        } }, "nabra-speak");
        worker.start();
    }

    /* Measure real speed: synth one fixed sentence without playing it. */
    @JavascriptInterface public void runBench() {
        if (!ready || tts == null) { bench = "not ready"; return; }
        bench = "running";
        new Thread(new Runnable() {
            public void run() {
                try {
                    String s = "\u0627\u0644\u0633\u0644\u0627\u0645 \u0639\u0644\u064a\u0643\u0645 \u0648\u0631\u062d\u0645\u0629 \u0627\u0644\u0644\u0647\u060c \u0623\u0647\u0644\u0627 \u0628\u064a\u0643 \u0641\u064a \u062a\u0637\u0628\u064a\u0642\u064a \u0627\u0644\u062c\u062f\u064a\u062f.";
                    String r = "";
                    for (int i = 0; i < 2; i++) {
                        long t0 = System.currentTimeMillis();
                        GeneratedAudio a = gen(s, 1.0f);
                        if (a == null || a.getSamples().length == 0) { throw new Exception("no audio"); }
                        long ms = System.currentTimeMillis() - t0;
                        long au = (long) (a.getSamples().length * 1000.0 / a.getSampleRate());
                        r += "run" + (i + 1) + ": synth " + ms + "ms for " + au + "ms audio (x" + String.format("%.2f", au / (double) Math.max(1, ms)) + " realtime); ";
                    }
                    bench = r;
                } catch (Throwable e) { bench = "bench failed: " + e; }
            }
        }, "nabra-bench").start();
    }

    /* sherpa-onnx 1.12.x has the espeak front end, so plain text works. Diacritized text sounds better. */
    private GeneratedAudio gen(String text, float speed) {
        return tts.generate(text, 0, speed);
    }

    private List<String> split(String text) {
        List<String> out = new ArrayList<String>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            cur.append(c);
            boolean end = c == '.' || c == '!' || c == '?' || c == '\n' || c == '\u061f' || c == '\u061b';
            boolean soft = c == ',' || c == '\u060c' || c == ':';
            if (end || (soft && cur.length() > 90) || cur.length() > 160) {
                String s = cur.toString().trim();
                if (s.length() > 0) { out.add(s); }
                cur.setLength(0);
            }
        }
        String s = cur.toString().trim();
        if (s.length() > 0) { out.add(s); }
        return out;
    }

    private void jsCb(final String name) {
        if (web == null) { return; }
        web.post(new Runnable() { public void run() { web.evaluateJavascript("window." + name + " && window." + name + "()", null); }});
    }

    private void doSpeak(String text, float speed, boolean quiet) {
        speaking = true;
        AudioTrack at = null;
        int written = 0;
        try {
            List<String> parts = split(text);
            for (int i = 0; i < parts.size() && !stopFlag; i++) {
                String p = parts.get(i);
                if (p.replaceAll("[\\s\\p{Punct}]", "").length() == 0) { continue; }
                lastChunk = "chunk " + (i + 1) + "/" + parts.size();
                long t0 = System.currentTimeMillis();
                GeneratedAudio a = gen(p, speed);
                lastSynthMs = System.currentTimeMillis() - t0;
                if (a == null) { lastChunk = lastChunk + " (no tokens, skipped)"; continue; }
                float[] s = a.getSamples();
                int rate0 = a.getSampleRate();
                if (rate0 < 8000 || rate0 > 96000) { try { rate0 = tts.getSampleRate(); } catch (Throwable e0) { rate0 = 0; } }
                if (rate0 < 8000 || rate0 > 96000) { rate0 = 22050; }
                if (s == null || s.length == 0) {
                    err = "speak: engine returned empty audio for: " + (p.length() > 40 ? p.substring(0, 40) : p);
                    break;
                }
                lastAudioMs = (long) (s.length * 1000.0 / rate0);
                if (stopFlag) { break; }
                if (at == null) {
                    int rate = rate0;
                    if (rate < 4000 || rate > 48000) {
                        throw new IllegalStateException("bad sample rate from engine: " + rate);
                    }
                    // PCM_16BIT: guaranteed on every device (PCM_FLOAT is not, and
                    // getMinBufferSize is only documented for PCM 8/16-bit). Float samples
                    // are clamped to [-1,1] on conversion so loud parts cannot clip/crackle.
                    int minBuf = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
                    if (minBuf <= 0) {
                        throw new IllegalStateException("getMinBufferSize=" + minBuf + " at " + rate + "Hz/16bit");
                    }
                    int size = Math.max(minBuf, rate * 2 * 10);
                    at = new AudioTrack(AudioManager.STREAM_MUSIC, rate, AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT, size, AudioTrack.MODE_STREAM);
                    synchronized (lock) { track = at; }
                    at.play();
                    jsCb("__onSpeakStart");
                }
                short[] pcm = new short[s.length];
                for (int k = 0; k < s.length; k++) {
                    float v = s[k];
                    if (v > 1.0f) { v = 1.0f; } else if (v < -1.0f) { v = -1.0f; }
                    pcm[k] = (short) (v * 32767);
                }
                int off = 0;
                while (off < pcm.length && !stopFlag) {
                    int w = at.write(pcm, off, pcm.length - off, AudioTrack.WRITE_BLOCKING);
                    if (w <= 0) { err = "speak: AudioTrack.write returned " + w; break; }
                    off += w;
                    played += w;
                    written += w;
                }
            }
            if (at != null && !stopFlag) {
                // wait for playback to drain: the head must pass everything we wrote.
                // The old loop broke as soon as two samples 400 ms apart were equal,
                // which on a 10 second stream buffer can happen while seconds of audio
                // are still queued, and the release() below then threw the tail away.
                long end = System.currentTimeMillis() + 60000;
                while (!stopFlag && System.currentTimeMillis() < end) {
                    if (at.getPlaybackHeadPosition() >= written) { break; }
                    Thread.sleep(50);
                }
                /* The head reaching the last written sample is not the same as the last sample
                   being heard: the mixer still holds a few frames, and stop()/release() right here
                   is what made the final syllable disappear. Give the tail its time. */
                if (!stopFlag) { try { Thread.sleep(180); } catch (InterruptedException ignored) { } }
            }
        } catch (Throwable t) {
            err = "speak: " + t;
        } finally {
            try { if (at != null) { at.stop(); at.release(); } } catch (Throwable t) { }
            synchronized (lock) { if (track == at) { track = null; } }
            speaking = false;
            jsCb("__onSpeakDone");
        }
    }

    @JavascriptInterface public void stop() {
        gen++;
        stopFlag = true;
        synchronized (lock) {
            try { if (track != null) { track.pause(); track.flush(); } } catch (Throwable t) { }
        }
        Thread w = worker;
        if (w != null && w != Thread.currentThread()) {
            try { w.join(1500); } catch (Throwable t) { }
        }
    }

    @JavascriptInterface public void deleteFiles() {
        stop();
        ready = false;
        try { if (tts != null) { tts.release(); } } catch (Throwable t) { }
        tts = null;
        delTree(dir);
        dir.mkdirs();
        msg = "deleted";
        dlDone = 0;
    }

    private static void delTree(File f) {
        File[] k = f.listFiles();
        if (k != null) { for (File x : k) { delTree(x); } }
        f.delete();
    }
}
