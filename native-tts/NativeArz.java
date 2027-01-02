package com.builder.htmlapp;

import android.app.Activity;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.webkit.WebView;

import com.builder.htmlapp.engine.tts.EspeakPhonemizer;
import com.builder.htmlapp.engine.tts.TinyVocaArabicPhonemizer;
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
    private volatile boolean warming = false;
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
            TtsPins.TtsModel m = chosen();
            boolean egyptian = TtsPins.EGYPTIAN.getId().equals(m.getId());
            return (!egyptian || dataReady()) && TtsInstall.INSTANCE.installed(baseDir(), m) && engine != null;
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

    /* نسخة الخدمة ([forService]) غير نسخة الصفحة، ومحدش كان بيحمّل محركها: `engine` كان بيفضل
       null فـ[speakText] ترجّع false على طول. دي بتحمّله في الخلفية لو الملفات على الجهاز. */
    public static void warm(android.content.Context c) {
        if (c == null) { return; }
        final NativeArz t = forService(c);
        if (t.engine != null || !t.canLoad() || t.warming) { return; }
        t.warming = true;
        new Thread(new Runnable() { public void run() {
            try { t.engine(); t.lastError = ""; }
            catch (Throwable e) { t.lastError = String.valueOf(e.getMessage() == null ? e : e.getMessage()); }
            finally { t.warming = false; }
        } }, "arz-warm").start();
    }

    /** سبب فشل آخر نطق من الخدمة، أو "" لو نجح: عشان اللي بينادي يقولها بصوت تاني. */
    public static String serviceError(android.content.Context c) { return forService(c).lastError; }

    /** يوقّف نطق الخدمة بس. */
    public static void stopService(android.content.Context c) {
        NativeArz t = forService(c);
        /* الإيقاف بيلغي النداء كمان: الجملة اللي اتوقفت ما تبلّغش الخدمة إنها خلصت،
           وإلا خطوة بعد الإيقاف (سؤال أو متابعة) تفضل شغالة. */
        t.serviceDone = null;
        t.stop();
    }

    private boolean canLoad() {
        try {
            TtsPins.TtsModel m = chosen();
            boolean egyptian = TtsPins.EGYPTIAN.getId().equals(m.getId());
            return (!egyptian || (ArzPhon.available() && dataReady()))
                    && TtsInstall.INSTANCE.installed(baseDir(), m);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Service entry with a completion callback after the AudioTrack has drained. */
    public static boolean speakText(android.content.Context c, String text, Runnable onDone) {
        if (c == null || text == null || text.trim().isEmpty()) { return false; }
        NativeArz t = forService(c);
        /* أول مرة: المحرك بيتحمّل في الخلفية والجملة دي بتتقال بالصوت الاحتياطي، مش بتتبلع. */
        if (!t.isReady()) { warm(c); return false; }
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

    /** Builds the chain once. Throws with a readable reason when a piece is missing. */
    private synchronized TinyVocaEngine engine() throws Exception {
        /* Resolve the real speaker first. The previous order built the selected model's graph/front
           end, then swapped only the model object to a temporary installed voice. */
        TtsPins.TtsModel m = speaking();
        TinyVocaEngine cached = engine;
        if (cached != null && m.getId().equals(cached.getModelId())) { return cached; }
        TinyVocaOrt previousOrt = ort;
        engine = null;
        ort = null;
        if (cached != null) {
            synchronized (cached) {
                if (previousOrt != null) { try { previousOrt.close(); } catch (Throwable ignored) { } }
            }
        } else if (previousOrt != null) {
            try { previousOrt.close(); } catch (Throwable ignored) { }
        }

        com.builder.htmlapp.engine.tts.TinyVocaRuntimePlan plan =
                com.builder.htmlapp.engine.tts.TinyVocaRuntimePlan.forModel(m);
        boolean egyptian = plan.getEgyptianPipeline();
        final String dir = dataDir().getAbsolutePath();
        if (!TtsInstall.INSTANCE.installed(baseDir(), m)) {
            throw new IllegalStateException("الصوت اللي هيتكلم مش منزّل: " + TtsInstall.INSTANCE.report(baseDir(), m));
        }
        if (egyptian) {
            if (!ArzPhon.available()) { throw new IllegalStateException("libarzphon مش متحمّل: " + ArzPhon.why()); }
            if (!dataReady()) { throw new IllegalStateException("داتا espeak المصري مش موجودة"); }
        }
        ort = new TinyVocaOrt(plan.modelFile(baseDir()));
        TinyVocaEngine.Phonemizer ph;
        if (egyptian) {
            ph = new EspeakPhonemizer(new EspeakPhonemizer.Native() {
                @Override public String phonemize(String text) {
                    return ArzPhon.phonemize(text, dir);
                }
            });
        } else {
            ph = new TinyVocaArabicPhonemizer(plan.configFile(baseDir()), plan.getDialect());
        }
        final TinyVocaOrt o = ort;
        engine = new TinyVocaEngine(m, ph, new TinyVocaEngine.Runner() {
            @Override public float[] run(long[] tokens, long[] stress, long voice, float speed, float pitchRange) {
                try {
                    return o.run(tokens, stress, voice, speed, pitchRange);
                } catch (Exception e) {
                    throw new IllegalStateException("الـgraph وقف: " + e.getMessage(), e);
                }
            }
        });
        if (egyptian) { engine.setSpeed(arzSpeed()); }
        return engine;
    }

    @android.webkit.JavascriptInterface public String status() {
        TtsPins.TtsModel m = chosen();
        boolean egyptian = TtsPins.EGYPTIAN.getId().equals(m.getId());
        boolean have = (!egyptian || dataReady()) && TtsInstall.INSTANCE.installed(baseDir(), m);
        boolean ready = have && engine != null;
        return "{\"speed\":" + (egyptian ? arzSpeed() : engine != null ? engine.getSpeed() : m.getSpeed()) + ",\"shim\":" + (!egyptian || ArzPhon.available())
                + ",\"data\":" + (!egyptian || dataReady())
                + ",\"unpacking\":" + unpacking
                + ",\"have\":" + have
                + ",\"ready\":" + ready
                + ",\"model\":" + quote(m.getId())
                + ",\"speaking\":" + quote(tempVoice.isEmpty() ? m.getId() : tempVoice)
                + ",\"temporary\":" + (!tempVoice.isEmpty())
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
        /* أول ما التطبيق يفتح: لو الصوت المختار مش على الجهاز، بننزّله لوحده من غير ما نسأل.
           أسوأ حاجة إنه يسطّب النسخة ويلاقي نوفا ساكتة. */
        try {
            TtsPins.TtsModel m = chosen();
            if (!TtsInstall.INSTANCE.installed(baseDir(), m) && downloadGate.tryStart()) {
                startDownload(m);
                return;
            }
        } catch (Throwable ignored) { }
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
        startDownload(chosen());
    }

    /** The download itself, already past the gate: one thread, one model, resumable. */
    private void startDownload(final TtsPins.TtsModel m) {
        new Thread(new Runnable() { public void run() {
            try {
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

    /** The voice that will actually speak: the chosen one, or an installed one while the chosen downloads. */
    private TtsPins.TtsModel speaking() {
        TtsPins.TtsModel selected = chosen();
        java.util.List<TtsPins.TtsModel> installed = new java.util.ArrayList<>();
        for (TtsPins.TtsModel candidate : TtsPins.INSTANCE.getMODELS()) {
            if (TtsInstall.INSTANCE.installed(baseDir(), candidate)) { installed.add(candidate); }
        }
        TtsPins.TtsModel actual = com.builder.htmlapp.engine.tts.TinyVocaRuntimePlan
                .selectSpeakingModel(selected, installed);
        tempVoice = actual.getId().equals(selected.getId()) ? "" : actual.getId();
        return actual;
    }

    /** Non-empty while the chosen voice is missing and another installed one is speaking for it. */
    private volatile String tempVoice = "";

    /** Which voice the settings hold. An id from an older build falls back to the default. */
    private TtsPins.TtsModel chosen() {
        String id = act.getSharedPreferences("nova_arz", android.content.Context.MODE_PRIVATE)
                .getString("model", TtsPins.DEFAULT_ID);
        TtsPins.TtsModel m = TtsPins.INSTANCE.byId(id == null ? "" : id);
        return m != null ? m : TtsPins.INSTANCE.current();
    }

    @android.webkit.JavascriptInterface public String model() {
        return chosen().getId();
    }

    /** The voices the screen lists, with whether each one is actually on the phone. */
    @android.webkit.JavascriptInterface public String voices() {
        StringBuilder b = new StringBuilder("[");
        for (TtsPins.TtsModel m : TtsPins.INSTANCE.getMODELS()) {
            if (b.length() > 1) { b.append(','); }
            b.append("{\"id\":").append(quote(m.getId()))
             .append(",\"label\":").append(quote(m.getLabel()))
             .append(",\"voice\":").append(quote(m.getDefaultVoice()))
             .append(",\"bytes\":").append(filesBytes(m))
             .append(",\"installed\":").append(TtsInstall.INSTANCE.installed(baseDir(), m))
             .append(",\"default\":").append(m.getId().equals(TtsPins.DEFAULT_ID))
             .append('}');
        }
        return b.append(']').toString();
    }

    /** What the download actually weighs: the sum of the files the model pins, not a remembered number. */
    private static long filesBytes(TtsPins.TtsModel m) {
        long total = 0;
        for (TtsPins.TtsFile f : m.getFiles()) { total += f.getBytes(); }
        return total;
    }

    /** Switch voice. The engine is rebuilt on the next speak; a missing model is reported, not faked. */
    @android.webkit.JavascriptInterface public String setModel(String id) {
        TtsPins.TtsModel m = TtsPins.INSTANCE.byId(id == null ? "" : id);
        if (m == null) { return status(); }
        act.getSharedPreferences("nova_arz", android.content.Context.MODE_PRIVATE)
                .edit().putString("model", m.getId()).apply();
        stop();
        TinyVocaEngine previousEngine = engine;
        TinyVocaOrt previous = ort;
        engine = null;
        ort = null;
        if (previousEngine != null) {
            synchronized (previousEngine) {
                if (previous != null) { try { previous.close(); } catch (Throwable ignored) { } }
            }
        } else if (previous != null) {
            try { previous.close(); } catch (Throwable ignored) { }
        }
        return status();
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
                TtsPins.TtsModel actual = TtsPins.INSTANCE.byId(e.getModelId());
                if (actual == null) { throw new IllegalStateException("الموديل اللي جهّز المحرك مش موجود في السجل"); }
                boolean temporary = !actual.getId().equals(chosen().getId());
                String voiceId = voice == null || voice.isEmpty() ? actual.getDefaultVoice() : voice;
                short[] pcm;
                synchronized (e) {
                    if (!speakGate.isCurrent(token)) { return; }
                    pcm = synthesizeForModel(e, actual, text, voiceId, token);
                }
                lastError = "";
                long synthMs = System.currentTimeMillis() - t0;
                lastInfo = actual.getLabel() + (temporary ? " (مؤقت بدل الصوت المختار)" : "")
                        + ": " + SpeedFactor.line(pcm.length, e.getSampleRate(), synthMs);
                play(pcm, e.getSampleRate(), token);
            } catch (Throwable t) {
                lastError = String.valueOf(t.getMessage() == null ? t : t.getMessage());
                lastInfo = "فشل: " + lastError;
            } finally {
                if (speakGate.isCurrent(token)) { speakGate.finish(); done(); }
            }
        } }, "arz-speak").start();
    }

    /** Apply Egyptian-only text rules; Levantine and Saudi receive their own raw text/front end. */
    private short[] synthesizeForModel(TinyVocaEngine e, TtsPins.TtsModel model,
                                       String text, String voiceId, long token) {
        if (!TtsPins.EGYPTIAN.getId().equals(model.getId())) {
            return e.synthesize(text, voiceId);
        }
        String marked = KemetoneArabicTashkeel.applyEgyptian(text);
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


    @android.webkit.JavascriptInterface public void stop() {
        speakGate.cancel();
        AudioTrack at = track;
        if (at != null) { try { at.pause(); at.flush(); } catch (Throwable ignored) { } }
    }

    /* ---------- مستوى فتح الفك من الصوت اللي بيتنطق ---------- */

    /** مستوى الفك ٠..١ لآخر بلوك بيتشغّل دلوقت. صفر لما مفيش صوت. */
    private static volatile float jawLevel = 0f;
    private static volatile long jawAt = 0L;

    /**
     * بريق المقطع ٠..١ لنفس البلوك: بيقول شكل الفم مش فتحته.
     *
     * نسبة طاقة الفرق الأول (الترددات العالية) لطاقة الإشارة نفسها. الأصوات الرقيقة زي «إيه»
     * طاقتها العالية أعلى، والمدوّرة زي «أو» أغلبه طاقة واطية. الحساب على نفس البلوكات اللي
     * المستوى بيتحسب منها، فمفيش أي قراءة صوت إضافية.
     */
    private static volatile float jawBright = 0.45f;
    private static volatile long brightAt = 0L;

    /**
     * مستوى فتح الفك ٠..١ من الـPCM اللي بيتنطق فعلًا.
     *
     * الحساب بيتم على البلوك اللي راس التشغيل واقف عليه (getPlaybackHeadPosition)، مش على اللي
     * بيتكتب، فالحركة بتيجي مع الصوت اللي واصل الودان مش متقدمة عليه بحجم البافر.
     *
     * الوحش بينادي الدالة دي وهو بيتكلم؛ ولما الصوت يخلص بترجع صفر فالفم يقفل.
     */
    public static float jawLevel() {
        if (System.currentTimeMillis() - jawAt > 250L) { return 0f; }
        return jawLevel;
    }

    /** بريق المقطع ٠..١ (شكل الفم) لنفس البلوك. ٠٫٤٥ = حيادي. */
    public static float mouthBright() {
        if (System.currentTimeMillis() - brightAt > 250L) { return 0.45f; }
        return jawBright;
    }

    /** مستوى كل بلوك ٢٠ مللي ثانية (بايت ٠..٢٥٥) — يتقرا مع راس التشغيل. */
    private static byte[] levels(short[] pcm, int rate) {
        int block = Math.max(1, rate / 50);
        int n = (pcm.length + block - 1) / block;
        byte[] out = new byte[Math.max(n, 1)];
        for (int b = 0; b < n; b++) {
            int from = b * block;
            int to = Math.min(pcm.length, from + block);
            double sum = 0.0;
            for (int i = from; i < to; i++) { double v = pcm[i]; sum += v * v; }
            double rms = Math.sqrt(sum / Math.max(1, to - from)) / 32768.0;
            /* الجذر التربيعي بيوسّع الفروق الصغيرة: الكلام العادي بيبقى نص الفتحة تقريبًا. */
            double shaped = Math.min(1.0, Math.sqrt(Math.min(1.0, rms * 3.0)));
            out[b] = (byte) Math.round(shaped * 255.0);
        }
        return out;
    }

    /**
     * بريق كل بلوك (بايت ٠..٢٥٥) من نفس الـPCM: نسبة طاقة الفرق الأول لطاقة الإشارة.
     * مفيش FFT، والحساب خطّي على البلوك، فمفيش كلفة محسوسة في مسار التشغيل.
     */
    private static byte[] brightness(short[] pcm, int rate) {
        int block = Math.max(1, rate / 50);
        int n = (pcm.length + block - 1) / block;
        byte[] out = new byte[Math.max(n, 1)];
        for (int b = 0; b < n; b++) {
            int from = b * block;
            int to = Math.min(pcm.length, from + block);
            double sig = 0.0;
            double dif = 0.0;
            for (int i = from; i < to; i++) {
                double v = pcm[i];
                sig += v * v;
                if (i > from) { double d = v - pcm[i - 1]; dif += d * d; }
            }
            int len = Math.max(1, to - from);
            double sr = Math.sqrt(sig / len);
            double dr = Math.sqrt(dif / len);
            /* نسبة عالية/كل: الصمت بيتحسب حيادي، والكلام بيتوزّع ٠..١ حواليه. */
            double hf = sr < 1.0 ? 0.45 : Math.min(1.0, dr / (sr * 1.9));
            double shaped = 0.10 + hf * 0.85;
            out[b] = (byte) Math.round(Math.max(0.0, Math.min(1.0, shaped)) * 255.0);
        }
        return out;
    }

    /** ذروة متحركة: بتتابع أعلى مستوى في آخر ثانية تقريبًا، فالحساسية بتتظبط على صوت الجملة. */
    private static volatile float jawPeak = 0.30f;

    /**
     * ينشر مستوى البلوك اللي راس التشغيل واقف عليه.
     *
     * الحساسية: البلوك بيتقارن بالذروة المتحركة (تطبيع)، وبعدها ضغط ناعم `1-e^-2.6x` — المقطع
     * الهادي بيبان (٠.١ بيطلع ٠.٢٣) والعالي مايفتحش الفك لآخره بقفزة (١.٠ بيطلع ٠.٩٣). يعني
     * المستوى بيتحرك مع الكلام مش مع ارتفاع الصوت.
     */
    private static void publishJaw(byte[] lv, byte[] br, int block, long playedFrames) {
        if (lv == null || lv.length == 0) { return; }
        int idx = (int) Math.min(lv.length - 1, Math.max(0, playedFrames / Math.max(1, block)));
        float raw = (lv[idx] & 0xFF) / 255f;
        jawPeak = Math.max(0.18f, Math.max(raw, jawPeak * 0.995f));
        float norm = Math.min(1f, raw / jawPeak);
        float shaped = (float) (1.0 - Math.exp(-2.6 * norm));
        if (raw > 0.02f && shaped < 0.12f) { shaped = 0.12f; }
        /* إفلات هادي: الفم يقفل مع السكتة من غير رفة. */
        jawLevel = shaped > jawLevel ? shaped : (jawLevel * 0.55f + shaped * 0.45f);
        jawAt = System.currentTimeMillis();
        if (br != null && br.length > 0) {
            float rawBright = (br[Math.min(br.length - 1, idx)] & 0xFF) / 255f;
            /* تنعيم خفيف: البريق بيتحرك أهدى من الفتحة، فالشكل ما بيرفش مع كل حرف. */
            jawBright = jawBright * 0.6f + rawBright * 0.4f;
            brightAt = jawAt;
        }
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
        final int jawBlock = Math.max(1, rate / 50);
        final byte[] jawLevels = levels(pcm, rate);
        final byte[] jawBrightness = brightness(pcm, rate);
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
                /* اللي بيتشغّل دلوقت مش اللي اتكتب: بنقرا راس التشغيل. */
                try { publishJaw(jawLevels, jawBrightness, jawBlock, at.getPlaybackHeadPosition() & 0xFFFFFFFFL); }
                catch (Throwable ignored) { }
            }
            if (speakGate.isCurrent(token) && off != bytes.length) {
                throw new IllegalStateException("AudioTrack accepted only " + off + " of " + bytes.length + " bytes");
            }
            final android.media.AudioTrack drain = at;
            long writtenFrames = off / 2L;
            long playedFrames = PlaybackDrain.wait(writtenFrames, rate,
                    new PlaybackDrain.Head() {
                        public long playedFrames() {
                            long pos = drain.getPlaybackHeadPosition() & 0xFFFFFFFFL;
                            try { publishJaw(jawLevels, jawBrightness, jawBlock, pos); } catch (Throwable ignored) { }
                            return pos;
                        }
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
            jawLevel = 0f;
            jawAt = 0L;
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
