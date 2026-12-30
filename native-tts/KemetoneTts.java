package com.builder.htmlapp;

import android.app.Activity;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.PowerManager;
import android.webkit.JavascriptInterface;

import com.builder.htmlapp.speech.GeminiVoice;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * The Egyptian (KemeTone) voice as the page sees it: {@code NativeKemetone}.
 *
 * <p>It is a second engine, not a replacement: {@link NativeTts} keeps the Jordanian voice and stays
 * the fallback. Nothing here runs on the UI thread; every method returns immediately and the page
 * polls {@link #status()} or reads the last error.
 *
 * <p>Order of work on {@link #prepare()}: download (resumable, SHA-256 pinned) → load the three
 * ONNX graphs → build the Egyptian front-end from the assets → self-test. Only after a real
 * synthesis produces samples does {@code ready} turn true.
 */
public class KemetoneTts {

    /* Pinned bytes: sizes and hashes are the ones the published build serves. A substituted file
       fails the check and the voice stays off instead of speaking in a voice nobody verified. */
    private static final String BASE = "https://huggingface.co/ramy-ai-voice-7k3q/kemetone-onnx/resolve/main/";
    private static final KemetoneDownload.Item[] ITEMS = {
            new KemetoneDownload.Item("encoder_qdq.onnx", 61873845L,
                    "8bd6ae468641b974210e969914b8c029f1c96cfe2b2e33ef0540d516c6faf0e7"),
            new KemetoneDownload.Item("dec_head_q.onnx", 33774356L,
                    "459d8addb0ca71c12a2265904b303a12c9f41dd2f66cc50e5935822d8ae5934a"),
            new KemetoneDownload.Item("dec_gen_q.onnx", 29169973L,
                    "fd0cada3716a34db9d976fc02bb4d1dd752d392a35d2dc6a346cc16d991a54a2"),
            new KemetoneDownload.Item("voice.npy", 522368L,
                    "36e3c1e7a44ae301115b57d4871bac9e61cf9fb15cc79aab87d631b9805f98c4"),
    };

    private final Activity act;
    private final android.webkit.WebView web;
    private final File dir;
    private final Object lock = new Object();
    private final java.util.concurrent.atomic.AtomicLong speechGeneration = new java.util.concurrent.atomic.AtomicLong(0L);

    private volatile boolean busy = false;
    private volatile boolean ready = false;
    private volatile String stage = "idle";
    private volatile String err = "";
    private volatile long have = 0;
    private volatile long total = 0;
    private volatile AudioTrack track = null;
    private volatile boolean stopWanted = false;
    private KemetoneEngine engine = null;
    private KemetoneG2P g2p = null;
    private int lastSynthMs = -1;
    private int lastAudioMs = -1;
    /* أي صوت قال آخر جملة فعلًا، وزمن أول صوت من لحظة الطلب: أرقام آخر تشغيل، مش تقديرات. */
    private volatile String voicePath = "";
    private volatile int firstAudioMs = -1;
    private volatile String geminiError = "";
    /** بعد فشل، بنسيب الشبكة في حالها شوية بدل ما كل جملة تستنى مهلة الاتصال. */
    private volatile long geminiBlockedUntil = 0L;
    private static final int GEMINI_CONNECT_MS = 4000;
    private static final int GEMINI_READ_MS = 20000;
    private static final long GEMINI_BLOCK_MS = 60000L;
    private volatile KemetonePost.Settings settings = new KemetonePost.Settings();
    /* ما قاسه آخر تشغيل فعلي: أرقام شاشة «صوت KemeTone» بتتعرض من هنا، مش تقديرات. */
    private volatile int selfTestSamples = -1;
    private volatile boolean sampleGenerated = false;
    private volatile long playWritten = -1;
    private volatile long playPlayed = -1;
    private volatile boolean playOk = false;
    private volatile String playError = "";
    /**
     * The sentence the self-test speaks: long enough (about ٢٢ كلمة) that a cut at the end shows up
     * as a number, and plain enough that nothing in it depends on the phone's state.
     */
    static final String AUDIO_TEST_SENTENCE = "النهاردة الصبح صحيت بدري وشربت شاي، وبعدين نزلت الشارع أجيب فطار، ورجعت البيت وقعدت أقرا شوية، ولحد دلوقتي أنا مبسوط، والحمد لله.";

    /** The sentence the «جرّب» button speaks: short, Egyptian, and over in a couple of seconds. */
    static final String SHORT_TEST_SENTENCE = "أهلا يا فتحي، أنا نوفا، الصوت المصري شغال.";

    /** The sentence the phone proves the voice with: Egyptian, with ج and ق, and a number. */
    static final String PROOF_SENTENCE = "إزيك يا فتحي، أنا نوفا. النهاردة الجو حلو، والساعة 3 ونص، هساعدك في يومك.";

    public KemetoneTts(Activity act, android.webkit.WebView web) {
        this.act = act;
        this.web = web;
        this.dir = new File(act.getFilesDir(), "tts/kemetone");
        for (KemetoneDownload.Item it : ITEMS) { total += it.size; }
        /* The tone the page chose last time; the defaults stand when nothing was saved. */
        try {
            String saved = act.getSharedPreferences("nova", Context.MODE_PRIVATE)
                    .getString("kemetoneSettings", "");
            if (saved != null && saved.length() > 1) { settings = KemetonePost.Settings.fromJson(saved); }
        } catch (Throwable ignored) { }
    }

    /** Where the model lives, for the diagnostics report. */
    public File dir() {
        return dir;
    }

    @JavascriptInterface public String status() {
        JSONObject o = new JSONObject();
        try {
            o.put("ready", ready);
            o.put("busy", busy);
            o.put("stage", stage);
            o.put("error", err);
            o.put("have", have);
            o.put("total", total);
            o.put("lastSynthMs", lastSynthMs);
            o.put("lastAudioMs", lastAudioMs);
            o.put("voicePath", voicePath);
            o.put("firstAudioMs", firstAudioMs);
            o.put("geminiError", geminiError);
            o.put("geminiBlocked", System.currentTimeMillis() < geminiBlockedUntil);
            o.put("g2p", g2p == null ? "" : g2p.stats());
            /* شاشة «صوت KemeTone» بتقرا من هنا: كل ملف بحجمه المتوقع والموجود، والـONNX اتفتح
               ولا لأ، والنطق المصري، والاختبار الذاتي، والصوت شغّل للآخر ولا اتقطع. كل رقم من
               القرص أو من آخر تشغيل حقيقي — مفيش تقدير ولا «تمام» من غير قياس. */
            o.put("dir", dir.getAbsolutePath());
            o.put("totalBytes", total);
            o.put("downloaded", downloadedBytes());
            JSONArray files = new JSONArray();
            for (KemetoneDownload.Item it : ITEMS) {
                File f = new File(dir, it.name);
                File part = new File(dir, it.name + ".part");
                JSONObject one = new JSONObject();
                one.put("name", it.name);
                one.put("expected", it.size);
                one.put("present", f.isFile() ? f.length() : (part.isFile() ? part.length() : 0L));
                one.put("ok", f.isFile() && f.length() == it.size);
                files.put(one);
            }
            o.put("files", files);
            o.put("onnx", engine != null);
            JSONObject arz = new JSONObject();
            try {
                boolean ok = ArzPhon.available();
                arz.put("available", ok);
                arz.put("why", ok ? "" : String.valueOf(ArzPhon.why()));
            } catch (Throwable t) {
                arz.put("available", false);
                arz.put("why", String.valueOf(t.getMessage() == null ? t : t.getMessage()));
            }
            o.put("arzPhon", arz);
            JSONObject self = new JSONObject();
            self.put("ok", selfTestSamples >= 4000);
            self.put("samples", selfTestSamples);
            o.put("selfTest", self);
            o.put("sampleGenerated", sampleGenerated);
            JSONObject track = new JSONObject();
            track.put("written", playWritten);
            track.put("played", playPlayed);
            track.put("ok", playOk);
            track.put("error", playError);
            o.put("audioTrack", track);
        } catch (Exception ignored) { }
        return o.toString();
    }

    /** Bytes on disk for the pinned files, including a half-finished .part, for the progress line. */
    private long downloadedBytes() {
        long sum = 0;
        for (KemetoneDownload.Item it : ITEMS) {
            File f = new File(dir, it.name);
            if (f.isFile()) { sum += f.length(); continue; }
            File part = new File(dir, it.name + ".part");
            if (part.isFile()) { sum += part.length(); }
        }
        return sum;
    }

    /** A JSON string body: quotes and backslashes escaped, so one error message cannot break the JSON. */
    private static String esc(String text) {
        if (text == null) { return ""; }
        return text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", " ");
    }

    /** Download if needed, then load. Safe to call repeatedly. */
    @JavascriptInterface public void prepare() {
        synchronized (lock) {
            if (busy || ready) { return; }
            busy = true;
            stage = "starting";
            err = "";
        }
        new Thread(new Runnable() {
            public void run() {
                try {
                    selfTestSamples = -1;
                    sampleGenerated = false;
                    playWritten = -1;
                    playPlayed = -1;
                    playOk = false;
                    playError = "";
                    stage = "download";
                    KemetoneDownload dl = new KemetoneDownload(dir, BASE, ITEMS,
                            new KemetoneDownload.Progress() {
                                public void onProgress(String name, long done, long tot) {
                                    have = done;
                                    total = tot;
                                }
                            });
                    if (!dl.ready()) { dl.fetch(); }
                    stage = "load";
                    Map<String, Integer> vocab = KemetoneVoice.vocabFromConfig(readAsset("kemetone/config.json"));
                    float[][] voice = KemetoneVoice.parseNpy(readFile(new File(dir, "voice.npy")));
                    if (voice == null) { throw new Exception("voice.npy did not parse"); }
                    engine = new KemetoneEngine(dir, new File(act.getCacheDir(), "kemetone-ort"), vocab, voice);
                    ensureArzData();
                    g2p = buildG2P();
                    stage = "selftest";
                    float[] probe = engine.speak(g2p, "أهلا بيك");
                    selfTestSamples = probe.length;
                    sampleGenerated = probe.length > 0;
                    if (probe.length < 4000) { throw new Exception("self-test produced " + probe.length + " samples"); }
                    ready = true;
                    stage = "ready";
                    err = "";
                } catch (Throwable t) {
                    err = String.valueOf(t.getMessage() == null ? t : t.getMessage());
                    stage = "failed";
                    ready = false;
                } finally {
                    busy = false;
                }
            }
        }, "kemetone-prepare").start();
    }

    /** Speak text in the Egyptian voice. Returns immediately; the page polls status(). */
    @JavascriptInterface public void speak(final String text) {
        if (text == null || text.trim().isEmpty()) { return; }
        /* الصوت بقى سحابي أولًا: لو المفتاح موجود والشبكة شغالة، الجملة تتكلم من غير ما الموديل
           المحلي يكون منزّل. ولو مفيش واحدة من الاتنين، مفيش كلام ومنقول ليه. */
        if (!ready && !geminiUsable()) { return; }
        final long token = speechGeneration.incrementAndGet();
        stopWanted = false;
        AudioTrack previous = track;
        if (previous != null) {
            try { previous.pause(); previous.flush(); } catch (Throwable ignored) { }
        }
        new Thread(new Runnable() {
            public void run() {
                PowerManager.WakeLock wl = null;
                try {
                    PowerManager pm = (PowerManager) act.getSystemService(Context.POWER_SERVICE);
                    wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nova:kemetone");
                    wl.acquire(120000);
                    long t0 = System.currentTimeMillis();
                    float[] audio;
                    /* Gemini TTS الأول، لأنه الصوت اللي فتحي اختاره. أي فشل — مفيش مفتاح، مفيش شبكة،
                       خطأ HTTP، رد فاضي — بينزل على KemeTone المحلي في نفس الجملة، من غير ما الكلام يقف. */
                    GeminiVoice.Result g = geminiSpeak(text);
                    if (g != null && g.ok() && isCurrent(token)) {
                        audio = g.floats();
                        voicePath = "gemini";
                        firstAudioMs = (int) (System.currentTimeMillis() - t0);
                        lastSynthMs = firstAudioMs;
                        lastAudioMs = (int) (audio.length * 1000L / KemetoneVoice.SAMPLE_RATE);
                        play(audio, token);
                        return;
                    }
                    if (!ready || engine == null) {
                        voicePath = "none";
                        throw new IllegalStateException("مفيش صوت: Gemini فشل ("
                                + (g == null ? "متخطى" : g.error) + ") وKemeTone مش جاهز");
                    }
                    voicePath = "kemetone";
                    /* ONNX sessions are shared native resources: never run two inferences beside each other. */
                    synchronized (engine) {
                        if (!isCurrent(token)) { return; }
                        audio = engine.speak(g2p, text);
                    }
                    lastSynthMs = (int) (System.currentTimeMillis() - t0);
                    if (!isCurrent(token)) { return; }
                    audio = KemetonePost.process(audio, KemetoneVoice.SAMPLE_RATE, settings);
                    lastAudioMs = (int) (audio.length * 1000L / KemetoneVoice.SAMPLE_RATE);
                    firstAudioMs = (int) (System.currentTimeMillis() - t0);
                    play(audio, token);
                } catch (Throwable t) {
                    playError = String.valueOf(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                    if (isCurrent(token)) {
                        err = playError;
                    }
                } finally {
                    if (wl != null && wl.isHeld()) { wl.release(); }
                    if (speechGeneration.get() == token) { done(); }
                }
            }
        }, "kemetone-speak-" + token).start();
    }

    private boolean isCurrent(long token) {
        return speechGeneration.get() == token && !stopWanted;
    }

    @JavascriptInterface public void stop() {
        speechGeneration.incrementAndGet();
        stopWanted = true;
        AudioTrack at = track;
        if (at != null) {
            try { at.pause(); at.flush(); } catch (Exception ignored) { }
        }
    }

    /** True when the model is on disk and loaded; the page uses it to pick the voice. */
    @JavascriptInterface public boolean isReady() {
        return ready;
    }

    /**
     * Synthesize the proof sentence, write it as a WAV the user can keep, read the file back from
     * disk, check its header, and report numbers measured from the file. No upload and no sharing:
     * the file stays in the app's own external folder until the user deletes it.
     */
    @JavascriptInterface public void proveVoice(final String text) {
        if (!ready) { proofDone("{\"ok\":false,\"error\":\"الموديل مش متحمّل\"}"); return; }
        final String say = (text == null || text.trim().isEmpty()) ? PROOF_SENTENCE : text;
        new Thread(new Runnable() {
            public void run() {
                try {
                    float[] audio = engine.speak(g2p, say);
                    audio = KemetonePost.process(audio, KemetoneVoice.SAMPLE_RATE, settings);
                    File dir = proofDir();
                    String name = "nova-proof-" + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss",
                            java.util.Locale.US).format(new java.util.Date()) + ".wav";
                    File f = new File(dir, name);
                    byte[] wav = KemetoneProof.wav(audio, KemetoneVoice.SAMPLE_RATE);
                    java.io.FileOutputStream o = new java.io.FileOutputStream(f);
                    try { o.write(wav); } finally { o.close(); }
                    /* Read the file back: the numbers must describe what is on disk, not what was in
                       memory when the write was attempted. */
                    byte[] back = readAll(f);
                    KemetoneProof.Wav w = KemetoneProof.read(back);
                    if (!w.ok()) {
                        proofDone("{\"ok\":false,\"error\":\"" + w.error + "\",\"path\":\"" + f.getAbsolutePath() + "\"}");
                        return;
                    }
                    String json = KemetoneProof.proofJson(audio, KemetoneVoice.SAMPLE_RATE, f.getAbsolutePath());
                    json = json.replace("\"ok\":true", "\"ok\":true,\"fileBytes\":" + back.length
                            + ",\"header\":\"" + w.sampleRate + "Hz/" + w.channels + "ch/" + w.bits + "bit\"");
                    proofDone(json);
                } catch (Throwable t) {
                    String msg = String.valueOf(t.getMessage() == null ? t : t.getMessage()).replace('"', '\'');
                    proofDone("{\"ok\":false,\"error\":\"" + msg + "\"}");
                }
            }
        }, "kemetone-proof").start();
    }


    /** The proof files on disk, newest first, with their sizes. */
    @JavascriptInterface public String proofs() {
        File[] fs = proofDir().listFiles();
        StringBuilder b = new StringBuilder("[");
        int n = 0;
        if (fs != null) {
            java.util.Arrays.sort(fs, new java.util.Comparator<File>() {
                public int compare(File a, File b) { return b.getName().compareTo(a.getName()); }
            });
            for (File f : fs) {
                if (!f.getName().endsWith(".wav")) { continue; }
                if (n++ > 0) { b.append(','); }
                b.append("{\"name\":\"").append(f.getName()).append("\",\"bytes\":").append(f.length())
                        .append(",\"path\":\"").append(f.getAbsolutePath()).append("\"}");
            }
        }
        return b.append(']').toString();
    }

    /** Delete every proof file. Returns how many were removed. */
    @JavascriptInterface public int deleteProofs() {
        File[] fs = proofDir().listFiles();
        int n = 0;
        if (fs != null) {
            for (File f : fs) {
                if (f.getName().endsWith(".wav") && f.delete()) { n++; }
            }
        }
        return n;
    }

    private File proofDir() {
        File base = act.getExternalFilesDir(android.os.Environment.DIRECTORY_MUSIC);
        File dir = new File(base == null ? new File(act.getFilesDir(), "proofs") : base, "nova-voice-proof");
        if (!dir.exists()) { dir.mkdirs(); }
        return dir;
    }

    private static byte[] readAll(File f) throws java.io.IOException {
        java.io.FileInputStream in = new java.io.FileInputStream(f);
        try {
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int r;
            while ((r = in.read(buf)) > 0) { o.write(buf, 0, r); }
            return o.toByteArray();
        } finally { in.close(); }
    }

    private void proofDone(final String json) {
        if (web == null) { return; }
        final String safe = json.replace("\\", "\\\\").replace("'", "\\'");
        try {
            act.runOnUiThread(new Runnable() {
                public void run() {
                    try { web.evaluateJavascript("window.__onKemetoneProof&&window.__onKemetoneProof('" + safe + "')", null); }
                    catch (Throwable ignored) { }
                }
            });
        } catch (Throwable ignored) { }
    }

    /**
     * Measure the voice instead of asking the person whether it sounded right.
     *
     * Speaks one known sentence on its own AudioTrack, counts the frames it wrote and the frames the
     * track says it played before it was stopped, and reports the difference. The normal speaking
     * path is not touched: this uses a separate track, a separate thread, and it is only reached from
     * the diagnostics button.
     *
     * The result goes to the page as `window.__onAudioProbe(json)` and to the log as one Arabic line.
     */
    @JavascriptInterface public void audioSelfTest() {
        if (!ready) { probeDone("{\"ok\":false,\"line\":\"الصوت مش جاهز، نزّل الموديل الأول\"}"); return; }
        new Thread(new Runnable() {
            public void run() {
                try {
                    float[] audio = engine.speak(g2p, AUDIO_TEST_SENTENCE);
                    audio = KemetonePost.process(audio, KemetoneVoice.SAMPLE_RATE, settings);
                    int rate = KemetoneVoice.SAMPLE_RATE;
                    long written = audio.length;
                    long played = measure(audio, rate);
                    String json = com.builder.htmlapp.audio.AudioProbeMath.json(written, played, rate);
                    android.util.Log.i("NOVA_AUDIO", com.builder.htmlapp.audio.AudioProbeMath.line(written, played, rate));
                    probeDone(withAudioLine(json));
                } catch (Throwable t) {
                    String why = String.valueOf(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                    probeDone(withAudioLine("{\"ok\":false,\"line\":\"الفحص فشل: " + why.replace("\"", "") + "\"}"));
                }
            }
        }, "kemetone-audio-probe").start();
    }

    /* ===== حالة الصوت الحقيقية =====
       رأس التشغيل بيمشي حتى لو الصوت مكتوم أو الفوليوم صفر أو رايح سماعة الأذن، فالقياس لوحده ممكن
       يقول «نجح» وفتحي مش سامع. الهيلبرز دي بتفتح طريق الصوت فعلًا وترجّع الوضع زي ما كان. */

    private AudioManager audibleAm;
    private boolean audibleMutedBefore;
    private int audibleModeBefore = -1;
    private Object audibleFocus;

    private AudioManager soundManager() {
        try { return (AudioManager) act.getSystemService(Context.AUDIO_SERVICE); } catch (Throwable t) { return null; }
    }

    private void makeAudible() {
        try {
            AudioManager m = soundManager();
            if (m == null) { return; }
            audibleAm = m;
            try { audibleMutedBefore = m.isStreamMute(AudioManager.STREAM_MUSIC); } catch (Throwable ignored) { }
            if (audibleMutedBefore) {
                try { m.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0); } catch (Throwable ignored) { }
            }
            if (m.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) {
                throw new IllegalStateException("صوت الميديا على الموبايل على مستوى ٠ — ارفعه وجرّب تاني");
            }
            int mode = m.getMode();
            if (mode != AudioManager.MODE_NORMAL && mode != AudioManager.MODE_IN_CALL) {
                audibleModeBefore = mode;
                try { m.setMode(AudioManager.MODE_NORMAL); } catch (Throwable ignored) { }
            }
            try {
                if (android.os.Build.VERSION.SDK_INT >= 26) {
                    android.media.AudioFocusRequest req = new android.media.AudioFocusRequest.Builder(
                            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                            .setAudioAttributes(new AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_MEDIA)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                    .build())
                            .setWillPauseWhenDucked(false)
                            .build();
                    audibleFocus = req;
                    m.requestAudioFocus(req);
                } else {
                    m.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
                }
            } catch (Throwable ignored) { }
        } catch (IllegalStateException e) {
            endAudible();
            throw e;
        } catch (Throwable ignored) { }
    }

    private void endAudible() {
        try {
            AudioManager m = audibleAm;
            if (m == null) { return; }
            try {
                if (audibleFocus != null) {
                    m.abandonAudioFocusRequest((android.media.AudioFocusRequest) audibleFocus);
                } else if (android.os.Build.VERSION.SDK_INT < 26) {
                    m.abandonAudioFocus(null);
                }
            } catch (Throwable ignored) { }
            audibleFocus = null;
            if (audibleModeBefore >= 0) { try { m.setMode(audibleModeBefore); } catch (Throwable ignored) { } }
            audibleModeBefore = -1;
            if (audibleMutedBefore) {
                try { m.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0); } catch (Throwable ignored) { }
            }
            audibleMutedBefore = false;
        } catch (Throwable ignored) { } finally { audibleAm = null; }
    }

    /** حالة الصوت اللي الشاشة بتعرضها: الوضع، مستوى الميديا، الكتم، ومخارج الصوت. */
    public String audioStateJson() {
        AudioManager m = soundManager();
        int mode = -1, vol = -1, max = -1;
        boolean muted = false, musicActive = false;
        if (m != null) {
            try { mode = m.getMode(); } catch (Throwable ignored) { }
            try { vol = m.getStreamVolume(AudioManager.STREAM_MUSIC); } catch (Throwable ignored) { }
            try { max = m.getStreamMaxVolume(AudioManager.STREAM_MUSIC); } catch (Throwable ignored) { }
            try { muted = m.isStreamMute(AudioManager.STREAM_MUSIC); } catch (Throwable ignored) { }
            try { musicActive = m.isMusicActive(); } catch (Throwable ignored) { }
        }
        StringBuilder out = new StringBuilder("{");
        out.append("\"mode\":").append(mode).append(",\"volumeIndex\":").append(vol)
           .append(",\"volumeMax\":").append(max).append(",\"muted\":").append(muted)
           .append(",\"musicActive\":").append(musicActive).append(",\"outputs\":[");
        boolean first = true;
        try {
            if (m != null && android.os.Build.VERSION.SDK_INT >= 23) {
                android.media.AudioDeviceInfo[] devs = m.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
                if (devs != null) {
                    for (android.media.AudioDeviceInfo d : devs) {
                        if (!first) { out.append(","); }
                        first = false;
                        String name = "";
                        try { name = String.valueOf(d.getProductName()); } catch (Throwable ignored) { }
                        out.append("{\"type\":").append(d.getType()).append(",\"name\":\"").append(esc(name)).append("\"}");
                    }
                }
            }
        } catch (Throwable ignored) { }
        out.append("]}");
        return out.toString();
    }

    /** سطر واحد بالعربي بيتعرض جنب نتيجة الفحص: الوضع والمستوى ومكان الخروج. */
    public String audioLine() {
        AudioManager m = soundManager();
        if (m == null) { return "حالة الصوت: مش قادر أقراها"; }
        int mode = -1, vol = -1, max = -1;
        boolean muted = false;
        try { mode = m.getMode(); } catch (Throwable ignored) { }
        try { vol = m.getStreamVolume(AudioManager.STREAM_MUSIC); } catch (Throwable ignored) { }
        try { max = m.getStreamMaxVolume(AudioManager.STREAM_MUSIC); } catch (Throwable ignored) { }
        try { muted = m.isStreamMute(AudioManager.STREAM_MUSIC); } catch (Throwable ignored) { }
        StringBuilder outs = new StringBuilder();
        try {
            if (android.os.Build.VERSION.SDK_INT >= 23) {
                android.media.AudioDeviceInfo[] devs = m.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
                if (devs != null) {
                    for (android.media.AudioDeviceInfo d : devs) {
                        if (outs.length() > 0) { outs.append(", "); }
                        outs.append(d.getType());
                        String name = "";
                        try { name = String.valueOf(d.getProductName()); } catch (Throwable ignored) { }
                        if (name.length() > 0 && !"null".equals(name)) { outs.append("(").append(name).append(")"); }
                    }
                }
            }
        } catch (Throwable ignored) { }
        return "الوضع: " + mode + " · الميديا: " + vol + "/" + max + (muted ? " (مكتوم)" : "")
                + " · الخروج: " + (outs.length() > 0 ? outs.toString() : "مش معروف");
    }

    /** يضيف سطر الصوت لأي JSON بيروح للشاشة، نجاح أو فشل. */
    private String withAudioLine(String json) {
        int i = json.lastIndexOf('}');
        if (i < 0) { return json; }
        return json.substring(0, i) + ",\"audioLine\":\"" + esc(audioLine()) + "\"" + json.substring(i);
    }

    /**
     * Play [audio] on a fresh track and return how many frames the track says it played before it was
     * stopped. Its own track on purpose: measuring must not change what the normal path does.
     */
    private long measure(float[] audio, int rate) throws Exception {
        /* A sample that is all zeros is silence with the right length: say so instead of reporting
           frames that "played" and leaving the person with no sound and no reason. */
        float peak = 0f;
        for (int i = 0; i < audio.length; i++) {
            float a = Math.abs(audio[i]);
            if (a > peak) { peak = a; }
        }
        if (peak < 1e-4f) {
            throw new IllegalStateException("العيّنة اتولدت بس كلها صفر (أعلى قيمة " + peak + ")");
        }
        /* Nova mutes the music stream while the mic is open (MicQuiet), and this voice plays on
           USAGE_MEDIA, which is that stream. The frames then go in and the head moves with nothing
           coming out of the speaker. A test the person pressed has to speak for real: the mute Nova
           set is lifted for the length of the test and put back exactly as it was afterwards. */
        /* طريق الصوت كله في مكان واحد: الكتم، الفوليوم صفر، وضع المكالمة، والفوكس. */
        makeAudible();
        byte[] pcm = new byte[audio.length * 2];
        for (int i = 0; i < audio.length; i++) {
            int s = (int) Math.max(-32768f, Math.min(32767f, audio[i] * 32767f));
            pcm[i * 2] = (byte) (s & 0xFF);
            pcm[i * 2 + 1] = (byte) ((s >> 8) & 0xFF);
        }
        int min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT);
        AudioTrack at = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build())
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(Math.max(min, 64 * 1024))
                .build();
        try {
            at.play();
            /* AudioTrack مالوش getPlaybackState() — الثوابت PLAYSTATE_* موجودة بس مفيش getter ليها
               (مرجع أندرويد: getState/getPlaybackHeadPosition بس). السطر القديم كان بيكسر الكومبايل
               في :app:compileDebugJavaWithJavac. الفحص الحقيقي إن التراك مهيّأ، والانتظار بعد كده
               (PlaybackDrain) هو اللي بيثبت إن الصوت مشي فعلًا. */
            if (at.getState() != AudioTrack.STATE_INITIALIZED) {
                throw new IllegalStateException("AudioTrack مش مهيّأ للتشغيل: state=" + at.getState());
            }
            int off = 0;
            while (off < pcm.length) {
                int w = at.write(pcm, off, Math.min(pcm.length - off, 8192), AudioTrack.WRITE_BLOCKING);
                if (w <= 0) { break; }
                off += w;
            }
            final long written = off / 2;
            final long headBefore = at.getPlaybackHeadPosition() & 0xFFFFFFFFL;
            /* نفس الانتظار المشترك: الرأس لازم يوصل للمكتوب قبل stop()، وإلا الرقم بيبقى غلط. */
            final long played = PlaybackDrain.wait(written, rate,
                    new PlaybackDrain.Head() {
                        public long playedFrames() { return at.getPlaybackHeadPosition() & 0xFFFFFFFFL; }
                    },
                    new PlaybackDrain.Waiter() {
                        public void sleepMs(long ms) {
                            try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                        }
                    },
                    new PlaybackDrain.Alive() {
                        public boolean alive() { return true; }
                    },
                    2000);
            /* الانتظار مش دليل: PlaybackDrain بترجع اللي اتحسب ومش بترمي. لو الرأس مازادش عن اللي
               كان قبل الكتابة، يبقى الصوت مامشيش على التراك — ولازم يبان فشل مش «تم». */
            if (played <= headBefore) {
                throw new IllegalStateException("الصوت ما اشتغلش على التراك: الرأس وقف عند " + played
                        + " من " + written + " فريم");
            }
            return played;
        } finally {
            try { at.stop(); } catch (Exception ignored) { }
            at.release();
            endAudible();
        }
    }

    private void probeDone(final String json) {
        if (web == null) { return; }
        final String safe = json.replace("\\", "\\\\").replace("'", "\\'");
        try {
            act.runOnUiThread(new Runnable() {
                public void run() {
                    try { web.evaluateJavascript("window.__onAudioProbe&&window.__onAudioProbe('" + safe + "')", null); }
                    catch (Throwable ignored) { }
                }
            });
        } catch (Throwable ignored) { }
    }

    /**
     * The «جرّب» button: say one short Egyptian sentence, then report what happened, with the error
     * as it came. A missing model is answered with the reason, not with silence.
     */
    @JavascriptInterface public void sayTest() {
        if (!ready) {
            String why = err != null && err.length() > 0 ? err : ("الحالة: " + stage);
            testDone("{\"ok\":false,\"error\":\"" + esc("الموديل مش متحمّل — " + why) + "\"}");
            return;
        }
        new Thread(new Runnable() {
            public void run() {
                try {
                    float[] audio = engine.speak(g2p, SHORT_TEST_SENTENCE);
                    audio = KemetonePost.process(audio, KemetoneVoice.SAMPLE_RATE, settings);
                    int rate = KemetoneVoice.SAMPLE_RATE;
                    long written = audio.length;
                    if (written < 1000) {
                        throw new IllegalStateException("المحرك رجع " + written + " عيّنة بس");
                    }
                    long played = measure(audio, rate);
                    testDone(withAudioLine(com.builder.htmlapp.audio.AudioProbeMath.json(written, played, rate)));
                } catch (Throwable t) {
                    String msg = String.valueOf(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                    testDone(withAudioLine("{\"ok\":false,\"error\":\"" + esc(msg) + "\"}"));
                }
            }
        }, "kemetone-say-test").start();
    }

    private void testDone(final String json) {
        if (web == null) { return; }
        final String safe = json.replace("\\", "\\\\").replace("'", "\\'");
        try {
            act.runOnUiThread(new Runnable() {
                public void run() {
                    try { web.evaluateJavascript("window.__onKemetoneTest&&window.__onKemetoneTest('" + safe + "')", null); }
                    catch (Throwable ignored) { }
                }
            });
        } catch (Throwable ignored) { }
    }

    /** Tone settings the page can change; the defaults are the soft tone. */
    @JavascriptInterface public void setSettings(String json) {
        KemetonePost.Settings s = KemetonePost.Settings.fromJson(json);
        settings = s;
        try {
            act.getSharedPreferences("nova", Context.MODE_PRIVATE).edit()
                    .putString("kemetoneSettings", json == null ? "" : json).apply();
        } catch (Throwable ignored) { }
    }

    /** The settings in force, for the diagnostics panel. */
    @JavascriptInterface public String getSettings() {
        KemetonePost.Settings s = settings;
        return "{\"highPassHz\":" + s.highPassHz + ",\"shelfHz\":" + s.shelfHz
                + ",\"shelfDb\":" + s.shelfDb + ",\"presenceHz\":" + s.presenceHz
                + ",\"presenceDb\":" + s.presenceDb + ",\"compressThreshold\":" + s.compressThreshold
                + ",\"compressRatio\":" + s.compressRatio + ",\"targetPeak\":" + s.targetPeak
                + ",\"speed\":" + s.speed + "}";
    }

    private void done() {
        if (web == null) { return; }
        try {
            act.runOnUiThread(new Runnable() {
                public void run() {
                    try { web.evaluateJavascript("window.__onKemetoneDone&&window.__onKemetoneDone()", null); }
                    catch (Throwable ignored) { }
                }
            });
        } catch (Throwable ignored) { }
    }

    /**
     * The Gemini attempt, with everything that can stop it looked at first: the owner's own key from
     * the same preferences the live mode uses ({@code nova}/{@code geminiKey}, written by the page
     * through {@code agentConfig}), the {@code allowGemini} switch, the network, and a short block
     * after a failure so a dead key does not add a connect timeout to every sentence.
     *
     * <p>Returns null when it was not tried at all. A Result with {@code error} means it was tried and
     * failed; either way the caller carries on with the local model.
     */
    private GeminiVoice.Result geminiSpeak(String text) {
        if (!geminiUsable()) { return null; }
        String key = "", model = "", voice = GeminiVoice.DEFAULT_VOICE;
        boolean allow = true;
        try {
            android.content.SharedPreferences p =
                    act.getSharedPreferences("nova", Context.MODE_PRIVATE);
            allow = p.getBoolean("allowGemini", true);
            key = p.getString("geminiKey", "");
            model = p.getString("geminiModel", "");
            String v = p.getString("geminiVoice", "");
            if (v != null && v.trim().length() > 0) { voice = v.trim(); }
        } catch (Throwable ignored) { }
        if (!allow || key == null || key.trim().length() == 0) { geminiError = "no_key"; return null; }
        GeminiVoice.Result r = GeminiVoice.speak(text, key, voice, model,
                GEMINI_CONNECT_MS, GEMINI_READ_MS);
        if (!r.ok()) {
            geminiError = r.error + (r.httpCode > 0 ? " http=" + r.httpCode : "")
                    + (r.totalMs > 0 ? " in " + r.totalMs + "ms" : "");
            geminiBlockedUntil = System.currentTimeMillis() + GEMINI_BLOCK_MS;
            return r;
        }
        geminiError = "";
        return r;
    }

    /** True when Gemini is worth trying right now: not blocked after a failure, and there is a network. */
    private boolean geminiUsable() {
        if (System.currentTimeMillis() < geminiBlockedUntil) { return false; }
        try {
            android.content.SharedPreferences p =
                    act.getSharedPreferences("nova", Context.MODE_PRIVATE);
            if (!p.getBoolean("allowGemini", true)) { return false; }
            String key = p.getString("geminiKey", "");
            if (key == null || key.trim().length() == 0) { return false; }
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager)
                    act.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) { return true; }
            android.net.Network n = cm.getActiveNetwork();
            if (n == null) { return false; }
            android.net.NetworkCapabilities caps = cm.getNetworkCapabilities(n);
            return caps == null || caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Throwable t) {
            /* Unknown state is not a reason to refuse: the call itself decides, and its failure
               falls back the same way any other failure does. */
            return true;
        }
    }

    private void play(float[] audio, final long token) throws Exception {
        if (audio.length == 0 || !isCurrent(token)) { return; }
        /* نفس طريق الصوت: التشغيل العادي برضه لازم يتأكد إن الفوليوم مش صفر وإن التراك مسموع. */
        makeAudible();
        int rate = KemetoneVoice.SAMPLE_RATE;
        byte[] pcm = new byte[audio.length * 2];
        for (int i = 0; i < audio.length; i++) {
            int sample = (int) Math.max(-32768f, Math.min(32767f, audio[i] * 32767f));
            pcm[i * 2] = (byte) (sample & 0xFF);
            pcm[i * 2 + 1] = (byte) ((sample >> 8) & 0xFF);
        }
        int min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) { throw new IllegalStateException("AudioTrack buffer size error: " + min); }
        AudioTrack at = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build())
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(Math.max(min, 96 * 1024))
                .build();
        if (at.getState() != AudioTrack.STATE_INITIALIZED) {
            at.release();
            throw new IllegalStateException("AudioTrack initialization failed");
        }
        track = at;
        try {
            at.play();
            int offset = 0;
            int zeroWrites = 0;
            while (offset < pcm.length && isCurrent(token)) {
                int count = Math.min(pcm.length - offset, 8192);
                int written = at.write(pcm, offset, count, AudioTrack.WRITE_BLOCKING);
                if (written < 0) {
                    throw new IllegalStateException("AudioTrack.write failed: " + written
                            + " after " + offset + "/" + pcm.length + " bytes");
                }
                if (written == 0) {
                    if (++zeroWrites > 100) {
                        throw new IllegalStateException("AudioTrack buffer stalled after "
                                + offset + "/" + pcm.length + " bytes");
                    }
                    try { Thread.sleep(5); } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("Audio playback interrupted", e);
                    }
                    continue;
                }
                zeroWrites = 0;
                offset += written;
            }
            if (!isCurrent(token)) { return; }
            if (offset != pcm.length) {
                throw new IllegalStateException("AudioTrack accepted only " + offset
                        + " of " + pcm.length + " bytes");
            }

            final AudioTrack drain = at;
            final long framesWritten = offset / 2L;
            long framesPlayed = PlaybackDrain.wait(framesWritten, rate,
                    new PlaybackDrain.Head() {
                        public long playedFrames() { return drain.getPlaybackHeadPosition() & 0xFFFFFFFFL; }
                    },
                    new PlaybackDrain.Waiter() {
                        public void sleepMs(long ms) {
                            try { Thread.sleep(ms); } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                            }
                        }
                    },
                    new PlaybackDrain.Alive() {
                        public boolean alive() { return isCurrent(token); }
                    },
                    2500);
            playWritten = framesWritten;
            playPlayed = framesPlayed;
            playOk = framesPlayed >= framesWritten;
            if (isCurrent(token) && framesPlayed < framesWritten) {
                throw new IllegalStateException("AudioTrack drain timeout: played "
                        + framesPlayed + "/" + framesWritten + " frames");
            }
        } finally {
            try { at.stop(); } catch (Throwable ignored) { }
            at.release();
            if (track == at) { track = null; }
            endAudible();
        }
    }

    /** Unpack the pinned Cairene eSpeak fork data; never silently use upstream MSA data. */
    private void ensureArzData() throws Exception {
        File destination = new File(act.getFilesDir(), "tts/arz/espeak-ng-data");
        if (new File(destination, "arz_dict").isFile()) { return; }
        File root = new File(act.getFilesDir(), "tts");
        File staging = new File(root, "arz-staging");
        deleteTree(staging);
        if (!staging.mkdirs() && !staging.isDirectory()) {
            throw new IllegalStateException("مش قادر أجهز مجلد نطق المصري");
        }
        try (ZipInputStream zip = new ZipInputStream(act.getAssets().open("arz-esp.zip"))) {
            ZipEntry entry;
            byte[] buffer = new byte[65536];
            while ((entry = zip.getNextEntry()) != null) {
                File out = new File(staging, entry.getName());
                String rootPath = staging.getCanonicalPath() + File.separator;
                if (!out.getCanonicalPath().startsWith(rootPath)) {
                    throw new IllegalStateException("مسار غير آمن داخل ملف بيانات النطق");
                }
                if (entry.isDirectory()) { out.mkdirs(); continue; }
                File parent = out.getParentFile();
                if (parent != null) { parent.mkdirs(); }
                try (java.io.FileOutputStream stream = new java.io.FileOutputStream(out)) {
                    int n;
                    while ((n = zip.read(buffer)) > 0) { stream.write(buffer, 0, n); }
                }
            }
        }
        File extracted = new File(staging, "espeak-ng-data");
        if (!new File(extracted, "arz_dict").isFile()) {
            deleteTree(staging);
            throw new IllegalStateException("بيانات النطق المصرية ناقصة: arz_dict مش موجود");
        }
        deleteTree(destination);
        File parent = destination.getParentFile();
        if (parent != null) { parent.mkdirs(); }
        if (!extracted.renameTo(destination)) {
            deleteTree(staging);
            throw new IllegalStateException("فشل تثبيت بيانات النطق المصرية");
        }
        deleteTree(staging);
    }

    private static void deleteTree(File file) {
        if (file == null || !file.exists()) { return; }
        File[] children = file.listFiles();
        if (children != null) { for (File child : children) { deleteTree(child); } }
        file.delete();
    }

    private KemetoneG2P buildG2P() {
        if (!ArzPhon.available()) {
            throw new IllegalStateException("libarzphon غير متاحة: " + ArzPhon.why());
        }
        final String esp = new File(act.getFilesDir(), "tts/arz/espeak-ng-data").getAbsolutePath();
        KemetoneG2P g = new KemetoneG2P(new KemetoneG2P.Phonemizer() {
            public String phonemize(String text) {
                String ipa = ArzPhon.phonemize(text, esp);
                if (ipa == null) { throw new IllegalStateException("Arz eSpeak: " + ArzPhon.why()); }
                return ipa;
            }
        });
        g.addLexicon("ق", readAsset("kemetone/lexicons/ق.tsv"));
        g.addLexicon("ث", readAsset("kemetone/lexicons/ث.tsv"));
        g.addLexicon("ذ", readAsset("kemetone/lexicons/ذ.tsv"));
        g.addLexicon("ظ", readAsset("kemetone/lexicons/ظ.tsv"));
        return g;
    }

    private String readAsset(String path) {
        try (InputStream in = act.getAssets().open(path)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) { out.write(buf, 0, n); }
            return new String(out.toByteArray(), "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    private static byte[] readFile(File f) throws Exception {
        try (InputStream in = new java.io.FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) { out.write(buf, 0, n); }
            return out.toByteArray();
        }
    }
}
