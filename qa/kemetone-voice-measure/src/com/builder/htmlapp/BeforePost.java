package com.builder.htmlapp;

/**
 * The post chain exactly as it stood on {@code main@52f25feb} (before this branch), frozen here so
 * the comparison in {@code qa/kemetone-voice-measure} can be re-run after the change and still mean
 * the same thing.
 *
 * <p>Two differences from {@link KemetonePost} on this branch, and nothing else:
 * <ol>
 *   <li>{@link #resample} is the old straight-line interpolation instead of the windowed sinc.</li>
 *   <li>There is no consonant-presence bell.</li>
 * </ol>
 * High pass, high shelf, compressor and normaliser are byte-for-byte the same maths, so a measured
 * difference between the two classes is the change and not a second edit that crept in.
 */
final class BeforePost {

    private BeforePost() { }

    /** Same shape as {@link KemetonePost.Settings}, without the presence fields. */
    static final class Settings {
        double highPassHz = 70.0;
        double shelfHz = 6000.0;
        double shelfDb = 0.0;
        double compressThreshold = 0.35;
        double compressRatio = 2.0;
        double targetPeak = 0.9;
        double speed = 1.0;
    }

    static float[] process(float[] in, int sampleRate, Settings s) {
        if (in == null || in.length == 0) { return new float[0]; }
        if (s == null) { s = new Settings(); }
        float[] x = new float[in.length];
        System.arraycopy(in, 0, x, 0, in.length);
        if (s.highPassHz > 0) { x = biquad(x, highPass(s.highPassHz, sampleRate)); }
        if (s.shelfDb != 0) { x = biquad(x, highShelf(s.shelfHz, s.shelfDb, sampleRate)); }
        if (s.compressRatio > 1) { x = compress(x, s.compressThreshold, s.compressRatio); }
        x = normalize(x, s.targetPeak);
        if (Math.abs(s.speed - 1.0) > 0.001) { x = resample(x, s.speed); }
        return x;
    }

    static double[] highPass(double hz, int sr) {
        double w0 = 2 * Math.PI * hz / sr;
        double cos = Math.cos(w0), sin = Math.sin(w0);
        double q = 0.7071067811865476;
        double alpha = sin / (2 * q);
        double a0 = 1 + alpha;
        return new double[]{
                (1 + cos) / 2 / a0, -(1 + cos) / a0, (1 + cos) / 2 / a0,
                -2 * cos / a0, (1 - alpha) / a0
        };
    }

    static double[] highShelf(double hz, double db, int sr) {
        double A = Math.pow(10, db / 40.0);
        double w0 = 2 * Math.PI * Math.min(hz, sr * 0.45) / sr;
        double cos = Math.cos(w0), sin = Math.sin(w0);
        double S = 1.0;
        double alpha = sin / 2 * Math.sqrt((A + 1 / A) * (1 / S - 1) + 2);
        double beta = 2 * Math.sqrt(A) * alpha;
        double a0 = (A + 1) - (A - 1) * cos + beta;
        double b0 = A * ((A + 1) + (A - 1) * cos + beta);
        double b1 = -2 * A * ((A - 1) + (A + 1) * cos);
        double b2 = A * ((A + 1) + (A - 1) * cos - beta);
        double a1 = 2 * ((A - 1) - (A + 1) * cos);
        double a2 = (A + 1) - (A - 1) * cos - beta;
        return new double[]{b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0};
    }

    static float[] biquad(float[] x, double[] c) {
        float[] y = new float[x.length];
        double x1 = 0, x2 = 0, y1 = 0, y2 = 0;
        for (int i = 0; i < x.length; i++) {
            double v = c[0] * x[i] + c[1] * x1 + c[2] * x2 - c[3] * y1 - c[4] * y2;
            x2 = x1; x1 = x[i]; y2 = y1; y1 = v;
            y[i] = (float) v;
        }
        return y;
    }

    static float[] compress(float[] x, double threshold, double ratio) {
        float[] y = new float[x.length];
        double attack = 0.01, release = 0.15;
        double env = 0;
        for (int i = 0; i < x.length; i++) {
            double a = Math.abs(x[i]);
            double coef = a > env ? attack : release;
            env = coef * env + (1 - coef) * a;
            double gain = 1.0;
            if (env > threshold) {
                double over = env - threshold;
                double reduced = threshold + over / ratio;
                gain = reduced / env;
            }
            y[i] = (float) (x[i] * gain);
        }
        return y;
    }

    static float[] normalize(float[] x, double peakTarget) {
        double peak = 0;
        for (float v : x) { peak = Math.max(peak, Math.abs(v)); }
        if (peak < 1e-6) { return x; }
        double g = peakTarget / peak;
        float[] y = new float[x.length];
        for (int i = 0; i < x.length; i++) { y[i] = (float) (x[i] * g); }
        return y;
    }

    /** The old straight-line interpolation: one lerp per output sample, no filter. */
    static float[] resample(float[] x, double speed) {
        int n = (int) Math.round(x.length / speed);
        float[] y = new float[n];
        for (int i = 0; i < n; i++) {
            double src = i * speed;
            int i0 = (int) Math.floor(src);
            int i1 = Math.min(i0 + 1, x.length - 1);
            double t = src - i0;
            if (i0 >= x.length) { i0 = x.length - 1; i1 = i0; t = 0; }
            y[i] = (float) (x[i0] * (1 - t) + x[i1] * t);
        }
        return y;
    }
}
