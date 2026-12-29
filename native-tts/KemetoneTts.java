package com.builder.htmlapp;

import android.app.Activity;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.PowerManager;
import android.webkit.JavascriptInterface;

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
    private volatile KemetonePost.Settings settings = new KemetonePost.Settings();
    /**
     * The sentence the self-test speaks: long enough (about ٢٢ كلمة) that a cut at the end shows up
     * as a number, and plain enough that nothing in it depends on the phone's state.
     */
    static final String AUDIO_TEST_SENTENCE = "النهاردة الصبح صحيت بدري وشربت شاي، وبعدين نزلت الشارع أجيب فطار، ورجعت البيت وقعدت أقرا شوية، ولحد دلوقتي أنا مبسوط، والحمد لله.";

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
            o.put("g2p", g2p == null ? "" : g2p.stats());
        } catch (Exception ignored) { }
        return o.toString();
    }

    /** Download if needed, then load. Safe to call repeatedly. */
    @JavascriptInterface public void prepare() {
        synchronized (lock) {
            if (busy || ready) { return; }
            busy = true;
        }
        new Thread(new Runnable() {
            public void run() {
                try {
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
                    engine = new KemetoneEngine(dir, vocab, voice);
                    ensureArzData();
                    g2p = buildG2P();
                    stage = "selftest";
                    float[] probe = engine.speak(g2p, "أهلا بيك");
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
        if (!ready || text == null || text.trim().isEmpty()) { return; }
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
                    /* ONNX sessions are shared native resources: never run two inferences beside each other. */
                    synchronized (engine) {
                        if (!isCurrent(token)) { return; }
                        audio = engine.speak(g2p, text);
                    }
                    lastSynthMs = (int) (System.currentTimeMillis() - t0);
                    if (!isCurrent(token)) { return; }
                    audio = KemetonePost.process(audio, KemetoneVoice.SAMPLE_RATE, settings);
                    lastAudioMs = (int) (audio.length * 1000L / KemetoneVoice.SAMPLE_RATE);
                    play(audio, token);
                } catch (Throwable t) {
                    if (isCurrent(token)) {
                        err = String.valueOf(t.getMessage() == null ? t : t.getMessage());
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
        done();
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
                    /* Existing diagnostics proof button (empty text) also creates the five comparison pairs. */
                    if (text == null || text.trim().isEmpty()) { proveFiveEgyptian(); }
                } catch (Throwable t) {
                    String msg = String.valueOf(t.getMessage() == null ? t : t.getMessage()).replace('"', '\'');
                    proofDone("{\"ok\":false,\"error\":\"" + msg + "\"}");
                }
            }
        }, "kemetone-proof").start();
    }

    /**
     * Generate five before/after WAV pairs on the phone. "Before" uses the same Egyptian phonemiser
     * and sentence boundaries but no new tashkeel; "after" uses the reviewed Cairene lexicon.
     * Each row measures synthesis time separately from playback time.
     */
    @JavascriptInterface public void proveFiveEgyptian() {
        if (!ready) {
            comparisonDone(new JSONObject().put("ok", false).put("error", "الموديل مش جاهز").put("rows", 0).toString());
            return;
        }
        new Thread(new Runnable() {
            public void run() {
                String[] sentences = {
                    "إزيك يا نوفا، عاملة إيه النهارده؟",
                    "افتحيلي التطبيق ده، واستني لحد ما يشتغل.",
                    "أنا رايح أجيب شوية حاجات من السوق وراجع بسرعة.",
                    "الجو حر شوية، فخلينا نشغل المروحة ونقفل الشباك.",
                    "لو سمحتي فكّريني بكرة الساعة تسعة الصبح عندي مشوار مهم."
                };
                try {
                    File folder = proofDir();
                    if (!folder.mkdirs() && !folder.isDirectory()) {
                        throw new IllegalStateException("مش قادر أجهز مجلد عينات الصوت");
                    }
                    String prefix = "nova-tashkeel-" + System.currentTimeMillis();
                    StringBuilder csv = new StringBuilder(
                            "sentence,before_generation_ms,after_generation_ms,before_audio_ms,after_audio_ms,before_file,after_file\n");
                    synchronized (engine) {
                        for (int i = 0; i < sentences.length; i++) {
                            long beforeStart = System.nanoTime();
                            float[] before = engine.speakWithoutDiacritics(g2p, sentences[i]);
                            long beforeMs = (System.nanoTime() - beforeStart) / 1000000L;
                            long afterStart = System.nanoTime();
                            float[] after = engine.speak(g2p, sentences[i]);
                            long afterMs = (System.nanoTime() - afterStart) / 1000000L;
                            /* Listen to the same post-filtered signal as normal Nova playback. */
                            before = KemetonePost.process(before, KemetoneVoice.SAMPLE_RATE, settings);
                            after = KemetonePost.process(after, KemetoneVoice.SAMPLE_RATE, settings);

                            File beforeFile = new File(folder, prefix + "-sentence-" + (i + 1) + "-before.wav");
                            File afterFile = new File(folder, prefix + "-sentence-" + (i + 1) + "-after.wav");
                            writeProofFile(beforeFile, before);
                            writeProofFile(afterFile, after);
                            long beforeAudioMs = before.length * 1000L / KemetoneVoice.SAMPLE_RATE;
                            long afterAudioMs = after.length * 1000L / KemetoneVoice.SAMPLE_RATE;
                            csv.append(i + 1).append(',').append(beforeMs).append(',').append(afterMs)
                                    .append(',').append(beforeAudioMs).append(',').append(afterAudioMs)
                                    .append(',').append(beforeFile.getName()).append(',')
                                    .append(afterFile.getName()).append('\n');
                        }
                    }
                    File report = new File(folder, prefix + "-timings.csv");
                    try (java.io.FileOutputStream out = new java.io.FileOutputStream(report)) {
                        out.write(csv.toString().getBytes("UTF-8"));
                    }
                    comparisonDone(new JSONObject().put("ok", true).put("rows", 5)
                            .put("directory", folder.getAbsolutePath()).put("csv", report.getAbsolutePath()).toString());