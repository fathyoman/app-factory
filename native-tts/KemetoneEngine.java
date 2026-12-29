package com.builder.htmlapp;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

import java.io.File;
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

    public KemetoneEngine(File dir, Map<String, Integer> vocab, float[][] voice) throws OrtException {
        this.env = OrtEnvironment.getEnvironment();
        OrtSession.SessionOptions opts = new OrtSession.SessionOptions();
        opts.setIntraOpNumThreads(2);
        opts.setInterOpNumThreads(1);
        this.encoder = env.createSession(new File(dir, "encoder_qdq.onnx").getAbsolutePath(), opts);
        this.head = env.createSession(new File(dir, "dec_head_q.onnx").getAbsolutePath(), opts);
        this.gen = env.createSession(new File(dir, "dec_gen_q.onnx").getAbsolutePath(), opts);
        this.vocab = vocab;
        this.voice = voice;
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

    /** Whole text: Cairene diacritization, sentence-aware synthesis and deliberate punctuation gaps. */
    public float[] speak(KemetoneG2P g2p, String text) throws Exception {
        String spoken = KemetoneNumbers.normalize(text == null ? "" : text);
        List<SpeechSegment> segments = splitSpeech(spoken);
        java.util.ArrayList<float[]> pieces = new java.util.ArrayList<float[]>();
        long total = 0;
        for (SpeechSegment segment : segments) {
            String marked = KemetoneArabicTashkeel.applyEgyptian(segment.text);
            String ipa = g2p.phonemize(marked);
            List<String> chunks = KemetoneVoice.chunk(ipa, KemetoneVoice.CONTEXT);
            for (String chunk : chunks) {
                float[] part = synthesize(chunk);
                if (part.length > 0) { pieces.add(part); total += part.length; }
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

    private static final class SpeechSegment {
        final String text;
        final int pauseMs;
        SpeechSegment(String text, int pauseMs) { this.text = text; this.pauseMs = pauseMs; }
    }

    /** Split at punctuation first, then cap punctuation-free runs at 24 words without cutting a word. */
    static List<SpeechSegment> splitSpeech(String text) {
        java.util.ArrayList<SpeechSegment> out = new java.util.ArrayList<SpeechSegment>();
        if (text == null || text.trim().isEmpty()) { return out; }
        StringBuilder sentence = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ("،,؛;.!؟?".indexOf(c) >= 0) {
                addBounded(out, sentence.toString(), c == ',' || c == '،' ? 140 : 280);
                sentence.setLength(0);
            } else {
                sentence.append(c);
            }
        }
        addBounded(out, sentence.toString(), 0);
        return out;
    }

    private static void addBounded(List<SpeechSegment> out, String text, int finalPauseMs) {
        String trimmed = text.trim();
        if (trimmed.isEmpty()) { return; }
        String[] words = trimmed.split("\\s+");
        StringBuilder part = new StringBuilder();
        int count = 0;
        for (String word : words) {
            if (count == 24) {
                out.add(new SpeechSegment(part.toString(), 120));
                part.setLength(0);
                count = 0;
            }
            if (count++ > 0) { part.append(' '); }
            part.append(word);
        }
        if (part.length() > 0) { out.add(new SpeechSegment(part.toString(), finalPauseMs)); }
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
