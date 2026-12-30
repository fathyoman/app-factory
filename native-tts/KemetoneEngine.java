package com.builder.htmlapp;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.FloatBuffer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * KemeTone synthesis: three int8 ONNX graphs, run in order, no Android types.
 *
 * <pre>
 *   encoder : input_ids [1,n] int64, ref_s [1,256] float  -> asr, F0, N, pred_dur
 *   dec_head: asr, F0, N, s [1,128] float                 -> x, F0_out
 *   dec_gen : x, s [1,128], F0                            -> audio [1,1,samples] at 24 kHz
 * </pre>
 *
 * <p>{@code s} is the first half of the style row ({@code ref_s[:, :128]}); that split is what the
 * reference runtime does and the graphs are exported for it.
 *
 * <p>Kept free of Android imports so the same class runs on a desktop JVM in
 * {@code qa/kemetone-engine} — that is how the ONNX wiring was checked before it went near a phone.
 */
public final class KemetoneEngine implements AutoCloseable {

    private final OrtEnvironment env;
    private final OrtSession encoder;
    private final OrtSession head;
    private final OrtSession gen;
    private final Map<String, Integer> vocab;
    private final float[][] voice;

    /**
     * Opens the three graphs.
     *
     * <p>The published weights declare {@code ai.onnx.ml} opset 5 in their header while not using
     * that domain at all (the producer is {@code onnx.quantize}). ONNX Runtime 1.17, the runtime
     * sherpa-onnx pins and therefore the one in the APK, refuses a model whose declared opset is
     * above what it ships, so the graph does not load at all. Before opening, each file is copied
     * into {@code work} with that single declared byte lowered to 4, and the copy is deleted once
     * the session holds the graph in memory. The downloaded file itself is never touched, so its
     * pinned SHA-256 stays valid and nothing has to be downloaded again. A file that already
     * declares 4, or has no such domain, is opened where it is.
     */
    public KemetoneEngine(File dir, File work, Map<String, Integer> vocab, float[][] voice) throws OrtException {
        this.env = OrtEnvironment.getEnvironment();
        OrtSession.SessionOptions opts = new OrtSession.SessionOptions();
        opts.setIntraOpNumThreads(2);
        opts.setInterOpNumThreads(1);
        clear(work);
        File encoderFile = openable(dir, work, "encoder_qdq.onnx");
        File headFile = openable(dir, work, "dec_head_q.onnx");
        File genFile = openable(dir, work, "dec_gen_q.onnx");
        try {
            this.encoder = env.createSession(encoderFile.getAbsolutePath(), opts);
            this.head = env.createSession(headFile.getAbsolutePath(), opts);
            this.gen = env.createSession(genFile.getAbsolutePath(), opts);
        } finally {
            drop(encoderFile, dir);
            drop(headFile, dir);
            drop(genFile, dir);
        }
        this.vocab = vocab;
        this.voice = voice;
    }

    private static final String ML_DOMAIN = "ai.onnx.ml";

    /** Deletes copies left behind by a run that died before the graphs were opened. */
    public static void clear(File work) {
        try {
            File[] fs = work == null ? null : work.listFiles();
            if (fs != null) {
                for (File f : fs) { f.delete(); }
            }
        } catch (Throwable ignored) { }
    }

    /** The file to hand to the runtime: the original, or a patched copy in {@code work}. */
    private static File openable(File dir, File work, String name) throws OrtException {
        File src = new File(dir, name);
        if (!src.isFile() || src.length() == 0L) {
            throw new OrtException("ملف الموديل مش موجود: " + src.getAbsolutePath());
        }
        long at = mlOpsetOffset(src, name);
        if (at < 0L) {
            return src;
        }
        if (work == null) {
            throw new OrtException("محتاج مجلد مؤقت أعدّل فيه " + name + "، ومفيش مجلد متاح");
        }
        if (!work.isDirectory() && !work.mkdirs() && !work.isDirectory()) {
            throw new OrtException("مش قادر أعمل مجلد مؤقت: " + work.getAbsolutePath());
        }
        File out = new File(work, name);
        try {
            copyWithByte(src, out, at, (byte) 4);
        } catch (IOException e) {
            throw new OrtException("فشل تجهيز " + name + ": " + e);
        }
        return out;
    }

    /**
     * The offset of the declared {@code ai.onnx.ml} version byte, or -1 when the header does not
     * declare that domain or already declares 4 or less.
     */
    private static long mlOpsetOffset(File f, String name) throws OrtException {
        byte[] needle = ML_DOMAIN.getBytes(StandardCharsets.US_ASCII);
        try (InputStream in = new BufferedInputStream(new FileInputStream(f))) {
            byte[] buf = new byte[1 << 16];
            long base = 0L;
            int matched = 0;
            boolean tag = false;
            int n;
            while ((n = in.read(buf)) > 0) {
                for (int i = 0; i < n; i++) {
                    byte b = buf[i];
                    if (matched < needle.length) {
                        if (b == needle[matched]) {
                            matched++;
                            if (matched == needle.length) { tag = true; }
                        } else {
                            matched = (b == needle[0]) ? 1 : 0;
                            tag = false;
                        }
                        continue;
                    }
                    if (tag) {
                        tag = false;
                        if (b == 0x10) { continue; }
                        matched = 0;
                        continue;
                    }
                    int v = b & 0xff;
                    if (v == 5) { return base + i; }
                    if (v > 5) {
                        throw new OrtException(name + " بيعلن " + ML_DOMAIN + " opset " + v
                                + " والرنتايم بيفهم لحد 4، ومش عارف أظبطه");
                    }
                    matched = 0;
                }
                base += n;
            }
            return -1L;
        } catch (IOException e) {
            throw new OrtException("مش قادر أقرا " + name + ": " + e);
        }
    }

    private static void copyWithByte(File src, File dst, long at, byte value) throws IOException {
        try (InputStream in = new BufferedInputStream(new FileInputStream(src));
             OutputStream out = new BufferedOutputStream(new FileOutputStream(dst))) {
            byte[] buf = new byte[1 << 16];
            long base = 0L;
            int n;
            while ((n = in.read(buf)) > 0) {
                if (base <= at && at < base + n) {
                    buf[(int) (at - base)] = value;
                }
                out.write(buf, 0, n);
                base += n;
            }
        }
    }

    private static void drop(File f, File dir) {
        try {
            if (f == null) { return; }
            File parent = f.getParentFile();
            if (parent != null && parent.equals(dir)) { return; }
            f.delete();
        } catch (Throwable ignored) { }
    }

    /** Samples at {@link KemetoneVoice#SAMPLE_RATE} for one phoneme string. */
    public float[] synthesize(String ipa) throws OrtException {
        int[] ids = KemetoneVoice.tokenIds(ipa, vocab);
        float[] style = KemetoneVoice.styleRow(voice, ipa.length());
        if (style == null || ids.length < 3) { return new float[0]; }
        Map<String, OnnxTensor> encIn = new HashMap<String, OnnxTensor>();
        OnnxTensor idsT = OnnxTensor.createTensor(env, new long[][]{toLong(ids)});
        OnnxTensor refT = OnnxTensor.createTensor(env, new float[][]{style});
        encIn.put("input_ids", idsT);
        encIn.put("ref_s", refT);
        float[] asr;
        float[] f0;
        float[] n;
        long[] asrShape;
        long[] f0Shape;
        long[] nShape;
        try (OrtSession.Result out = encoder.run(encIn)) {
            OnnxTensor asrT = (OnnxTensor) out.get("asr").orElseThrow();
            OnnxTensor f0T = (OnnxTensor) out.get("F0").orElseThrow();
            OnnxTensor nT = (OnnxTensor) out.get("N").orElseThrow();
            asr = floats(asrT);
            asrShape = asrT.getInfo().getShape();
            f0 = floats(f0T);
            f0Shape = f0T.getInfo().getShape();
            n = floats(nT);
            nShape = nT.getInfo().getShape();
        } finally {
            idsT.close();
            refT.close();
        }

        /* s is the decoder half of the same style row. */
        float[] s = new float[128];
        System.arraycopy(style, 0, s, 0, Math.min(128, style.length));
        Map<String, OnnxTensor> headIn = new HashMap<String, OnnxTensor>();
        OnnxTensor asrT = OnnxTensor.createTensor(env, reshape(asr, asrShape));
        OnnxTensor f0T = OnnxTensor.createTensor(env, reshape(f0, f0Shape));
        OnnxTensor nT = OnnxTensor.createTensor(env, reshape(n, nShape));
        OnnxTensor sT = OnnxTensor.createTensor(env, new float[][]{s});
        headIn.put("asr", asrT);
        headIn.put("F0", f0T);
        headIn.put("N", nT);
        headIn.put("s", sT);
        float[] x;
        float[] f0c;
        long[] xShape;
        long[] f0cShape;
        try (OrtSession.Result out = head.run(headIn)) {
            OnnxTensor xT = (OnnxTensor) out.get("x").orElseThrow();
            OnnxTensor f0OutT = (OnnxTensor) out.get("F0_out").orElseThrow();
            x = floats(xT);
            xShape = xT.getInfo().getShape();
            f0c = floats(f0OutT);
            f0cShape = f0OutT.getInfo().getShape();
        } finally {
            asrT.close();
            f0T.close();
            nT.close();
            sT.close();
        }

        Map<String, OnnxTensor> genIn = new HashMap<String, OnnxTensor>();
        OnnxTensor xT = OnnxTensor.createTensor(env, reshape(x, xShape));
        OnnxTensor sT2 = OnnxTensor.createTensor(env, new float[][]{s});
        OnnxTensor f0T2 = OnnxTensor.createTensor(env, reshape(f0c, f0cShape));
        genIn.put("x", xT);
        genIn.put("s", sT2);
        genIn.put("F0", f0T2);
        try (OrtSession.Result out = gen.run(genIn)) {
            OnnxTensor audio = (OnnxTensor) out.get("audio").orElseThrow();
            return floats(audio);
        } finally {
            xT.close();
            sT2.close();
            f0T2.close();
        }
    }

    /** Egyptian-diacritized text path used for normal playback. */
    public float[] speak(KemetoneG2P g2p, String text) throws Exception {
        return speakInternal(g2p, text, true);
    }

    /** Baseline path used only to generate an honest before/after listening comparison. */
    public float[] speakWithoutDiacritics(KemetoneG2P g2p, String text) throws Exception {
        return speakInternal(g2p, text, false);
    }

    private float[] speakInternal(KemetoneG2P g2p, String text, boolean diacritize) throws Exception {
        String spoken = KemetoneNumbers.normalize(text == null ? "" : text);
        List<KemetoneSpeechText.Segment> segments = KemetoneSpeechText.split(spoken);
        java.util.ArrayList<float[]> pieces = new java.util.ArrayList<float[]>();
        long total = 0;
        for (KemetoneSpeechText.Segment segment : segments) {
            String prepared = diacritize
                    ? KemetoneArabicTashkeel.applyEgyptian(segment.text) : segment.text;
            String ipa = diacritize ? g2p.phonemizeMarked(prepared) : g2p.phonemize(prepared);
            List<String> chunks = KemetoneVoice.chunk(ipa, KemetoneVoice.CONTEXT);
            for (String chunk : chunks) {
                float[] part = synthesize(chunk);
                if (part.length > 0) {
                    part = trimEdges(part);
                    pieces.add(part);
                    total += part.length;
                }
            }
            if (segment.pauseMs > 0) {
                int silence = KemetoneVoice.SAMPLE_RATE * segment.pauseMs / 1000;
                pieces.add(new float[silence]);
                total += silence;
            }
        }
        if (total == 0) { return new float[0]; }
        if (total > Integer.MAX_VALUE) { throw new IllegalArgumentException("speech output too large"); }
        float[] all = new float[(int) total];
        int offset = 0;
        for (float[] part : pieces) {
            System.arraycopy(part, 0, all, offset, part.length);
            offset += part.length;
        }
        return all;
    }

    /**
     * The samples of a synthesised piece that are worth playing.
     *
     * <p>The model opens and closes every synthesis with near-silence: on the reference sentence it
     * puts 97 ms of it before the first audible sample and 64 ms after the last one, and a second
     * sentence came out at 121 ms and 67 ms. Butt-joined the way this class used to do it, every
     * chunk and segment boundary in the middle of a sentence therefore contained about 185 ms of
     * dead air, and a comma (140 ms by design) actually landed as roughly 325 ms — which is why the
     * read sounds chopped instead of flowing. Trimming the edges to where the piece actually starts
     * and ends removes that, and takes the same silence off the front of the utterance, so the first
     * audible sound arrives sooner too.
     *
     * <p>The trim threshold is relative to the piece's own peak (-50 dB), and both new ends get a
     * 2 ms raised-cosine fade so a trimmed piece can never start or end on a step.
     */
    static float[] trimEdges(float[] x) {
        if (x == null || x.length == 0) { return new float[0]; }
        float peak = 0f;
        for (float v : x) { peak = Math.max(peak, Math.abs(v)); }
        if (peak < 1e-6f) { return new float[0]; }
        float threshold = Math.max(1e-4f, peak * 0.0032f);
        int start = 0;
        int end = x.length - 1;
        while (start < x.length && Math.abs(x[start]) < threshold) { start++; }
        while (end > start && Math.abs(x[end]) < threshold) { end--; }
        if (start >= end) { return new float[0]; }
        int n = end - start + 1;
        float[] y = new float[n];
        System.arraycopy(x, start, y, 0, n);
        int fade = Math.min(n / 2, KemetoneVoice.SAMPLE_RATE * 2 / 1000);
        for (int i = 0; i < fade; i++) {
            float g = (float) (0.5 - 0.5 * Math.cos(Math.PI * i / (double) fade));
            y[i] *= g;
            y[n - 1 - i] *= g;
        }
        return y;
    }

    private static long[] toLong(int[] ids) {
        long[] out = new long[ids.length];
        for (int i = 0; i < ids.length; i++) { out[i] = ids[i]; }
        return out;
    }

    /**
     * Flat floats + the shape ONNX reported -> a nested array the tensor API accepts.
     * The graphs hand back [1, C, T] and [1, T]; both are rebuilt from their real shape so a
     * change in the exported graph shows up as an error here, not as silent garbage audio.
     */
    @SuppressWarnings("unchecked")
    private static Object reshape(float[] flat, long[] shape) {
        if (shape.length == 1) {
            return flat.clone();
        }
        if (shape.length == 2) {
            int rows = (int) shape[0];
            int cols = (int) shape[1];
            if (rows * cols != flat.length) { throw new IllegalArgumentException("shape/len mismatch"); }
            float[][] out = new float[rows][cols];
            for (int r = 0; r < rows; r++) {
                System.arraycopy(flat, r * cols, out[r], 0, cols);
            }
            return out;
        }
        if (shape.length == 3) {
            int a = (int) shape[0];
            int b = (int) shape[1];
            int c = (int) shape[2];
            if (a * b * c != flat.length) { throw new IllegalArgumentException("shape/len mismatch"); }
            float[][][] out = new float[a][b][c];
            for (int i = 0; i < a; i++) {
                for (int j = 0; j < b; j++) {
                    System.arraycopy(flat, (i * b + j) * c, out[i][j], 0, c);
                }
            }
            return out;
        }
        throw new IllegalArgumentException("rank " + shape.length + " not supported");
    }

    private static float[] floats(OnnxTensor t) {
        FloatBuffer b = t.getFloatBuffer();
        float[] out = new float[b.remaining()];
        b.get(out);
        return out;
    }

    @Override
    public void close() {
        try { encoder.close(); } catch (Exception ignored) { }
        try { head.close(); } catch (Exception ignored) { }
        try { gen.close(); } catch (Exception ignored) { }
    }
}
