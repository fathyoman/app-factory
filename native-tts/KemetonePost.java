package com.builder.htmlapp;

/**
 * Everything that happens to a KemeTone sample after the model and before the speaker.
 *
 * <p>Why this exists, with the measurement that put it here: the int8 graphs add a large
 * sub-audio component that the fp32 model does not have. Same sentence, same text:
 *
 * <pre>
 *   band        fp32     int8    official reference
 *   0-20 Hz    -28.4    +30.7    -29.0
 *   20-40 Hz   -23.0     +8.4    -24.2
 *   40-60 Hz   -18.7     -2.1    -17.7
 *   150-300    +20.8    +19.7    +21.7
 * </pre>
 *
 * <p>Fifty-nine dB of rumble below 20 Hz is what a phone speaker turns into a rattle — the
 * "crackle" Fathy heard. From 150 Hz up the quantised model matches fp32 within 4 dB, so the voice
 * itself is fine and the fix is a filter, not a bigger download.
 *
 * <p>Pure Java, no Android types, so {@code qa/kemetone-post} can hold it to those numbers on a JVM.
 */
public final class KemetonePost {

    /** What the page can change. The defaults are flat on purpose: no resample, no shelf. */
    public static final class Settings {
        public double highPassHz = 70.0;
        public double shelfHz = 6000.0;
        public double shelfDb = 0.0;
        /** Consonant presence: a bell around 3 kHz. Positive here, where the shelf only cuts. */
        public double presenceHz = 3200.0;
        public double presenceDb = 1.5;
        public double compressThreshold = 0.35;
        public double compressRatio = 2.0;
        public double targetPeak = 0.9;
        public double speed = 1.0;

        public Settings copy() {
            Settings s = new Settings();
            s.highPassHz = highPassHz;
            s.shelfHz = shelfHz;
            s.shelfDb = shelfDb;
            s.presenceHz = presenceHz;
            s.presenceDb = presenceDb;
            s.compressThreshold = compressThreshold;
            s.compressRatio = compressRatio;
            s.targetPeak = targetPeak;
            s.speed = speed;
            return s;
        }

        /** Parse the page's JSON; unknown or missing keys keep their default. */
        public static Settings fromJson(String json) {
            Settings s = new Settings();
            if (json == null) { return s; }
            s.highPassHz = num(json, "highPassHz", s.highPassHz);
            s.shelfHz = num(json, "shelfHz", s.shelfHz);
            s.shelfDb = num(json, "shelfDb", s.shelfDb);
            s.presenceHz = num(json, "presenceHz", s.presenceHz);
            s.presenceDb = num(json, "presenceDb", s.presenceDb);
            s.compressThreshold = num(json, "compressThreshold", s.compressThreshold);
            s.compressRatio = num(json, "compressRatio", s.compressRatio);
            s.targetPeak = num(json, "targetPeak", s.targetPeak);
            s.speed = num(json, "speed", s.speed);
            if (s.highPassHz < 20 || s.highPassHz > 200) { s.highPassHz = 70; }
            if (s.shelfHz < 2000 || s.shelfHz > 10000) { s.shelfHz = 6000; }
            if (s.shelfDb > 0 || s.shelfDb < -12) { s.shelfDb = 0.0; }
            if (s.presenceHz < 1500 || s.presenceHz > 5000) { s.presenceHz = 3200; }
            if (s.presenceDb > 3 || s.presenceDb < -6) { s.presenceDb = 0.0; }
            if (s.compressRatio < 1 || s.compressRatio > 6) { s.compressRatio = 2; }
            if (s.targetPeak < 0.3 || s.targetPeak > 0.99) { s.targetPeak = 0.9; }
            if (s.speed < 0.6 || s.speed > 1.2) { s.speed = 1.0; }
            return s;
        }

        private static double num(String json, String key, double fallback) {
            int at = json.indexOf('"' + key + '"');
            if (at < 0) { return fallback; }
            int colon = json.indexOf(':', at);
            if (colon < 0) { return fallback; }
            int i = colon + 1;
            while (i < json.length() && (json.charAt(i) == ' ' || json.charAt(i) == '\t')) { i++; }
            int start = i;
            while (i < json.length() && "-+.0123456789eE".indexOf(json.charAt(i)) >= 0) { i++; }
            if (i == start) { return fallback; }
            try { return Double.parseDouble(json.substring(start, i)); } catch (NumberFormatException e) { return fallback; }
        }
    }

    private KemetonePost() { }

    /** The whole chain. Input and output are mono floats at {@code sampleRate}. */
    public static float[] process(float[] in, int sampleRate, Settings st) {
        if (in == null || in.length == 0) { return new float[0]; }
        Settings s = st == null ? new Settings() : st;
        float[] x = new float[in.length];
        System.arraycopy(in, 0, x, 0, in.length);

        if (s.highPassHz > 0) { x = biquad(x, highPass(s.highPassHz, sampleRate)); }
        if (s.shelfDb != 0) { x = biquad(x, highShelf(s.shelfHz, s.shelfDb, sampleRate)); }
        if (s.presenceDb != 0) { x = biquad(x, peaking(s.presenceHz, s.presenceDb, 1.0, sampleRate)); }
        if (s.compressRatio > 1) { x = compress(x, s.compressThreshold, s.compressRatio); }
        x = normalize(x, s.targetPeak);
        if (Math.abs(s.speed - 1.0) > 0.001) {
            x = resample(x, s.speed);
            /* A band-limited interpolator can overshoot on a transient; the level target is a
               ceiling, so the last step is to hold it rather than let a peak land above it. */
            x = limitPeak(x, s.targetPeak);
        }
        return x;
    }

    /* ---- biquads (RBJ cookbook) ---- */

    /** Coefficients, normalised by a0. */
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

    /** A high shelf that only cuts: {@code db} is negative. */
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

    /**
     * A bell at {@code hz}: the consonant band. {@code db} may be positive, which the high shelf
     * above deliberately cannot be — a lift at 3 kHz is what makes letters separate on a phone
     * speaker, and lifting everything above 6 kHz instead only adds hiss.
     */
    static double[] peaking(double hz, double db, double q, int sr) {
        double A = Math.pow(10, db / 40.0);
        double w0 = 2 * Math.PI * Math.min(hz, sr * 0.45) / sr;
        double cos = Math.cos(w0), sin = Math.sin(w0);
        double alpha = sin / (2 * Math.max(0.1, q));
        double a0 = 1 + alpha / A;
        double b0 = 1 + alpha * A;
        double b1 = -2 * cos;
        double b2 = 1 - alpha * A;
        double a1 = -2 * cos;
        double a2 = 1 - alpha / A;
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

    /* ---- gentle compression: one above-threshold slope change, no lookahead ---- */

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

    /** Scales the signal down only if it went above {@code peakTarget}; never boosts. */
    static float[] limitPeak(float[] x, double peakTarget) {
        double peak = 0;
        for (float v : x) { peak = Math.max(peak, Math.abs(v)); }
        if (peak <= peakTarget || peak < 1e-9) { return x; }
        double g = peakTarget / peak;
        float[] y = new float[x.length];
        for (int i = 0; i < x.length; i++) { y[i] = (float) (x[i] * g); }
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

    /**
     * Play the same samples over a longer or shorter time.
     *
     * <p>This moves pitch with speed — the graphs take no duration input, and the alternative
     * (overlap-add stretching) smears consonants more than the small pitch move costs. At 0.92 that
     * is about a tone and a half down; on a phone speaker it reads as a heavy, muffled voice, so it
     * is off by default and only the person's own speed setting turns it on.
     *
     * <p>The interpolation is a windowed sinc, not the straight line between two samples this used
     * to do. A straight line is a low-pass filter in disguise, and it took the consonant band with
     * it. One tone at a time through the stretch, read at the frequency it lands on
     * ({@code qa/kemetone-voice-measure}, section F):
     *
     * <pre>
     *   tone      lands on   old linear   this table
     *   4 kHz     3.68 kHz      -0.80 dB    0.00 dB
     *   6 kHz     5.52 kHz      -1.82 dB    0.00 dB
     *   8 kHz     7.36 kHz      -3.29 dB    0.00 dB
     *   10 kHz    9.20 kHz      -5.27 dB    0.00 dB
     *   11 kHz    10.12 kHz     -6.47 dB   -0.70 dB
     * </pre>
     *
     * <p>That loss is not the pitch move; it is the interpolator. The pitch move is inherent to a
     * resample (at 0.92 nothing above 11.04 kHz can exist, because the source stops at 12 kHz), and
     * this table cannot and does not change it. What it changes is that the voice no longer gets
     * duller the moment someone slows the speed down. The table costs 32 multiplies per output
     * sample: 6.4 s of audio went from 33 ms to 42 ms on the desktop JVM.
     */
    static float[] resample(float[] x, double speed) {
        if (x.length == 0) { return new float[0]; }
        int n = (int) Math.round(x.length / speed);
        if (n <= 0) { return new float[0]; }
        float[][] h = sincTable(speed);
        float[] y = new float[n];
        for (int i = 0; i < n; i++) {
            double src = i * speed;
            int base = (int) Math.floor(src);
            int phase = (int) Math.round((src - base) * PHASES);
            if (phase >= PHASES) { phase = 0; base++; }
            double acc = 0;
            for (int t = 0; t < TAPS; t++) {
                int idx = base - TAPS / 2 + 1 + t;
                if (idx < 0 || idx >= x.length) { continue; }
                acc += h[phase][t] * x[idx];
            }
            y[i] = (float) acc;
        }
        return y;
    }

    /** Taps per output sample, and how finely the fractional position between two samples is quantised. */
    static final int TAPS = 32;
    static final int PHASES = 256;

    /**
     * The interpolation kernel, one row per fractional phase, each row scaled to unity DC gain.
     * The cutoff drops to 1/speed only when the source is being read faster than it is written
     * (speed above 1), where the missing samples would otherwise fold back as aliases.
     */
    static float[][] sincTable(double speed) {
        double cutoff = Math.min(1.0, 1.0 / speed);
        float[][] h = new float[PHASES][TAPS];
        for (int p = 0; p < PHASES; p++) {
            double frac = p / (double) PHASES;
            double sum = 0;
            for (int t = 0; t < TAPS; t++) {
                double d = (t - TAPS / 2 + 1) - frac;
                double s = sinc(cutoff * d);
                /* Blackman window: a deeper stopband than Hamming, which keeps the audible band flat
                   instead of trading a droop in 8–12 kHz for a shorter kernel. */
                double w = 0.42 - 0.5 * Math.cos(2 * Math.PI * (t + 0.5) / TAPS)
                        + 0.08 * Math.cos(4 * Math.PI * (t + 0.5) / TAPS);
                h[p][t] = (float) (cutoff * s * w);
                sum += h[p][t];
            }
            if (Math.abs(sum) > 1e-9) {
                for (int t = 0; t < TAPS; t++) { h[p][t] /= (float) sum; }
            }
        }
        return h;
    }

    static double sinc(double v) {
        if (Math.abs(v) < 1e-9) { return 1.0; }
        double a = Math.PI * v;
        return Math.sin(a) / a;
    }
}
