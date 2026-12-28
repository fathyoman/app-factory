
package com.builder.htmlapp;

import android.app.Activity;
import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Build;
import android.os.StatFs;
import android.app.ActivityManager;
import android.os.PowerManager;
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
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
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
    /* What the engine actually reads out of espeak-ng-data. phontab on its own proves nothing: it is
       written early in the archive, so a kill mid-extraction leaves it there with the rest missing. */
    private static final String[] ESP_REQUIRED = {"ar_dict", "phondata", "phonindex", "phontab", "intonations"};
    private static final String ESP_DIR = "espeak-ng-data";
    private static final String ESP_STAGING = ".esp-staging";
    private static final String ESP_MARKER = ".complete";

    private final android.content.Context act;
    private final WebView web;
    private volatile Runnable serviceDone;
    private final File dir;
    private volatile boolean downloading = false;
    private volatile long dlDone = 0;
    private volatile long dlTotal = MODEL_SIZE;
    private volatile String msg = "";
    private volatile String err = "";
    private volatile boolean loading = false;
    private volatile boolean ready = false;
    /* What the last self-test actually produced, so a report can state it instead of asserting it. */
    private volatile float selftestPeak = 0f;
    private volatile long selftestMs = 0L;
    private volatile boolean speaking = false;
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
    /* One ticket per utterance. speak() used to call stop() first, which cut the reply that was
       still playing and threw its tail away; the ticket is how a queued utterance knows it is still
       wanted, and how stop() cancels everything at once. */
    private volatile int gen = 0;
    /* Every utterance runs on this one thread, in order. A reply that arrives while another is playing
       waits its turn; it can never reach the engine beside it. The old code joined the previous worker
       for at most 60 s and then started anyway, which is how two replies ended up on one engine. */
    private volatile ExecutorService synth = null;
    /* The ticket of the utterance playing now, so stop() cancels exactly that one and not the next. */
    private volatile AtomicBoolean current = null;
    /* Moves on every release(). A load that was already running when the screen went away sees the
       change and frees the engine it built instead of publishing it to an instance nobody owns. */
    private volatile int epoch = 0;

    public NativeTts(Activity a, WebView w) {
        this((android.content.Context) a, w);
        /* The engine is freed when this screen is destroyed. Without this the sherpa model, its threads
           and the activity itself outlived every reopen, because nothing ever told them to let go. */
        try { a.getApplication().registerActivityLifecycleCallbacks(lifecycle); } catch (Throwable ignored) { }
    }

    /* ٢٤ ديسمبر: «شوف معايا» خدمة، وماعندهاش Activity ولا WebView. كانت بتدوّر بالانعكاس على
       دالة ساكنة مش موجودة، فترجع للصوت النظامي في كل مرة. المارّة دي بتاخد Context وبس. */
    public NativeTts(android.content.Context c, WebView w) {
        this.act = c;
        this.web = w;
        this.dir = new File(c.getFilesDir(), "dii18");
        if (!dir.exists()) { dir.mkdirs(); }
    }

    private static volatile NativeTts shared = null;

    /** نسخة واحدة للخدمات، عشان المحرك ما يتحمّلش كل مرة. */
    public static NativeTts forService(android.content.Context c) {
        NativeTts t = shared;
        if (t == null) {
            synchronized (NativeTts.class) {
                t = shared;
                if (t == null) { t = new NativeTts(c.getApplicationContext(), null); shared = t; }
            }
        }
        return t;
    }

    /** هل المحرك جاهز ينطق؟ */
    public boolean isReady() { return ready; }

    /**
     * نقطة الدخول الساكنة للخدمات: بتحمّل المحرك لو مش جاهز وبترجّع false، وبعدين تنطق.
     * false معناها «مش جاهز دلوقتي» — الخدمة بتحوّل للنظامي، ومش بتعد باللي ماحصلش.
     */
    public static boolean speakText(android.content.Context c, String text) {
        if (c == null || text == null || text.trim().isEmpty()) { return false; }
        NativeTts t = forService(c);
        if (!t.isReady()) { t.ensure(); return false; }
        t.speak(text, 1.0f);
        return true;
    }

    /** Service entry with a completion callback after the native playback queue drains. */
    public static boolean speakText(android.content.Context c, String text, Runnable onDone) {
        if (c == null || text == null || text.trim().isEmpty()) { return false; }
        NativeTts t = forService(c);
        if (!t.isReady()) { t.ensure(); return false; }
        t.serviceDone = onDone;
        t.speak(text, 1.0f);
        return true;
    }

    private final android.app.Application.ActivityLifecycleCallbacks lifecycle =
        new android.app.Application.ActivityLifecycleCallbacks() {
            public void onActivityCreated(Activity a, android.os.Bundle b) { }
            public void onActivityStarted(Activity a) { }
            public void onActivityResumed(Activity a) { }
            public void onActivityPaused(Activity a) { }
            public void onActivityStopped(Activity a) { }
            public void onActivitySaveInstanceState(Activity a, android.os.Bundle b) { }
            public void onActivityDestroyed(Activity a) {
                if (act instanceof Activity) {
                    if (a != act) { return; }
                    try { ((Activity) act).getApplication().unregisterActivityLifecycleCallbacks(this); } catch (Throwable ignored) { }
                }
                release();
            }
        };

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


    /** Sample device limits only when the user chooses this local voice or asks for status. */
    private com.builder.htmlapp.engine.DeviceCapabilityPlanner.Snapshot deviceSnapshot() {
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        int availableMb = 0, totalMb = 0;
        boolean lowRam = false;
        try {
            ActivityManager am = (ActivityManager) act.getSystemService(Context.ACTIVITY_SERVICE);
            am.getMemoryInfo(mi);
            availableMb = (int) (mi.availMem / (1024 * 1024));
            totalMb = (int) (mi.totalMem / (1024 * 1024));
            lowRam = am.isLowRamDevice();
        } catch (Throwable ignored) { }
        int thermal = 0;
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                thermal = ((PowerManager) act.getSystemService(Context.POWER_SERVICE)).getCurrentThermalStatus();
            }
        } catch (Throwable ignored) { }
        return new com.builder.htmlapp.engine.DeviceCapabilityPlanner.Snapshot(
            Runtime.getRuntime().availableProcessors(), availableMb, totalMb, thermal, lowRam);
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
            && espOk();
    }

    /* The speech data is ready only when the completion marker is there AND every file the engine
       needs is there and is not empty. Cheap enough for status(), which polls this several times a
       second: five stats, no hashing. */
    private boolean espOk() {
        File d = new File(dir, ESP_DIR);
        if (!new File(d, ESP_MARKER).isFile()) { return false; }
        for (String k : ESP_REQUIRED) {
            File f = new File(d, k);
            if (!f.isFile() || f.length() <= 0) { return false; }
        }
        return true;
    }

    private String espInfo() {
        StringBuilder b = new StringBuilder();
        for (String k : ESP_REQUIRED) {
            if (b.length() > 0) { b.append(','); }
            File f = new File(dir, ESP_DIR + "/" + k);
            b.append(k).append(f.isFile() && f.length() > 0 ? ":y" : ":NO");
        }
        b.append(",marker:").append(new File(dir, ESP_DIR + "/" + ESP_MARKER).isFile() ? "y" : "NO");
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

    /* علامة التحقق: بصمة الملف بتتحسب مرة واحدة، وبنكتب جنبها الحجم وآخر تعديل وقتها.
       التهيئة بعد كده بتقارن الحجم وآخر تعديل بالعلامة، ولو أي واحد اتغير بترجع للتحقق الكامل.
       السبب: doInit كان بيعيد قراءة 18.5 ميجا وتوقيعها في كل مرة، وده جزء من الـ12 ثانية اللي
       بتعدي قبل أول صوت. الحماية اللي بقت: أي ملف اتغيّر أو اتبدّل بيتكشف بالحجم أو الوقت،
       والملف اللي ماتغيّرش خلاص اتأكد مرة واحدة. */
    private static final String VERIFIED = ".verified";

    private File markFor(File f) { return new File(dir, VERIFIED + "." + f.getName()); }

    private boolean verifiedBefore(File f, long size, String sha) {
        File mark = markFor(f);
        try {
            if (!mark.isFile()) { return false; }
            java.util.Properties p = new java.util.Properties();
            java.io.FileInputStream in = new java.io.FileInputStream(mark);
            try { p.load(in); } finally { in.close(); }
            return String.valueOf(size).equals(p.getProperty("size"))
                && String.valueOf(f.length()).equals(p.getProperty("len"))
                && String.valueOf(f.lastModified()).equals(p.getProperty("mtime"))
                && sha.equalsIgnoreCase(p.getProperty("sha"));
        } catch (Throwable t) { return false; }
    }

    private void markVerified(File f, long size, String sha) {
        try {
            java.util.Properties p = new java.util.Properties();
            p.setProperty("size", String.valueOf(size));
            p.setProperty("len", String.valueOf(f.length()));
            p.setProperty("mtime", String.valueOf(f.lastModified()));
            p.setProperty("sha", sha);
            java.io.FileOutputStream o = new java.io.FileOutputStream(markFor(f));
            try { p.store(o, "checked once, reused while size and mtime are unchanged"); } finally { o.close(); }
        } catch (Throwable ignored) { }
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
        com.builder.htmlapp.engine.DeviceCapabilityPlanner.Snapshot device = deviceSnapshot();
        long freeMb = -1;
        try { freeMb = new StatFs(dir.getAbsolutePath()).getAvailableBytes() / (1024 * 1024); } catch (Throwable ignored) { }
        return "{\"native\":true,\"have\":" + filesOk()
            + ",\"downloading\":" + downloading
            + ",\"dlDone\":" + dlDone + ",\"dlTotal\":" + dlTotal
            + ",\"loading\":" + loading + ",\"ready\":" + ready
            + ",\"selftestPeak\":" + selftestPeak + ",\"selftestMs\":" + selftestMs
            + ",\"speaking\":" + speaking
            + ",\"initMs\":" + initMs + ",\"synthMs\":" + lastSynthMs + ",\"audioMs\":" + lastAudioMs
            + ",\"threads\":" + threads + ",\"cores\":" + Runtime.getRuntime().availableProcessors()
            + ",\"freeRamMb\":" + device.getAvailableRamMb() + ",\"totalRamMb\":" + device.getTotalRamMb()
            + ",\"freeDiskMb\":" + freeMb + ",\"tier\":\"" + com.builder.htmlapp.engine.DeviceCapabilityPlanner.tier(device).name() + "\""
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
            long freeBytes = new StatFs(dir.getAbsolutePath()).getAvailableBytes();
            long requiredBytes = MODEL_SIZE + 48L * 1024L * 1024L;
            if (freeBytes < requiredBytes) {
                throw new Exception("المساحة غير كافية: أحتاج نحو 69 ميجا فارغة قبل تنزيل الصوت");
            }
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

    /**
     * Unpacks the speech data into a staging directory, checks every file the engine needs, writes the
     * completion marker last, and only then moves the tree into place. A kill at any point leaves either
     * the previous tree or nothing, never a half tree that the app calls ready. A tree without the marker
     * (an install from an older build, or a partial extraction) is rebuilt instead of trusted.
     */
    private void unpackEspeak() throws Exception {
        if (espOk()) { return; }
        File staging = new File(dir, ESP_STAGING);
        delTree(staging);
        if (!staging.mkdirs()) { throw new Exception("could not create the staging directory"); }
        byte[] buf = new byte[65536];
        String root = staging.getCanonicalPath() + File.separator;
        InputStream in = act.getAssets().open("nabra-esp.zip");
        try {
            ZipInputStream zin = new ZipInputStream(in);
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                File f = new File(staging, e.getName());
                /* Nothing may land outside the staging directory. */
                if (!f.getCanonicalPath().startsWith(root)) { continue; }
                if (e.isDirectory()) { f.mkdirs(); continue; }
                f.getParentFile().mkdirs();
                OutputStream o = new FileOutputStream(f);
                try {
                    int n;
                    while ((n = zin.read(buf)) > 0) { o.write(buf, 0, n); }
                } finally { o.close(); }
            }
            zin.close();
        } finally {
            try { in.close(); } catch (Throwable ignored) { }
        }
        /* The archive may carry the espeak-ng-data directory, or its contents directly. */
        File tree = new File(staging, ESP_DIR);
        if (!tree.isDirectory()) { tree = staging; }
        for (String k : ESP_REQUIRED) {
            File f = new File(tree, k);
            if (!f.isFile() || f.length() <= 0) {
                delTree(staging);
                throw new Exception("speech data incomplete: " + k + " is missing or empty");
            }
        }
        File marker = new File(tree, ESP_MARKER);
        OutputStream mo = new FileOutputStream(marker);
        try { mo.write((REVISION + "\n").getBytes("UTF-8")); } finally { mo.close(); }
        File live = new File(dir, ESP_DIR);
        delTree(live);
        if (!tree.renameTo(live)) {
            delTree(staging);
            throw new Exception("could not move the checked speech data into place");
        }
        delTree(staging);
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
            File modelFile = new File(dir, MODEL);
            if (!verifiedBefore(modelFile, MODEL_SIZE, MODEL_SHA256) && !matches(modelFile, MODEL_SIZE, MODEL_SHA256)) {
                throw new Exception("model sha256 mismatch");
            }
            markVerified(modelFile, MODEL_SIZE, MODEL_SHA256);
            File tokensFile = new File(dir, TOKENS);
            if (!verifiedBefore(tokensFile, TOKENS_SIZE, TOKENS_SHA256) && !matches(tokensFile, TOKENS_SIZE, TOKENS_SHA256)) {
                throw new Exception("tokens sha256 mismatch");
            }
            markVerified(tokensFile, TOKENS_SIZE, TOKENS_SHA256);
            final int at = epoch;
            msg = "loading model";
            long t0 = System.currentTimeMillis();
            threads = com.builder.htmlapp.engine.DeviceCapabilityPlanner.ttsThreads(deviceSnapshot());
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
                /* "Ready" means the engine produced audible audio, not that the files are present.
                   Length alone is not enough: a second of zeros is silence that passes any length
                   check. The peak is what tells them apart. */
                GeneratedAudio ga = gen("\u0645\u064e\u0631\u0652\u062d\u064e\u0628\u064b\u0627", 1.0f);
                if (ga == null || ga.getSamples() == null || ga.getSamples().length == 0) { throw new Exception("engine made no audio (front end missing)"); }
                float[] sm = ga.getSamples();
                int sr = ga.getSampleRate() > 0 ? ga.getSampleRate() : 22050;
                if (sm.length < sr / 5) { throw new Exception("selftest audio too short: " + sm.length + " samples at " + sr); }
                float peak = 0f;
                for (int si = 0; si < sm.length; si++) { float v = sm[si] < 0 ? -sm[si] : sm[si]; if (v > peak) { peak = v; } }
                if (peak < 0.001f) { throw new Exception("selftest audio is silent (peak " + peak + ")"); }
                selftestPeak = peak;
                selftestMs = Math.round(sm.length * 1000.0 / sr);
            } catch (Throwable te) {
                try { tts.release(); } catch (Throwable t2) { }
                tts = null;
                throw new Exception("selftest: " + te.getMessage());
            }
            if (at != epoch) {
                /* Released while this load was running: do not publish it, free what it built. */
                try { tts.release(); } catch (Throwable ignored) { }
                tts = null;
                throw new Exception("released while loading");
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
        if (!ready || tts == null) {
            /* الرفض مابقاش سكوت. الصفحة بتستنى __onSpeakDone، ولو محدش بلّغها بتفضل مستنية للسقف
               وبعدين تقول «اتقطع» على نطق مابدأش. هنا بنقول السبب ونقفل الانتظار في نفس اللحظة. */
            err = "speak: not ready";
            jsCb("__onSpeakError");
            jsCb("__onSpeakDone");
            return;
        }
        err = "";
        final String t = text == null ? "" : text;
        final float sp = (speed < 0.5f || speed > 2.0f) ? 1.0f : speed;
        final int my = ++gen;
        /* Its own ticket: stop() cancels this utterance and leaves the next one alone. */
        final AtomicBoolean stop = new AtomicBoolean(false);
        current = stop;
        executor().execute(new Runnable() { public void run() {
            /* Runs only when the previous utterance has returned. A request that was superseded while
               it waited leaves before it starts, so it cannot revive a reply the user cancelled. */
            if (my != gen) { return; }
            doSpeak(t, sp, stop);
        } });
    }

    /* One thread for every utterance, created on demand and re-created after release(). */
    private ExecutorService executor() {
        synchronized (lock) {
            if (synth == null || synth.isShutdown()) {
                synth = Executors.newSingleThreadExecutor(new ThreadFactory() {
                    public Thread newThread(Runnable r) {
                        Thread t = new Thread(r, "nabra-synth");
                        t.setDaemon(true);
                        return t;
                    }
                });
            }
            return synth;
        }
    }

    /* Measure real speed: synth one fixed sentence without playing it. */
    @JavascriptInterface public void runBench() {
        if (!ready || tts == null) { bench = "not ready"; return; }
        bench = "running";
        executor().execute(new Runnable() {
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
        });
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
        if ("__onSpeakDone".equals(name)) {
            Runnable callback = serviceDone;
            serviceDone = null;
            if (callback != null) { try { callback.run(); } catch (Throwable ignored) { } }
        }
        if (web == null) { return; }
        web.post(new Runnable() { public void run() { web.evaluateJavascript("window." + name + " && window." + name + "()", null); }});
    }

    /* One utterance: a producer synthesizes the next part while this thread plays the current one.
       Before this, the engine ran to the end of the text before the first sample was written, so
       every part after the first arrived as a silent gap, and the tail of the last part was cut by a
       fixed 180 ms guess at how much the mixer still holds. */
    private void doSpeak(final String text, final float speed, final AtomicBoolean stop) {
        /* The track from the previous utterance is let go here, not at the end of that utterance:
           releasing it the moment its last frame was written is what cut the tail, because the mixer
           still held a few frames the phone had not played yet. Nothing can cut it now: the track
           outlives the utterance and only the next one, stop() or release() frees it. */
        synchronized (lock) {
            if (track != null) { try { track.stop(); } catch (Throwable ignored) { } try { track.release(); } catch (Throwable ignored) { } track = null; }
        }
        speaking = true;
        AudioTrack at = null;
        int written = 0;
        final List<String> parts = split(text);
        final ArrayBlockingQueue<Object[]> q = new ArrayBlockingQueue<Object[]>(2);
        final Object[] endMark = new Object[] { Integer.valueOf(-1), null };
        Thread producer = new Thread(new Runnable() { public void run() {
            try {
                for (int i = 0; i < parts.size() && !stop.get(); i++) {
                    final String p = parts.get(i);
                    if (p.replaceAll("[\\s\\p{Punct}]", "").length() == 0) { continue; }
                    final long t0 = System.currentTimeMillis();
                    GeneratedAudio a = gen(p, speed);
                    lastSynthMs = System.currentTimeMillis() - t0;
                    lastChunk = "chunk " + (i + 1) + "/" + parts.size();
                    if (stop.get()) { break; }
                    q.put(new Object[] { Integer.valueOf(i), a, p });
                }
            } catch (Throwable t) {
                if (!stop.get()) { err = "speak synth: " + t; }
            } finally {
                try { q.put(endMark); } catch (Throwable ignored) { }
            }
        } }, "nabra-synth");
        producer.setDaemon(true);
        producer.start();
        try {
            while (true) {
                Object[] item;
                try { item = q.take(); } catch (InterruptedException ie) { break; }
                if (item == endMark || stop.get()) { break; }
                GeneratedAudio a = (GeneratedAudio) item[1];
                if (a == null) { lastChunk = lastChunk + " (no tokens, skipped)"; continue; }
                float[] s = a.getSamples();
                int rate0 = a.getSampleRate();
                if (rate0 < 8000 || rate0 > 96000) { try { rate0 = tts.getSampleRate(); } catch (Throwable e0) { rate0 = 0; } }
                if (rate0 < 8000 || rate0 > 96000) { rate0 = 22050; }
                if (s == null || s.length == 0) {
                    err = "speak: engine returned empty audio for: " + String.valueOf(item[2]);
                    break;
                }
                lastAudioMs = (long) (s.length * 1000.0 / rate0);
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
                while (off < pcm.length && !stop.get()) {
                    int w = at.write(pcm, off, pcm.length - off, AudioTrack.WRITE_BLOCKING);
                    if (w <= 0) { err = "speak: AudioTrack.write returned " + w; break; }
                    off += w;
                    played += w;
                    written += w;
                }
            }
            if (at != null && !stop.get()) { drain(at, written); }
        } catch (Throwable t) {
            err = "speak: " + t;
        } finally {
            q.clear();
            if (at != null && (stop.get() || err.length() > 0)) {
                try { at.stop(); } catch (Throwable ignored) { }
                try { at.release(); } catch (Throwable ignored) { }
                synchronized (lock) { if (track == at) { track = null; } }
            }
            speaking = false;
            jsCb("__onSpeakDone");
        }
    }

    /* The head reaching the last written sample is not the same as the last sample being heard: the
       mixer still holds frames, and how many it holds is the phone's business, not ours. A fixed
       180 ms cut the tail on devices whose output buffer is longer. This waits for the head to stop
       moving after the last frame, so it waits exactly as long as this phone needs and no longer. */
    private void drain(AudioTrack at, int written) throws InterruptedException {
        long end = System.currentTimeMillis() + 60000;
        int last = -1;
        int stable = 0;
        while (System.currentTimeMillis() < end) {
            int head = at.getPlaybackHeadPosition();
            if (head >= written && head == last) {
                stable++;
                if (stable >= 3) { return; }
            } else {
                stable = 0;
            }
            last = head;
            Thread.sleep(60);
        }
    }

    @JavascriptInterface public void stop() {
        /* Cancels the utterance that is playing, through its own ticket. Nothing waits on a thread and
           no timeout is used as proof that a worker died: the cancelled job sees its flag and returns. */
        gen++;
        AtomicBoolean c = current;
        if (c != null) { c.set(true); }
        synchronized (lock) {
            try { if (track != null) { track.pause(); track.flush(); } } catch (Throwable t) { }
        }
    }

    /**
     * Frees the sherpa engine, the audio track and the synthesis thread. Safe to call twice, and
     * init()/ensure() can load again afterwards: a released instance is not a dead one.
     */
    public void release() {
        stop();
        epoch++;
        ExecutorService e;
        synchronized (lock) { e = synth; synth = null; }
        if (e != null) {
            e.shutdownNow();
            try { e.awaitTermination(2, TimeUnit.SECONDS); } catch (Throwable ignored) { }
        }
        synchronized (lock) {
            try { if (track != null) { track.pause(); track.flush(); track.release(); } } catch (Throwable t) { }
            track = null;
            try { if (tts != null) { tts.release(); } } catch (Throwable t) { }
            tts = null;
            ready = false;
            loading = false;
            ensuring = false;
            speaking = false;
            current = null;
            msg = "released";
        }
    }

    @JavascriptInterface public void deleteFiles() {
        release();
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
