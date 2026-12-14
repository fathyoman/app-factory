package com.k2fsa.sherpa.onnx;
public class GeneratedAudio {
    private final float[] samples;
    private final int rate;
    public GeneratedAudio(float[] s, int r) { samples = s; rate = r; }
    public float[] getSamples() { return samples; }
    public int getSampleRate() { return rate; }
}
