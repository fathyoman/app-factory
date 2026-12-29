package com.builder.htmlapp;

import android.app.Activity;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.webkit.WebView;

import com.builder.htmlapp.engine.tts.EspeakPhonemizer;
import com.builder.htmlapp.engine.tts.TinyVocaEngine;
import com.builder.htmlapp.engine.tts.TtsDownload;
import com.builder.htmlapp.engine.tts.TtsInstall;
import com.builder.htmlapp.engine.tts.TtsPins;
import com.builder.htmlapp.tts.TinyVocaOrt;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * The Egyptian voice on the phone, from the app's own code: the fork phonemises, ArzPost writes the
 * Cairene surface, the graph makes the samples, AudioTrack plays them.
 *
 * <p>Everything it needs is either in the APK (libarzphon.so, arz-esp.zip) or is the two files the
 * download fetches (the onnx and config.json). The data zip is unpacked once, into the app's private
 * files dir, next to the model.
 *
 * <p>Nothing here reports success it did not have: {@link #status()} says what is missing and
 * {@link #report()} keeps the last failure in words, because a voice that quietly falls back to
 * another dialect is the failure this whole path exists to end.
 */
public final class NativeArz {

    private static final String DATA_ZIP = "arz-esp.zip";
    private static final String DATA_DIR = "tts/arz/espeak-ng-data";

    private final android.content.Context act;
    private final WebView web;

    private volatile TinyVocaEngine engine = null;
    private volatile TinyVocaOrt ort = null;
    private volatile AudioTrack track = null;
    private volatile boolean stopWanted = false;
    private volatile String lastError = "";
    private volatile String lastInfo = "";
    private volatile Runnable serviceDone = null;
    private volatile boolean unpacking = false;
    /** One download at a time: a second tap used to start a second writer on the same .part file. */
    private final com.builder.htmlapp.engine.JobGate downloadGate = new com.builder.htmlapp.engine.JobGate("arz-download");
    /** One speak at a time, newest wins: two tracks used to write over each other and stop() lost the older one. */
    private final com.builder.htmlapp.engine.JobGate speakGate = new com.builder.htmlapp.engine.JobGate("arz-speak");

    public NativeArz(Activity a, WebView w) {
        this((android.content.Context) a, w);
    }

    /* ٢٤ ديسمبر: «شوف معايا» خدمة، ماعندهاش Activity ولا WebView. المارّة دي بتاخد Context
       عشان الخدمة تنطق بالصوت المصري اللي فتحي اختاره (tiny-voca)، مش Piper. */
    public NativeArz(android.content.Context c, WebView w) {
        this.act = c;
        this.web = w;
    }

    private static volatile NativeArz shared = null;

    public static NativeArz forService(android.content.Context c) {
        NativeArz t = shared;
        if (t == null) {
            synchronized (NativeArz.class) {
                t = shared;
                if (t == null) { t = new NativeArz(c.getApplicationContext(), null); shared = t; }
            }
        }
        return t;
    }

    /** جاهز ينطق بالمصري دلوقتي؟ (الموديل والبيانات موجودين والمحرك اتحمّل) */
    public boolean isReady() {
        try {
            TtsPins.TtsModel m = TtsPins.INSTANCE.current();
            return dataReady() && TtsInstall.INSTANCE.installed(baseDir(), m) && engine != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * نقطة الدخول الساكنة للخدمة. بترجّع false لو المصري مش جاهز — والخدمة ساعتها
     * بتقول الحقيقة وترجع لصوت تاني، مش بتدّعي إنها بتتكلم مصري.
     */
    public static boolean speakText(android.content.Context c, String text) {
        if (c == null || text == null || text.trim().isEmpty()) { return false; }
        NativeArz t = forService(c);
        if (!t.isReady()) { return false; }
        t.speak(text, "");
        return true;
    }

    /** Service entry with a completion callback after the AudioTrack has drained. */
    public static boolean speakText(android.content.Context c, String text, Runnable onDone) {
        if (c == null || text == null || text.trim().isEmpty()) { return false; }
        NativeArz t = forService(c);
        if (!t.isReady()) { return false; }
        t.serviceDone = onDone;
        t.speak(text, "");
        return true;
    }

    private File baseDir() { return act.getFilesDir(); }

    private File dataDir() { return new File(act.getFilesDir(), DATA_DIR); }

    private boolean dataReady() { return new File(dataDir(), "arz_dict").isFile(); }

    /** Unpacks the data asset once. Returns "" on success, or why it could not. */
    private String unpackData() {
        if (dataReady()) { return ""; }
        if (unpacking) { return "بيتفك دلوقتي"; }
        unpacking = true;
        File root = act.getFilesDir();
        File tmp = new File(root, "tts/arz.tmp");
        try {
            deleteTree(tmp);
            tmp.mkdirs();
            try (ZipInputStream zip = new ZipInputStream(act.getAssets().open(DATA_ZIP))) {
                ZipEntry e;
                byte[] buf = new byte[64 * 1024];
                while ((e = zip.getNextEntry()) != null) {
                    File out = new File(tmp, e.getName());
                    if (e.isDirectory()) { out.mkdirs(); continue; }
                    File parent = out.getParentFile();
                    if (parent != null) { parent.mkdirs(); }
                    try (java.io.OutputStream o = new java.io.FileOutputStream(out)) {
                        int n;
                        while ((n = zip.read(buf)) > 0) { o.write(buf, 0, n); }
                    }
                }
            }
            File got = new File(tmp, "espeak-ng-data");
            if (!new File(got, "arz_dict").isFile()) {
                deleteTree(tmp);
                return "الملف المضغوط مطلعش arz_dict";
            }
            File dest = dataDir();
            deleteTree(dest);
            File parent = dest.getParentFile();
            if (parent != null) { parent.mkdirs(); }
            if (!got.renameTo(dest)) {
                deleteTree(tmp);
                return "مش قادر أنقل الداتا لمكانها";
            }
            return "";
        } catch (Throwable t) {
            deleteTree(tmp);
            return String.valueOf(t.getMessage() == null ? t : t.getMessage());
        } finally {
            unpacking = false;
        }
    }

    private static void deleteTree(File f) {
        if (f == null || !f.exists()) { return; }
        File[] kids = f.listFiles();
        if (kids != null) { for (File k : kids) { deleteTree(k); } }
        f.delete();
    }

    private File modelFile() {
        TtsPins.TtsModel m = TtsPins.INSTANCE.current();
        return new File(TtsInstall.INSTANCE.dirFor(baseDir(), m), m.onnx().getName());
    }

    /** Builds the chain once. Throws with a readable reason when a piece is missing. */
    private synchronized TinyVocaEngine engine() throws Exception {
        if (engine != null) { return engine; }
        if (!ArzPhon.available()) { throw new IllegalStateException("libarzphon مش متحمّل: " + ArzPhon.why()); }
        final String dir = dataDir().getAbsolutePath();
        if (!dataReady()) { throw new IllegalStateException("داتا espeak المصري مش موجودة"); }
        TtsPins.TtsModel m = TtsPins.INSTANCE.current();
        if (!TtsInstall.INSTANCE.installed(baseDir(), m)) {
            throw new IllegalStateException("الموديل مش منزّل: " + TtsInstall.INSTANCE.report(baseDir(), m));
        }
        ort = new TinyVocaOrt(modelFile());
        EspeakPhonemizer ph = new EspeakPhonemizer(new EspeakPhonemizer.Native() {
            @Override public String phonemize(String text) {
                return ArzPhon.phonemize(text, dir);
            }
        });
        final TinyVocaOrt o = ort;
        engine = new TinyVocaEngine(m, ph, new TinyVocaEngine.Runner() {
            @Override public float[] run(long[] tokens, long[] stress, long voice, float speed) {
                /* TinyVocaEngine.Runner cannot throw a checked exception; the ORT adapter's is
                   checked in the Maven jar and unchecked on Android. One wrapping, one message. */
                try {
                    return o.run(tokens, stress, voice, speed);
                } catch (Exception e) {
                    throw new IllegalStateException("الـgraph وقف: " + e.getMessage(), e);
                }
            }
        });
        engine.setSpeed(arzSpeed());
        return engine;
    }

    @android.webkit.JavascriptInterface public String status() {
        TtsPins.TtsModel m = TtsPins.INSTANCE.current();
        boolean have = dataReady() && TtsInstall.INSTANCE.installed(baseDir(), m);
        boolean ready = have && engine != null;
        return "{\"speed\":" + arzSpeed() + ",\"shim\":" + ArzPhon.available()
                + ",\"data\":" + dataReady()
                + ",\"unpacking\":" + unpacking
                + ",\"have\":" + have
                + ",\"ready\":" + ready
                + ",\"model\":" + quote(m.getId())
                + ",\"install\":" + quote(TtsInstall.INSTANCE.report(baseDir(), m))
                + ",\"why\":" + quote(ArzPhon.why())
                + ",\"abi\":" + quote(abi())
                + ",\"err\":" + quote(lastError)
                + "}";
    }

    /** The phone's own ABI, so a 32-bit phone can be told the voice cannot work there before it tries. */
    private static String abi() {
        try {
            String[] a = android.os.Build.SUPPORTED_ABIS;
            return a != null && a.length > 0 && a[0] != null ? a[0] : "";
        } catch (Throwable t) { return ""; }
    }

    /** What the last speak did, in words: for the voice report, not for the audio path. */
    @android.webkit.JavascriptInterface public String report() { return lastInfo; }

    @android.webkit.JavascriptInterface public void ensure() {
        new Thread(new Runnable() { public void run() {
            String why = unpackData();
            lastError = why;
            try { engine(); lastError = ""; }
            catch (Throwable t) { lastError = String.valueOf(t.getMessage() == null ? t : t.getMessage()); }
        } }, "arz-ensure").start();
    }

    /** Fetches the two model files. Says what happened; never claims success it does not have. */
    @android.webkit.JavascriptInterface public void download() {
        if (!downloadGate.tryStart()) {
            lastInfo = "فيه تنزيل شغال بالفعل، استنى لما يخلص.";
            return;
        }
        new Thread(new Runnable() { public void run() {
            try {
                TtsPins.TtsModel m = TtsPins.INSTANCE.current();
                /* The opener is the same one the brain uses: https only, the pinned host, redirects
                   followed by hand, and a range request that a mirror answers with the whole file is
                   refused instead of appended. A voice download that dies keeps its .part and the next
                   tap continues from it, which is the only thing that makes 27 MB over a phone
                   connection bearable. */
                TtsDownload.Outcome o = TtsDownload.INSTANCE.runResumable(baseDir(), m,
                        new kotlin.jvm.functions.Function1<String, InputStream>() {
                            @Override public InputStream invoke(String url) {
                                return com.builder.htmlapp.engine.HttpModelOpener.INSTANCE.open(url);
                            }
                        },
                        new kotlin.jvm.functions.Function2<String, Long, InputStream>() {
                            @Override public InputStream invoke(String url, Long from) {
                                return com.builder.htmlapp.engine.HttpModelOpener.INSTANCE.openAt(url, from);
                            }
                        });
                lastError = o.getOk() ? "" : o.getDetail();
                lastInfo = o.getDetail();
            } catch (Throwable t) {
                lastError = String.valueOf(t.getMessage() == null ? t : t.getMessage());
            } finally {
                downloadGate.finish();
            }
        } }, "arz-download").start();
    }

    /** سرعة الصوت المصري: بتتحفظ وتتطبق على المحرك، وبتتنقل في status() للشاشة. */
    @android.webkit.JavascriptInterface public float speed() {
        return arzSpeed();
    }

    @android.webkit.JavascriptInterface public void setSpeed(float value) {
        float v = Math.max(0.6f, Math.min(1.4f, value));
        act.getSharedPreferences("nova_arz", android.content.Context.MODE_PRIVATE)
                .edit().putFloat("speed", v).apply();
        TinyVocaEngine e = engine;
        if (e != null) { e.setSpeed(v); }
    }

    private float arzSpeed() {
        return act.getSharedPreferences("nova_arz", android.content.Context.MODE_PRIVATE)
                .getFloat("speed", TinyVocaEngine.DEFAULT_SPEED);
    }

    @android.webkit.JavascriptInterface public void speak(final String text, final String voice) {
        if (text == null || text.trim().isEmpty()) { return; }
        /* The new call takes over: the older loop sees a token that is no longer current and stops
           writing, instead of both tracks playing and the newer one losing the stop button. */
        final long token = speakGate.startPreempting();
        AudioTrack previous = track;
        if (previous != null) { try { previous.pause(); previous.flush(); } catch (Throwable ignored) { } }
        new Thread(new Runnable() { public void run() {
            long t0 = System.currentTimeMillis();
            try {
                TinyVocaEngine e = engine();
                String voiceId = voice == null || voice.isEmpty()
                        ? TtsPins.INSTANCE.current().getDefaultVoice() : voice;
                short[] pcm;
                synchronized (e) {
                    if (!speakGate.isCurrent(token)) { return; }
                    pcm = synthesizeEgyptian(e, text, voiceId, true, token);
                }
                lastError = "";
                /* الرقم اللي بيفرّق بين «التوليد أبطأ من التشغيل» و«الانتظار وقت البداية»:
                   مدة الصوت مقابل زمن التوليد. أقل من 1× يعني أبطأ من الزمن الحقيقي. */
                long synthMs = System.currentTimeMillis() - t0;
                lastInfo = "مصري (tiny-voca): " + SpeedFactor.line(pcm.length, e.getSampleRate(), synthMs);
                play(pcm, e.getSampleRate(), token);
            } catch (Throwable t) {
                lastError = String.valueOf(t.getMessage() == null ? t : t.getMessage());
                lastInfo = "فشل: " + lastError;
            } finally {
                if (speakGate.isCurrent(token)) { speakGate.finish(); }
                done();
            }
        } }, "arz-speak").start();
    }

    /** Egyptian lexicon + punctuation-aware PCM assembly used by the live NativeArz path. */
    private short[] synthesizeEgyptian(TinyVocaEngine e, String text, String voiceId, boolean diacritize, long token) {
        String marked = diacritize ? KemetoneArabicTashkeel.applyEgyptian(text) : text;
        List<KemetoneSpeechText.Segment> segments = KemetoneSpeechText.split(marked);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int rate = e.getSampleRate();
        for (KemetoneSpeechText.Segment segment : segments) {
            if (!speakGate.isCurrent(token)) { throw new IllegalStateException("تم إلغاء النطق"); }
            short[] part = e.synthesize(segment.text, voiceId);
            for (short sample : part) { bytes.write(sample & 0xff); bytes.write((sample >>> 8) & 0xff); }
            int silence = (int) ((long) rate * segment.pauseMs / 1000L);
            for (int k = 0; k < silence; k++) { bytes.write(0); bytes.write(0); }
        }
        byte[] raw = bytes.toByteArray();
        short[] out = new short[raw.length / 2];
        for (int k = 0; k < out.length; k++) { out[k] = (short) ((raw[k * 2] & 0xff) | (raw[k * 2 + 1] << 8)); }
        if (out.length == 0) { throw new IllegalStateException("مفيش صوت اتولد"); }
        return out;
    }

    /**
     * On-device A/B proof for the actual NativeArz engine: five Egyptian sentences, ten WAV files,
     * and one CSV. Both sides use the same tiny-voca model, arz phonemiser and sentence pauses;
     * only the reviewed Egyptian diacritics differ.
     */
    @android.webkit.JavascriptInterface public void proveEgyptianSamples() {
        if (!isReady()) { lastError = "الموديل المصري مش جاهز"; return; }
        final long proofToken = speakGate.startPreempting();
        AudioTrack previous = track;
        if (previous != null) { try { previous.pause(); previous.flush(); } catch (Throwable ignored) { } }
        new Thread(new Runnable() { public void run() {
            String[] sentences = {
                "إزيك يا نوفا، عاملة إيه النهارده؟",
                "افتحيلي التطبيق ده، واستني لحد ما يشتغل.",
                "أنا رايح أجيب شوية حاجات من السوق وراجع بسرعة.",
                "الجو حر شوية، فخلينا نشغل المروحة ونقفل الشباك.",
                "لو سمحتي فكّريني بكرة الساعة تسعة الصبح عندي مشوار مهم."
            };
            try {
                TinyVocaEngine e = engine();
                String voiceId = TtsPins.INSTANCE.current().getDefaultVoice();
                File folder = act.getExternalFilesDir(null);
                if (folder == null) { folder = act.getFilesDir(); }
                folder = new File(folder, "nova-voice-proof");
                if (!folder.exists() && !folder.mkdirs()) { throw new IllegalStateException("تعذر إنشاء مجلد الإثبات"); }
                String prefix = "native-arz-" + System.currentTimeMillis();
                StringBuilder csv = new StringBuilder("sentence,before_generation_ms,after_generation_ms,before_audio_ms,after_audio_ms,before_file,after_file\n");
                long[] beforeTimes = new long[sentences.length];
                long[] afterTimes = new long[sentences.length];
                for (int i = 0; i < sentences.length; i++) {
                    long start = System.nanoTime();
                    short[] before;
                    short[] after;
                    synchronized (e) {
                        before = synthesizeEgyptian(e, sentences[i], voiceId, false, proofToken);
                        long beforeMsLocal = (System.nanoTime() - start) / 1000000L;
                        start = System.nanoTime();
                        after = synthesizeEgyptian(e, sentences[i], voiceId, true, proofToken);
                        long afterMsLocal = (System.nanoTime() - start) / 1000000L;
                        beforeTimes[i] = beforeMsLocal;
                        afterTimes[i] = afterMsLocal;
                    }
                    long afterMs = (System.nanoTime() - start) / 1000000L;
                    File beforeFile = new File(folder, prefix + "-sentence-" + (i + 1) + "-before.wav");
                    File afterFile = new File(folder, prefix + "-sentence-" + (i + 1) + "-after.wav");
                    writePcmWav(beforeFile, before, e.getSampleRate());
                    writePcmWav(afterFile, after, e.getSampleRate());
                    csv.append(i + 1).append(',').append(beforeTimes[i]).append(',').append(afterTimes[i]).append(',')
                        .append(before.length * 1000L / e.getSampleRate()).append(',')
                        .append(after.length * 1000L / e.getSampleRate()).append(',')
                        .append(beforeFile.getName()).append(',').append(afterFile.getName()).append('\n');
                }
                File report = new File(folder, prefix + "-timings.csv");
                try (java.io.FileOutputStream out = new java.io.FileOutputStream(report)) {
                    out.write(csv.toString().getBytes("UTF-8"));
                    out.getFD().sync();
                }
                lastInfo = "تم إنشاء 10 WAV وtimings.csv في " + folder.getAbsolutePath();
                lastError = "";
            } catch (Throwable t) {
                lastError = String.valueOf(t.getMessage() == null ? t : t.getMessage());
            } finally {
                if (speakGate.isCurrent(proofToken)) { speakGate.finish(); }
                done();
            }
        } }, "arz-five-proof").start();
    }

    private static void writePcmWav(File file, short[] pcm, int rate) throws Exception {
        int dataBytes = pcm.length * 2;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(file)) {
            java.io.DataOutputStream d = new java.io.DataOutputStream(out);
            d.writeBytes("RIFF"); writeLe32(d, 36 + dataBytes); d.writeBytes("WAVE");
            d.writeBytes("fmt "); writeLe32(d, 16); writeLe16(d, 1); writeLe16(d, 1);
            writeLe32(d, rate); writeLe32(d, rate * 2); writeLe16(d, 2); writeLe16(d, 16);
            d.writeBytes("data"); writeLe32(d, dataBytes);
            for (short sample : pcm) { writeLe16(d, sample & 0xffff); }
            d.flush(); out.getFD().sync();
        }
        if (file.length() != 44L + dataBytes) { throw new IllegalStateException("WAV غير مكتمل: " + file.getName()); }
    }

    private static void writeLe16(java.io.DataOutputStream d, int v) throws Exception {
        d.writeByte(v & 255); d.writeByte((v >>> 8) & 255);
    }

    private static void writeLe32(java.io.DataOutputStream d, int v) throws Exception {
        writeLe16(d, v & 0xffff); writeLe16(d, (v >>> 16) & 0xffff);
    }

    @android.webkit.JavascriptInterface public void stop() {
        speakGate.cancel();
        AudioTrack at = track;
        if (at != null) { try { at.pause(); at.flush(); } catch (Throwable ignored) { } }
    }

    private void play(short[] pcm, int rate, long token) throws Exception {
        if (pcm.length == 0) { return; }
        byte[] bytes = new byte[pcm.length * 2];
        for (int i = 0; i < pcm.length; i++) {
            bytes[i * 2] = (byte) (pcm[i] & 0xFF);
            bytes[i * 2 + 1] = (byte) ((pcm[i] >> 8) & 0xFF);
        }
        int min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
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
            int off = 0;
            int zeroWrites = 0;
            while (off < bytes.length && speakGate.isCurrent(token)) {
                int w = at.write(bytes, off, Math.min(bytes.length - off, 8192), AudioTrack.WRITE_BLOCKING);
                if (w < 0) { throw new IllegalStateException("AudioTrack.write failed: " + w); }
                if (w == 0) {
                    if (++zeroWrites > 100) { throw new IllegalStateException("AudioTrack write stalled at " + off + "/" + bytes.length); }
                    try { Thread.sleep(5); } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("AudioTrack playback interrupted", e);
                    }
                    continue;
                }
                zeroWrites = 0;
                off += w;
            }
            if (speakGate.isCurrent(token) && off != bytes.length) {
                throw new IllegalStateException("AudioTrack accepted only " + off + " of " + bytes.length + " bytes");
            }
            final android.media.AudioTrack drain = at;
            long writtenFrames = off / 2L;
            long playedFrames = PlaybackDrain.wait(writtenFrames, rate,
                    new PlaybackDrain.Head() {
                        public long playedFrames() { return drain.getPlaybackHeadPosition() & 0xFFFFFFFFL; }
                    },
                    new PlaybackDrain.Waiter() {
                        public void sleepMs(long ms) {
                            try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                        }
                    },
                    new PlaybackDrain.Alive() {
                        public boolean alive() { return speakGate.isCurrent(token); }
                    },
                    2500);
            if (speakGate.isCurrent(token) && playedFrames < writtenFrames) {
                throw new IllegalStateException("AudioTrack drain timeout: " + playedFrames + "/" + writtenFrames + " frames");
            }
        } finally {
            try { at.stop(); } catch (Throwable ignored) { }
            at.release();
            /* Only the track this thread owns is cleared: an older thread used to null the newer
               one's handle, and then the stop button had nothing to stop. */
            if (track == at) { track = null; }
        }
    }

    private void done() {
        Runnable callback = serviceDone;
        serviceDone = null;
        if (callback != null) { try { callback.run(); } catch (Throwable ignored) { } }
        if (web == null) { return; }
        /* act بقى Context (٢٤ ديسمبر) عشان الخدمة تقدر تنطق؛ Context ماعندهاش
           runOnUiThread، فبنبعت على الـlooper الرئيسي مباشرة — نفس النتيجة. */
        new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() { public void run() {
            try { web.evaluateJavascript("window.__onArzDone&&window.__onArzDone()", null); }
            catch (Throwable ignored) { }
        } });
    }

    public void release() {
        stop();
        TinyVocaOrt o = ort;
        ort = null;
        engine = null;
        if (o != null) { try { o.close(); } catch (Throwable ignored) { } }
    }

    private static String quote(String s) {
        if (s == null) { return "\"\""; }
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", " ").replace("\r", " ") + "\"";
    }
}
