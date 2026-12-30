package com.builder.htmlapp;



import java.io.File;
import java.text.Normalizer;
import java.util.HashMap;
import java.util.Map;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

/**
 * مشكّل النص قبل النطق: بيحط الحركات على الكلام العريان قبل الـG2P.
 *
 * <p>ليه: الموديل اتدرب على نص مشكّل بالكامل، ومشكّل التطبيق القديم
 * ({@link KemetoneArabicTashkeel}) معجم ثابت — قِسنا على جملة فا ١٦ كلمة من ٣١ فيها
 * حركات (٥٢٪)، والباقي بيوصل للموديل عريان فبيطلع حركات غلط والحروف مش واضحة.
 *
 * <p>الموديل: <b>rawi-v2 (int8)</b> — <a href="https://huggingface.co/TigreGotico/rawi-v2">
 * TigreGotico/rawi-v2</a> · <b>Apache-2.0</b> · <b>2,469,528 بايت</b> ·
 * sha256 {@code 60eb6e63d061bcafb63af2ed92fb66a8097c347bada300194f1edb45993f74d1} ·
 * القاموس {@code rawi_v2.vocab.json} 3,334 بايت ·
 * sha256 {@code 5a8972bc1c5985092973d543d8b04f4c9317b2d11625c242420baf69bb4bf037}.
 * الكود الغلاف اللي اتنقل منه فك الترميز: <a href="https://github.com/TigreGotico/text2tashkeel">
 * text2tashkeel</a> · MIT.
 *
 * <p>بيشتغل على onnxruntime اللي التطبيق شايله أصلًا، من غير شبكة بعد التنزيل،
 * ومن غير أي تغيير في الصوت نفسه: نفس الموديل ونفس المتحدث — بيتغيّر النص الداخل بس.
 *
 * <p><b>القاعدة:</b> لو الملف مش موجود، أو الموديل مش اتفتح، أو أي استثناء — بيرجع
 * لتشكيل {@link KemetoneArabicTashkeel} ويكمّل. الكلام لازم يطلع في كل الأحوال،
 * ومفيش مسار بيرمي استثناء بره الملف ده.
 */
public final class KemetoneDiacritizer {

    /** من HuggingFace: نفس الملف اللي بيوزّعه text2tashkeel. */
    private static final String BASE = "https://huggingface.co/TigreGotico/rawi-v2/resolve/main/";
    private static final String MODEL = "rawi_v2.int8.onnx";
    private static final long MODEL_BYTES = 2469528L;
    private static final String MODEL_SHA =
            "60eb6e63d061bcafb63af2ed92fb66a8097c347bada300194f1edb45993f74d1";
    private static final String VOCAB = "rawi_v2.vocab.json";
    private static final long VOCAB_BYTES = 3334L;
    private static final String VOCAB_SHA =
            "5a8972bc1c5985092973d543d8b04f4c9317b2d11625c242420baf69bb4bf037";

    private static final Object LOCK = new Object();
    private static final Map<Character, Integer> CHAR_TO_IDX = new HashMap<Character, Integer>();
    private static final Map<Integer, String> IDX_TO_DIAC = new HashMap<Integer, String>();
    private static int unk = 1;
    private static OrtEnvironment env;
    private static OrtSession session;
    private static volatile boolean tried = false;
    private static volatile boolean ready = false;
    private static volatile String lastError = "";
    private static volatile File baseDir = null;

    private KemetoneDiacritizer() { }

    /** هل الموديل متحمّل دلوقتي؟ (الشاشة بتقرا منه). */
    public static boolean ready() { return ready; }

    public static String lastError() { return lastError; }

    /** يفتح الموديل لو الملفين موجودين على القرص. مفيش شبكة هنا. */
    public static void warm(final File filesDir) {
        if (filesDir == null) { return; }
        baseDir = filesDir;
        new Thread(new Runnable() {
            public void run() {
                try { load(); } catch (Throwable ignored) { }
            }
        }, "kemetone-diac-warm").start();
    }

    /** بينزّل الملفين (٢.٥ ميجا) لو مش موجودين وبعدين يفتحهم. بيتنادى من prepare() بس. */
    public static void ensure(final File filesDir) {
        if (filesDir == null) { return; }
        baseDir = filesDir;
        new Thread(new Runnable() {
            public void run() {
                try { download(dir(baseDir)); load(); } catch (Throwable ignored) { }
            }
        }, "kemetone-diac-ensure").start();
    }

    /**
     * بيشكّل [text]. لو المشكّل الجديد مش جاهز، بيرجع تشكيل
     * {@link KemetoneArabicTashkeel} — نفس اللي كان بيحصل قبل كده بالحرف.
     */
    public static String diacritize(String text) {
        if (text == null || text.trim().isEmpty()) { return text == null ? "" : text; }
        try {
            if (!ready) { load(); }
            if (!ready) { return KemetoneArabicTashkeel.applyEgyptian(text); }
            String out = run(text);
            return (out == null || out.trim().isEmpty()) ? KemetoneArabicTashkeel.applyEgyptian(text) : out;
        } catch (Throwable t) {
            lastError = String.valueOf(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
            return KemetoneArabicTashkeel.applyEgyptian(text);
        }
    }

    /* ---------- الموديل ---------- */

    private static File dir(File filesDir) { return new File(filesDir, "tts/kemetone/diac"); }

    private static void load() {
        synchronized (LOCK) {
            if (ready) { return; }
            if (tried && lastError.length() > 0) { return; }   /* محاولة واحدة فاشلة، مفيش إعادة كل جملة */
            tried = true;
            try {
                File dir = dir(baseDir);
                File model = new File(dir, MODEL);
                File vocab = new File(dir, VOCAB);
                if (!model.isFile() || model.length() != MODEL_BYTES
                        || !vocab.isFile() || vocab.length() != VOCAB_BYTES) {
                    /* مفيش شبكة على مسار الكلام: بنكمّل بالتشكيل القديم، والتنزيل من prepare(). */
                    lastError = "المشكّل مش منزّل";
                    tried = false;   /* المحاولة الجاية بعد التنزيل تبقى ممكنة */
                    return;
                }
                readVocab(new String(readAll(vocab), "UTF-8"));
                env = OrtEnvironment.getEnvironment();
                OrtSession.SessionOptions opts = new OrtSession.SessionOptions();
                opts.setIntraOpNumThreads(1);
                session = env.createSession(model.getAbsolutePath(), opts);
                ready = true;
                lastError = "";
            } catch (Throwable t) {
                ready = false;
                lastError = String.valueOf(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
            }
        }
    }

    private static void download(File dir) {
        try {
            KemetoneDownload dl = new KemetoneDownload(dir, BASE, new KemetoneDownload.Item[]{
                    new KemetoneDownload.Item(MODEL, MODEL_BYTES, MODEL_SHA),
                    new KemetoneDownload.Item(VOCAB, VOCAB_BYTES, VOCAB_SHA)
            }, new KemetoneDownload.Progress() {
                public void onProgress(String name, long done, long total) { }
            });
            if (!dl.ready()) { dl.fetch(); }
        } catch (Throwable t) {
            lastError = String.valueOf(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
        }
    }

    private static void readVocab(String json) throws Exception {
        CHAR_TO_IDX.clear();
        IDX_TO_DIAC.clear();
        Map<String, Integer> chars = mapOf(json, "char_to_idx");
        Map<String, Integer> diacs = mapOf(json, "diac_to_idx");
        for (Map.Entry<String, Integer> e : chars.entrySet()) {
            if (e.getKey().length() == 1) {
                CHAR_TO_IDX.put(Character.valueOf(e.getKey().charAt(0)), e.getValue());
            }
        }
        Integer u = chars.get("<UNK>");
        unk = u == null ? 1 : u.intValue();
        for (Map.Entry<String, Integer> e : diacs.entrySet()) {
            IDX_TO_DIAC.put(e.getValue(), e.getKey());
        }
    }

    /** قارئ صغير للقاموس: خريطتين نص→رقم وبس. من غير أي مكتبة JSON. */
    private static Map<String, Integer> mapOf(String json, String key) throws Exception {
        Map<String, Integer> out = new HashMap<String, Integer>();
        int at = json.indexOf('"' + key + '"');
        if (at < 0) { throw new Exception("القاموس ناقص: " + key); }
        at = json.indexOf('{', at);
        if (at < 0) { throw new Exception("القاموس ناقص: " + key); }
        int i = at + 1;
        while (i < json.length()) {
            while (i < json.length() && (json.charAt(i) == ' ' || json.charAt(i) == ',' || json.charAt(i) == '\n'
                    || json.charAt(i) == '\r' || json.charAt(i) == '\t')) { i++; }
            if (i >= json.length() || json.charAt(i) == '}') { break; }
            if (json.charAt(i) != '"') { throw new Exception("قاموس غير متوقع عند " + i); }
            StringBuilder k = new StringBuilder();
            i++;
            while (i < json.length() && json.charAt(i) != '"') {
                char c = json.charAt(i++);
                if (c == '\\' && i < json.length()) {
                    char e = json.charAt(i++);
                    if (e == 'n') { k.append('\n'); }
                    else if (e == 't') { k.append('\t'); }
                    else if (e == 'r') { k.append('\r'); }
                    else if (e == 'u' && i + 4 <= json.length()) {
                        k.append((char) Integer.parseInt(json.substring(i, i + 4), 16));
                        i += 4;
                    } else { k.append(e); }
                } else { k.append(c); }
            }
            i++;
            while (i < json.length() && (json.charAt(i) == ':' || json.charAt(i) == ' ')) { i++; }
            int start = i;
            while (i < json.length() && (json.charAt(i) == '-' || Character.isDigit(json.charAt(i)))) { i++; }
            if (start == i) { throw new Exception("قاموس: رقم ناقص لـ " + k); }
            out.put(k.toString(), Integer.valueOf(Integer.parseInt(json.substring(start, i))));
        }
        return out;
    }

    /** الحروف العريانة اللي الموديل بيقراها: NFD، من غير رموز ومن غير علامات. */
    static String bare(String text) {
        String nfd = Normalizer.normalize(text, Normalizer.Form.NFD);
        StringBuilder bare = new StringBuilder(nfd.length());
        for (int i = 0; i < nfd.length(); i++) {
            char c = nfd.charAt(i);
            int type = Character.getType(c);
            if (type == Character.OTHER_SYMBOL) { continue; }
            if (type == Character.NON_SPACING_MARK) { continue; }
            bare.append(c);
        }
        return bare.toString();
    }

    private static String run(String text) throws Exception {
        String bare = bare(text);
        if (bare.length() == 0) { return ""; }
        long[] ids = new long[bare.length()];
        for (int i = 0; i < bare.length(); i++) {
            Integer id = CHAR_TO_IDX.get(Character.valueOf(bare.charAt(i)));
            ids[i] = id == null ? unk : id.intValue();
        }
        long[][] shape = new long[][]{ids};
        OnnxTensor in = OnnxTensor.createTensor(env, shape);
        try {
            Map<String, OnnxTensor> feed = new HashMap<String, OnnxTensor>();
            feed.put("input", in);
            OrtSession.Result out = session.run(feed);
            try {
                float[][][] logits = (float[][][]) out.get("output").orElseThrow().getValue();
                StringBuilder sb = new StringBuilder(bare.length() * 2);
                for (int i = 0; i < bare.length(); i++) {
                    char ch = bare.charAt(i);
                    sb.append(ch);
                    if (!Character.isLetter(ch)) { continue; }
                    float[] row = logits[0][i];
                    int best = 0;
                    for (int k = 1; k < row.length; k++) { if (row[k] > row[best]) { best = k; } }
                    String mark = IDX_TO_DIAC.get(Integer.valueOf(best));
                    if (mark != null && mark.length() > 0) { sb.append(mark); }
                }
                return Normalizer.normalize(sb.toString(), Normalizer.Form.NFC);
            } finally {
                out.close();
            }
        } finally {
            in.close();
        }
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
}
