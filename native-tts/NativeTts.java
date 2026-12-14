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
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig;
import java.io.BufferedInputStream;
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
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;

/* Native offline TTS (sherpa-onnx, JNI). Runs on its own threads, never on the UI thread.
   JS bridge name: NativeTts. All methods return quickly.

   Two engines share this class, one at a time:

   - "st": Supertonic 3 int8, the default. Ten preset voices (F1-F5, M1-M5), 44.1 kHz, 31 languages
     including Arabic. One 128.8 MB package, unpacked on first use.
   - "piper": the older Piper ar_JO-SA_dii voice, 22.05 kHz, one speaker. It is kept because its code
     and its download path are proven, but it is NOT offered: sherpa-onnx 2.0.x removed the espeak
     front end that voice depends on, so it produces no audio on this engine. See
     docs/native-voice.md. Do not re-offer it without a lexicon for that voice. */
public class NativeTts {
    /* ---------- engine choice ---------- */
    static final String ENGINE_ST = "st";
    static final String ENGINE_PIPER = "piper";
    /* sid order inside voice.bin is the sorted order of the preset files: F1..F5 then M1..M5.
       Upstream builds the file with sorted(glob("*.json")), and the measured pitch agrees:
       sids 0-4 sit at 160-205 Hz, sids 5-9 at 86-126 Hz. */
    static final String[] VOICE_NAMES = {"F1", "F2", "F3", "F4", "F5", "M1", "M2", "M3", "M4", "M5"};
    static final int ST_VOICES = VOICE_NAMES.length;

    /* ---------- Supertonic 3 int8 package ---------- */
    /* Pinned by release asset name and by the sha256 of the bytes that asset serves, so a re-upload
       under the same name cannot pass. The seven files inside are pinned too: the tarball hash is
       checked before anything is unpacked, and every file is checked again as it lands. */
    private static final String ST_PKG = "sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2";
    private static final String ST_PKG_URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/" + ST_PKG;
    private static final long ST_PKG_SIZE = 128774318L;
    private static final String ST_PKG_SHA256 = "82fa96f91c4ef8abaae3a14a3f4153facf88bed821d1f7331cec2700f432c427";
    private static final String ST_DIR = "st3";
    private static final String ST_STAGING = ".st3-staging";
    private static final String ST_MARKER = ".complete";
    private static final String ST_FILES[] = {
        "duration_predictor.int8.onnx", "text_encoder.int8.onnx", "vector_estimator.int8.onnx",
        "vocoder.int8.onnx", "tts.json", "unicode_indexer.bin", "voice.bin"
    };
    private static final long ST_SIZES[] = { 3700147L, 36416150L, 78400833L, 25991073L, 8253L, 262144L, 517168L };
    private static final String ST_SHA256[] = {
        "c3eb91414d5ff8a7a239b7fe9e34e7e2bf8a8140d8375ffb14718b1c639325db",
        "c7befd5ea8c3119769e8a6c1486c4edc6a3bc8365c67621c881bbb774b9902ff",
        "20cd86fa5c6effedfda0e7cffe5b0569ca401c440a0c3a1d72bf39286c0db3fd",
        "e923d60f53f95eb1ce235f1dc33ec56d9c057823c96fa6f8acf98f32b0da6152",
        "42078d3aef1cd43ab43021f3c54f47d2d75ceb4e75f627f118890128b06a0d09",
        "8402ca48e5189a8950138580b0fff64db6f072f24ac07cd54ba8b2fbb9883b30",
        "67d5209b0ee8ce6c74105ffbe12fe6a7628aea3b4ba2fcb308a4a67938a93ce8"
    };

    /* ---------- Piper voice (kept, not offered) ---------- */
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

    private final Activity act;
    private final WebView web;
    private final File dir;
    /* Which engine the user picked. Default is Supertonic; Piper stays reachable through the bridge
       for anyone who sets it explicitly, and is not offered in the UI. */
    private volatile String engine = ENGINE_ST;
    /* Which of the ten Supertonic voices. Clamped to 0..9. */
    private volatile int voice = 0;
    private volatile boolean downloading = false;
    private volatile long dlDone = 0;
    private volatile long dlTotal = ST_PKG_SIZE;
    private volatile String msg = "";
    private volatile String err = "";
    private volatile boolean loading = false;
    private volatile boolean ready = false;
    private volatile boolean speaking = false;
    private volatile long initMs = -1;
    private volatile long lastSynthMs = -1;
    private volatile long lastAudioMs = -1;
    private volatile String lastChunk = "";
    private volatile String bench = "";
    private volatile long played = 0;
    private volatile boolean ensuring = false;
    private volatile int threads = 4;
    /* True once this process has hashed the whole Supertonic package. Hashing 141.9 MB on every init
       would add a second or two to every screen open; the bytes are checked in full the first time and
       the marker, the sizes and the package hash carry it from there. */
    private volatile boolean pkgVerified = false;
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
        this.act = a;
        this.web = w;
        /* The directory name is historical (it was the Piper voice's), and it is kept: an install that
           already downloaded the old voice keeps those bytes where they are instead of leaking them. */
        this.dir = new File(a.getFilesDir(), "dii18");
        if (!dir.exists()) { dir.mkdirs(); }
        /* The engine is freed when this screen is destroyed. Without this the sherpa model, its threads
           and the activity itself outlived every reopen, because nothing ever told them to let go. */
        try { a.getApplication().registerActivityLifecycleCallbacks(lifecycle); } catch (Throwable ignored) { }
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
                if (a != act) { return; }
                try { act.getApplication().unregisterActivityLifecycleCallbacks(this); } catch (Throwable ignored) { }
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
        } }, "tts-ensure").start();
    }

    private boolean piper() { return ENGINE_PIPER.equals(engine); }

    private boolean filesOk() { return piper() ? piperFilesOk() : stOk(); }

    private boolean piperFilesOk() {
        File m = new File(dir, MODEL);
        File t = new File(dir, TOKENS);
        return m.exists() && m.length() == MODEL_SIZE
            && t.isFile() && t.length() == TOKENS_SIZE
            && espOk();
    }

    /* Every file the Supertonic engine opens, at the length the package pinned. The completion marker
       is written last, so a half-unpacked tree is never called ready. */
    private boolean stOk() {
        if (!new File(dir, ST_DIR + "/" + ST_MARKER).isFile()) { return false; }
        for (int i = 0; i < ST_FILES.length; i++) {
            File f = new File(dir, ST_DIR + "/" + ST_FILES[i]);
            if (!f.isFile() || f.length() != ST_SIZES[i]) { return false; }
        }
        return true;
    }

    private String stInfo() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < ST_FILES.length; i++) {
            if (b.length() > 0) { b.append(','); }
            File f = new File(dir, ST_DIR + "/" + ST_FILES[i]);
            b.append(ST_FILES[i]).append(f.isFile() && f.length() == ST_SIZES[i] ? ":y" : ":NO");
        }
        b.append(",marker:").append(new File(dir, ST_DIR + "/" + ST_MARKER).isFile() ? "y" : "NO");
        return b.toString();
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

    private String voicesJson() {
        StringBuilder b = new StringBuilder("[");
        for (int i = 0; i < VOICE_NAMES.length; i++) {
            if (i > 0) { b.append(','); }
            b.append("{\"sid\":").append(i).append(",\"name\":\"").append(VOICE_NAMES[i]).append("\"}");
        }
        return b.append(']').toString();
    }

    @JavascriptInterface public String status() {
        String abi = "";
        try { abi = Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : ""; } catch (Throwable t) { abi = ""; }
        com.builder.htmlapp.engine.DeviceCapabilityPlanner.Snapshot device = deviceSnapshot();
        long freeMb = -1;
        try { freeMb = new StatFs(dir.getAbsolutePath()).getAvailableBytes() / (1024 * 1024); } catch (Throwable ignored) { }
        return "{\"native\":true,\"engine\":\"" + esc(engine) + "\""
            + ",\"voice\":" + voice + ",\"voices\":" + voicesJson()
            + ",\"have\":" + filesOk()
            + ",\"downloading\":" + downloading
            + ",\"dlDone\":" + dlDone + ",\"dlTotal\":" + dlTotal
            + ",\"loading\":" + loading + ",\"ready\":" + ready
            + ",\"speaking\":" + speaking
            + ",\"initMs\":" + initMs + ",\"synthMs\":" + lastSynthMs + ",\"audioMs\":" + lastAudioMs
            + ",\"threads\":" + threads + ",\"cores\":" + Runtime.getRuntime().availableProcessors()
            + ",\"freeRamMb\":" + device.getAvailableRamMb() + ",\"totalRamMb\":" + device.getTotalRamMb()
            + ",\"freeDiskMb\":" + freeMb + ",\"tier\":\"" + com.builder.htmlapp.engine.DeviceCapabilityPlanner.tier(device).name() + "\""
            + ",\"abi\":\"" + esc(abi) + "\""
            + ",\"msg\":\"" + esc(msg) + "\",\"err\":\"" + esc(err) + "\""
            + ",\"esp\":\"" + esc(espInfo()) + "\""
            + ",\"pkg\":\"" + esc(stInfo()) + "\""
            + ",\"played\":" + played + ",\"vol\":" + vol(false) + ",\"volMax\":" + vol(true)
            + ",\"chunk\":\"" + esc(lastChunk) + "\",\"bench\":\"" + esc(bench) + "\"}";
    }

    /* Choose the engine. Switching frees the engine built for the other model, so the two never hold
       the device's memory at once. Unknown names fall back to Supertonic. */
    @JavascriptInterface public void setEngine(String name) {
        String next = ENGINE_PIPER.equalsIgnoreCase(name == null ? "" : name) ? ENGINE_PIPER : ENGINE_ST;
        synchronized (lock) {
            if (next.equals(engine)) { return; }
            release();
            engine = next;
            dlDone = 0;
            dlTotal = piper() ? MODEL_SIZE : ST_PKG_SIZE;
            msg = "engine " + next;
        }
    }

    /* Which of the ten Supertonic voices. Out-of-range values are clamped, never passed to the engine:
       a sid the model does not have is a crash, not an error message. */
    @JavascriptInterface public void setVoice(int sid) {
        if (sid < 0) { sid = 0; }
        if (sid > ST_VOICES - 1) { sid = ST_VOICES - 1; }
        voice = sid;
    }

    /* Download the model files in the background. */
    @JavascriptInterface public void download() {
        synchronized (lock) {
            if (downloading) { return; }
            downloading = true;
        }
        err = "";
        new Thread(new Runnable() { public void run() { doDownload(); } }, "tts-dl").start();
    }

    private void doDownload() {
        try {
            if (piper()) { piperDownload(); } else { stDownload(); }
        } catch (Throwable t) {
            err = "download: " + t;
            msg = "download failed";
        } finally {
            downloading = false;
        }
    }

    /* Supertonic: one 128.8 MB tarball, unpacked into a staging tree, every file checked, then moved
       into place. Peak disk is the tarball plus the tree (about 271 MB) until the tarball is deleted. */
    private void stDownload() throws Exception {
        if (stOk()) { return; }
        long unpacked = 0;
        for (long s : ST_SIZES) { unpacked += s; }
        long freeBytes = new StatFs(dir.getAbsolutePath()).getAvailableBytes();
        long required = ST_PKG_SIZE + unpacked + 48L * 1024L * 1024L;
        if (freeBytes < required) {
            throw new Exception("المساحة غير كافية: أحتاج نحو " + (required / (1024 * 1024)) + " ميجا فارغة قبل تنزيل الأصوات");
        }
        dlTotal = ST_PKG_SIZE;
        File pkg = new File(dir, ST_PKG);
        if (!matches(pkg, ST_PKG_SIZE, ST_PKG_SHA256)) {
            dlDone = 0;
            msg = "downloading voices";
            fetchUrl(ST_PKG_URL, pkg, ST_PKG_SIZE, ST_PKG_SHA256);
        }
        dlDone = ST_PKG_SIZE;
        msg = "unpacking voices";
        unpackPackage(pkg);
        pkgVerified = true;
        if (stOk()) {
            pkg.delete();
            msg = "files ready";
        } else {
            msg = "files incomplete";
        }
    }

    /**
     * Unpacks the pinned package into a staging directory, checks every file against its length and
     * its sha256, writes the completion marker last, and only then moves the tree into place. A kill
     * at any point leaves either the previous tree or nothing, never a half tree the app calls ready.
     */
    void unpackPackage(File pkg) throws Exception {
        File staging = new File(dir, ST_STAGING);
        delTree(staging);
        if (!staging.mkdirs()) { throw new Exception("could not create the staging directory"); }
        InputStream raw = new BufferedInputStream(new FileInputStream(pkg), 1 << 16);
        try {
            BZip2CompressorInputStream bz = new BZip2CompressorInputStream(raw);
            try { untar(bz, staging); } finally { bz.close(); }
        } finally { raw.close(); }
        /* The archive carries the model inside a directory of its own today
           (sherpa-onnx-supertonic-3-tts-int8-2026-05-11/). The tree is the directory that holds every
           pinned file: one layout is checked, not guessed, and an unrecognised one installs nothing. */
        File tree = packageRoot(staging, ST_FILES);
        if (tree == null) {
            delTree(staging);
            throw new Exception("package layout not recognised: no directory holds all seven files");
        }
        for (int i = 0; i < ST_FILES.length; i++) {
            File f = new File(tree, ST_FILES[i]);
            if (!f.isFile() || f.length() != ST_SIZES[i]) {
                delTree(staging);
                throw new Exception("package incomplete: " + ST_FILES[i] + " is missing or the wrong length");
            }
            if (!sha256(f).equalsIgnoreCase(ST_SHA256[i])) {
                delTree(staging);
                throw new Exception("package file does not match its pin: " + ST_FILES[i]);
            }
        }
        File marker = new File(tree, ST_MARKER);
        OutputStream mo = new FileOutputStream(marker);
        try { mo.write((ST_PKG_SHA256 + "\n").getBytes("UTF-8")); } finally { mo.close(); }
        File live = new File(dir, ST_DIR);
        delTree(live);
        if (!tree.renameTo(live)) {
            delTree(staging);
            throw new Exception("could not move the checked voice files into place");
        }
        delTree(staging);
    }

    /** The directory under [staging] that holds every one of [names], or null. */
    static File packageRoot(File staging, String[] names) {
        if (holds(staging, names)) { return staging; }
        File[] kids = staging.listFiles();
        if (kids != null) {
            for (File k : kids) {
                if (k.isDirectory() && holds(k, names)) { return k; }
            }
        }
        return null;
    }

    private static boolean holds(File dir, String[] names) {
        for (String n : names) {
            if (!new File(dir, n).isFile()) { return false; }
        }
        return true;
    }

    /**
     * Minimal tar reader. The package is a plain ustar archive: 512-byte headers, an octal size, the
     * name in the first 100 bytes. PAX and GNU long-name records are honoured because they cost a few
     * lines and a differently built tarball must not silently land files under truncated names.
     */
    static void untar(InputStream in, File root) throws Exception {
        String rootPath = root.getCanonicalPath() + File.separator;
        byte[] h = new byte[512];
        byte[] buf = new byte[1 << 16];
        String longName = null;
        String paxName = null;
        while (true) {
            if (!readFully(in, h)) { return; }
            if (allZero(h)) { return; }
            char type = (char) (h[156] & 0xff);
            long size = tarNumber(h, 124, 12);
            String name = longName != null ? longName : (paxName != null ? paxName : tarName(h));
            longName = null;
            paxName = null;
            if (type == 'x' || type == 'g') {
                byte[] rec = new byte[(int) size];
                if (!readFully(in, rec)) { throw new Exception("truncated pax header"); }
                skipPadding(in, size);
                paxName = paxPath(new String(rec, "UTF-8"));
                continue;
            }
            if (type == 'L') {
                byte[] rec = new byte[(int) size];
                if (!readFully(in, rec)) { throw new Exception("truncated long name"); }
                skipPadding(in, size);
                int end = 0;
                while (end < rec.length && rec[end] != 0) { end++; }
                longName = new String(rec, 0, end, "UTF-8");
                continue;
            }
            if (type == '5') { skipPadding(in, size); continue; }
            if (type != '0' && type != 0) { skipPadding(in, size); continue; }
            if (name == null || name.length() == 0) { throw new Exception("tar entry with no name"); }
            /* Nothing may land outside the staging directory. */
            File f = new File(root, name);
            if (!f.getCanonicalPath().startsWith(rootPath)) { skipPadding(in, size); continue; }
            f.getParentFile().mkdirs();
            OutputStream o = new FileOutputStream(f);
            try {
                long left = size;
                while (left > 0) {
                    int n = in.read(buf, 0, (int) Math.min((long) buf.length, left));
                    if (n <= 0) { throw new Exception("truncated tar entry: " + name); }
                    o.write(buf, 0, n);
                    left -= n;
                }
            } finally { o.close(); }
            skipPadding(in, size);
        }
    }

    private static boolean readFully(InputStream in, byte[] b) throws Exception {
        int off = 0;
        while (off < b.length) {
            int n = in.read(b, off, b.length - off);
            if (n < 0) {
                if (off == 0) { return false; }
                throw new Exception("truncated archive");
            }
            off += n;
        }
        return true;
    }

    private static boolean allZero(byte[] b) {
        for (byte x : b) { if (x != 0) { return false; } }
        return true;
    }

    private static void skipPadding(InputStream in, long size) throws Exception {
        long pad = (512 - (size % 512)) % 512;
        byte[] skip = new byte[(int) pad];
        if (pad > 0 && !readFully(in, skip)) { throw new Exception("truncated archive padding"); }
    }

    private static long tarNumber(byte[] h, int off, int len) throws Exception {
        long v = 0;
        int i = off, end = off + len;
        while (i < end && (h[i] == ' ' || h[i] == 0)) { i++; }
        for (; i < end; i++) {
            int c = h[i] & 0xff;
            if (c == 0 || c == ' ') { break; }
            if (c < '0' || c > '7') { throw new Exception("bad tar number"); }
            v = (v << 3) + (c - '0');
        }
        return v;
    }

    private static String tarName(byte[] h) throws Exception {
        int end = 0;
        while (end < 100 && h[end] != 0) { end++; }
        String name = new String(h, 0, end, "UTF-8");
        int pend = 345;
        while (pend < 500 && h[pend] != 0) { pend++; }
        if (pend > 345) { name = new String(h, 345, pend - 345, "UTF-8") + "/" + name; }
        return name;
    }

    /* A pax record is "<length> <key>=<value>\n" repeated. Only the path matters here. */
    private static String paxPath(String rec) {
        int i = 0;
        while (i < rec.length()) {
            int sp = rec.indexOf(' ', i);
            if (sp < 0) { return null; }
            int len;
            try { len = Integer.parseInt(rec.substring(i, sp)); } catch (Exception e) { return null; }
            if (len <= 0 || i + len > rec.length()) { return null; }
            String kv = rec.substring(sp + 1, i + len - 1);
            int eq = kv.indexOf('=');
            if (eq > 0 && "path".equals(kv.substring(0, eq))) { return kv.substring(eq + 1); }
            i += len;
        }
        return null;
    }

    private void piperDownload() {
        try {
            long freeBytes = new StatFs(dir.getAbsolutePath()).getAvailableBytes();
            long requiredBytes = MODEL_SIZE + 48L * 1024L * 1024L;
            if (freeBytes < requiredBytes) {
                throw new Exception("المساحة غير كافية: أحتاج نحو 69 ميجا فارغة قبل تنزيل الصوت");
            }
            dlTotal = MODEL_SIZE;
            msg = "unpacking speech data";
            unpackEspeak();
            fetch(TOKENS, TOKENS_SIZE, TOKENS_SHA256);
            dlDone = 0;
            msg = "downloading model";
            fetch(MODEL, MODEL_SIZE, MODEL_SHA256);
            msg = piperFilesOk() ? "files ready" : "files incomplete";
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
        fetchUrl(BASE + name, new File(dir, name), expect, sha);
    }

    private void fetchUrl(String url, File out, long expect, String sha) throws Exception {
        if (matches(out, expect, sha)) {
            if (expect > 0) { dlDone = expect; }
            return;
        }
        /* A file of the wrong bytes is not a working model: it goes before the new one is asked for. */
        if (out.exists() && !out.delete()) { throw new Exception("the old " + out.getName() + " could not be removed"); }
        File tmp = new File(out.getAbsolutePath() + ".tmp");
        if (tmp.exists() && !tmp.delete()) { throw new Exception("a stale temporary file blocks " + out.getName()); }
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(true);
        c.setConnectTimeout(20000);
        c.setReadTimeout(30000);
        try {
            int code = c.getResponseCode();
            if (code != 200) { throw new Exception("http " + code + " for " + out.getName()); }
            long announced = c.getContentLengthLong();
            if (expect > 0 && announced > 0 && announced != expect) {
                throw new Exception("the server announced " + announced + " bytes for " + out.getName() + ", expected " + expect);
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
        new Thread(new Runnable() { public void run() { doInit(); } }, "tts-init").start();
    }

    private void doInit() {
        try {
            if (!filesOk()) { throw new Exception("model files missing"); }
            final int at = epoch;
            msg = "loading model";
            long t0 = System.currentTimeMillis();
            threads = com.builder.htmlapp.engine.DeviceCapabilityPlanner.ttsThreads(deviceSnapshot());
            OfflineTts built = piper() ? buildPiper() : buildSupertonic();
            try {
                GeneratedAudio ga = gen(built, "\u0645\u064e\u0631\u0652\u062d\u064e\u0628\u064b\u0627", 1.0f);
                if (ga == null || ga.getSamples() == null || ga.getSamples().length == 0) {
                    throw new Exception("engine made no audio (front end missing)");
                }
            } catch (Throwable te) {
                try { built.release(); } catch (Throwable t2) { }
                throw new Exception("selftest: " + te.getMessage());
            }
            if (at != epoch) {
                /* Released while this load was running: do not publish it, free what it built. */
                try { built.release(); } catch (Throwable ignored) { }
                throw new Exception("released while loading");
            }
            tts = built;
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

    /* Supertonic: seven files, one of which carries all ten voices. The sid picks the voice, so
       switching voices costs nothing and never reloads the model. */
    private OfflineTts buildSupertonic() throws Exception {
        /* Length is not identity. The first init in this process hashes the whole package; after that
           the marker and the sizes carry it, so reopening the screen does not re-read 141.9 MB. */
        if (!pkgVerified) {
            for (int i = 0; i < ST_FILES.length; i++) {
                if (!matches(new File(dir, ST_DIR + "/" + ST_FILES[i]), ST_SIZES[i], ST_SHA256[i])) {
                    throw new Exception("voice file does not match its pin: " + ST_FILES[i]);
                }
            }
            pkgVerified = true;
        }
        OfflineTtsSupertonicModelConfig s = OfflineTtsSupertonicModelConfig.builder()
            .setDurationPredictor(new File(dir, ST_DIR + "/" + ST_FILES[0]).getAbsolutePath())
            .setTextEncoder(new File(dir, ST_DIR + "/" + ST_FILES[1]).getAbsolutePath())
            .setVectorEstimator(new File(dir, ST_DIR + "/" + ST_FILES[2]).getAbsolutePath())
            .setVocoder(new File(dir, ST_DIR + "/" + ST_FILES[3]).getAbsolutePath())
            .setTtsJson(new File(dir, ST_DIR + "/" + ST_FILES[4]).getAbsolutePath())
            .setUnicodeIndexer(new File(dir, ST_DIR + "/" + ST_FILES[5]).getAbsolutePath())
            .setVoiceStyle(new File(dir, ST_DIR + "/" + ST_FILES[6]).getAbsolutePath())
            .build();
        OfflineTtsModelConfig m = OfflineTtsModelConfig.builder()
            .setSupertonic(s).setNumThreads(threads).setDebug(false).setProvider("cpu").build();
        return new OfflineTts(OfflineTtsConfig.builder().setModel(m).build());
    }

    /* Piper: the legacy voice. It still builds and loads, but sherpa-onnx 2.0.x no longer has the
       espeak front end that turns Arabic text into its phonemes, so the selftest below refuses it with
       "engine made no audio". That is the honest outcome, and it is why the UI does not offer it. */
    private OfflineTts buildPiper() throws Exception {
        if (!matches(new File(dir, MODEL), MODEL_SIZE, MODEL_SHA256)) { throw new Exception("model sha256 mismatch"); }
        if (!matches(new File(dir, TOKENS), TOKENS_SIZE, TOKENS_SHA256)) { throw new Exception("tokens sha256 mismatch"); }
        OfflineTtsVitsModelConfig k = OfflineTtsVitsModelConfig.builder()
            .setModel(new File(dir, MODEL).getAbsolutePath())
            .setTokens(new File(dir, "tokens.txt").getAbsolutePath())
            .setDataDir(new File(dir, "espeak-ng-data").getAbsolutePath())
            .build();
        OfflineTtsModelConfig m = OfflineTtsModelConfig.builder()
            .setVits(k).setNumThreads(threads).setDebug(false).setProvider("cpu").build();
        return new OfflineTts(OfflineTtsConfig.builder().setModel(m).build());
    }

    @JavascriptInterface public void speak(final String text, final float speed) {
        if (!ready || tts == null) { err = "speak: not ready"; return; }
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
                        Thread t = new Thread(r, "tts-synth");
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
                        GeneratedAudio a = gen(tts, s, 1.0f);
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

    private GeneratedAudio gen(String text, float speed) { return gen(tts, text, speed); }

    /* The voice is the sid: Supertonic carries all ten styles in voice.bin, so this never reloads. */
    private GeneratedAudio gen(OfflineTts e, String text, float speed) {
        return e.generate(text, voice, speed);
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
        } }, "tts-producer");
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

    /* Deletes the files of the engine in use and leaves the other engine's files alone, so a user who
       deletes the big package does not also lose a voice they kept. */
    @JavascriptInterface public void deleteFiles() {
        release();
        if (piper()) {
            delTree(new File(dir, ESP_DIR));
            new File(dir, MODEL).delete();
            new File(dir, TOKENS).delete();
        } else {
            delTree(new File(dir, ST_DIR));
            new File(dir, ST_PKG).delete();
            pkgVerified = false;
        }
        msg = "deleted";
        dlDone = 0;
    }

    private static void delTree(File f) {
        File[] k = f.listFiles();
        if (k != null) { for (File x : k) { delTree(x); } }
        f.delete();
    }
}
