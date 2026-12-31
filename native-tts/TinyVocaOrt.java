package com.builder.htmlapp.tts;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

import java.io.File;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.util.HashMap;
import java.util.Map;

/**
 * The Egyptian voice's graph, and nothing else.
 *
 * The model takes four inputs — {@code tokens} int64 [1, n], {@code stress} int64 [1, n], {@code voice}
 * int64 [1], {@code speed} float [1] — and returns {@code audio} float32 at 24 kHz. Every decision
 * (which voice, which speed, what to do with silence) lives in the Kotlin side; this class only moves
 * tensors in and samples out, so there is nothing here that a test would have to reason about.
 *
 * Threads: two, the same as the KemeTone engine next door, because a phone that is speaking should not
 * give the graph every core.
 */
public final class TinyVocaOrt implements AutoCloseable {

    private final OrtEnvironment env;
    private final OrtSession session;
    private final String inputTokens, inputStress, inputVoice, inputSpeed, inputPitchRange, outputAudio;

    public TinyVocaOrt(File onnx) throws OrtException {
        this(onnx, 2);
    }

    public TinyVocaOrt(File onnx, int threads) throws OrtException {
        this.env = OrtEnvironment.getEnvironment();
        OrtSession.SessionOptions opts = new OrtSession.SessionOptions();
        opts.setIntraOpNumThreads(threads);
        this.session = env.createSession(onnx.getAbsolutePath(), opts);
        this.inputTokens = pick("tokens", 0);
        this.inputStress = pick("stress", 1);
        this.inputVoice = pick("voice", 2);
        this.inputSpeed = pick("speed", 3);
        this.inputPitchRange = pick("pitch_range", -1);
        this.outputAudio = pickOut("audio", 0);
    }

    /** The session's own names when they exist, so a renamed input fails loudly at construction. */
    private String pick(String preferred, int index) throws OrtException {
        if (session.getInputNames().contains(preferred)) return preferred;
        /* index < 0 means the input is optional: a model that does not declare it gets nothing. */
        if (index < 0) return "";
        java.util.List<String> names = new java.util.ArrayList<String>(session.getInputNames());
        if (index < names.size()) return names.get(index);
        throw new OrtException("the model has no input named " + preferred + " and no input #" + index);
    }

    private String pickOut(String preferred, int index) throws OrtException {
        if (session.getOutputNames().contains(preferred)) return preferred;
        java.util.List<String> names = new java.util.ArrayList<String>(session.getOutputNames());
        if (index < names.size()) return names.get(index);
        throw new OrtException("the model has no output named " + preferred);
    }

    /** Run the graph. Returns float samples; empty when the model returned nothing. */
    public float[] run(long[] tokens, long[] stress, long voice, float speed) throws OrtException {
        return run(tokens, stress, voice, speed, 1.0f);
    }

    /** Run the graph with an explicit pitch spread. Models exported without {@code pitch_range}
     *  ignore the extra tensor only if it is absent, so it is fed only when the graph declares it. */
    public float[] run(long[] tokens, long[] stress, long voice, float speed, float pitchRange) throws OrtException {
        if (tokens.length == 0 || tokens.length != stress.length) {
            throw new IllegalArgumentException("tokens and stress must be the same non-zero length");
        }
        Map<String, OnnxTensor> in = new HashMap<String, OnnxTensor>();
        OnnxTensor tT = null, sT = null, vT = null, spT = null, prT = null;
        try {
            tT = OnnxTensor.createTensor(env, LongBuffer.wrap(tokens), new long[]{1, tokens.length});
            sT = OnnxTensor.createTensor(env, LongBuffer.wrap(stress), new long[]{1, stress.length});
            vT = OnnxTensor.createTensor(env, LongBuffer.wrap(new long[]{voice}), new long[]{1});
            spT = OnnxTensor.createTensor(env, FloatBuffer.wrap(new float[]{speed}), new long[]{1});
            in.put(inputTokens, tT);
            in.put(inputStress, sT);
            in.put(inputVoice, vT);
            in.put(inputSpeed, spT);
            if (inputPitchRange != null && !inputPitchRange.isEmpty()) {
                prT = OnnxTensor.createTensor(env, FloatBuffer.wrap(new float[]{pitchRange}), new long[]{1});
                in.put(inputPitchRange, prT);
            }
            try (OrtSession.Result out = session.run(in)) {
                OnnxTensor audio = (OnnxTensor) out.get(outputAudio).orElseThrow(
                        () -> new OrtException("the model returned no " + outputAudio));
                return flatten(audio);
            }
        } finally {
            if (tT != null) tT.close();
            if (sT != null) sT.close();
            if (vT != null) vT.close();
            if (spT != null) spT.close();
            if (prT != null) prT.close();
        }
    }

    /** Whatever shape the output has, the samples are one continuous run of floats. */
    private static float[] flatten(OnnxTensor t) throws OrtException {
        Object v = t.getValue();
        java.util.List<Float> flat = new java.util.ArrayList<Float>();
        collect(v, flat);
        float[] out = new float[flat.size()];
        for (int i = 0; i < out.length; i++) out[i] = flat.get(i);
        return out;
    }

    private static void collect(Object v, java.util.List<Float> out) {
        if (v instanceof float[]) {
            for (float f : (float[]) v) out.add(f);
        } else if (v instanceof float[][]) {
            for (float[] row : (float[][]) v) collect(row, out);
        } else if (v instanceof float[][][]) {
            for (float[][] row : (float[][][]) v) collect(row, out);
        } else if (v instanceof Object[]) {
            for (Object row : (Object[]) v) collect(row, out);
        }
    }

    /** The names the graph actually has, for the log line when a pin changes. */
    public String describe() {
        return "in=" + session.getInputNames() + " out=" + session.getOutputNames();
    }

    @Override public void close() {
        try { session.close(); } catch (Exception ignored) { }
    }
}
