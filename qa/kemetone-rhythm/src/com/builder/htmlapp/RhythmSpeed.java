/* Rhythm and speed, measured on the model's own audio of one Egyptian sentence.
 *
 *   qa/kemetone-rhythm/run.sh [out-dir]
 *
 * Two questions, each with its own numbers:
 *
 *  A. What a punctuation pause actually contains. The model opens and closes every synthesis with
 *     near-silence, so a comma used to land as the model's tail + the designed 140 ms + the next
 *     piece's head. Measured on the same two pieces, joined the old way and the trimmed way.
 *
 *  B. Which speed is clearest. The same audio played at 0.85, 0.92, 1.0 and 1.08 through the same
 *     chain. Duration, pitch, and two proxies for separation between sounds: how far the level drops
 *     between syllables, and how the consonant band sits against the vowel band. Proxies are proxies:
 *     the WAVs are written next to the table so the ear decides.
 */
package com.builder.htmlapp;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

public final class RhythmSpeed {

    static final int SR = KemetoneVoice.SAMPLE_RATE;

    static final String FIRST =
            "\u0294imb\u02c8a\u02d0ri\u0127 r\u02c8u\u02d0\u0127t w\u02c8ast alb\u02c8alad m\u02c8a\u0295 s\u02c8a\u02d0\u0127bi\u02d0 w\u02cca\u02d0tf\u02c8arra\u0261n\u02cca\u02d0 \u0295\u02c8ala\u02d0 alm\u02c8a\u0127all\u02cca\u02d0t al\u0294ad\u02c8i\u02d0mat";
    static final String SECOND =
            "\u0294ana ra\u02d0yi\u0127 ag\u02c8i\u02d0b \u0283wayit \u0127ag\u02c8a\u02d0t min elsu\u02d0\u0294";

    public static void main(String[] args) throws Exception {
        String dirPath = args.length > 0 ? args[0] : "/workspace/kt/models";
        String outDir = args.length > 1 ? args[1] : "/tmp";
        File dir = new File(dirPath);
        String config = new String(java.nio.file.Files.readAllBytes(
                java.nio.file.Paths.get(new File(dir, "config.json").getAbsolutePath())), "UTF-8");
        Map<String, Integer> vocab = KemetoneVoice.vocabFromConfig(config);
        float[][] voice = KemetoneVoice.parseNpy(java.nio.file.Files.readAllBytes(
                java.nio.file.Paths.get(new File(dir, "voice.npy").getAbsolutePath())));

        KemetoneEngine engine = new KemetoneEngine(dir, new File("/tmp/rhythm-work"), vocab, voice);
        float[] a = engine.synthesize(FIRST);
        float[] b = engine.synthesize(SECOND);
        engine.close();

        System.out.println("### A. a comma's worth of silence, joined two ways (same two pieces)");
        int gapOld = gap(concat(a, b), a.length);
        float[] ta = KemetoneEngine.trimEdges(a);
        float[] tb = KemetoneEngine.trimEdges(b);
        float[] joinedNew = concat(ta, tb);
        int gapNew = gap(joinedNew, ta.length);
        System.out.printf("        near-silence at the join: old %d ms, trimmed %d ms%n",
                Math.round(gapOld * 1000.0 / SR), Math.round(gapNew * 1000.0 / SR));
        System.out.printf("        two sentences: %.3f s -> %.3f s (%+.0f ms)%n",
                (a.length + b.length) / (double) SR, joinedNew.length / (double) SR,
                (joinedNew.length - a.length - b.length) * 1000.0 / SR);
        System.out.printf("        step at the join: old %.4f, trimmed %.4f (p99 inside the speech %.4f)%n",
                step(concat(a, b), a.length), step(joinedNew, ta.length), p99Step(a));
        System.out.println("        a comma adds its own 140 ms on top of this, a full stop 280 ms.");
        System.out.println();

        System.out.println("### B. the same sentence at four speeds, same chain");
        System.out.println("        speed   dur     f0 Hz   dip dB  onsets/s  2-6k vs 0.3-1k");
        double[] speeds = {0.85, 0.92, 1.0, 1.08};
        for (double sp : speeds) {
            KemetonePost.Settings st = new KemetonePost.Settings();
            st.speed = sp;
            st.shelfDb = 0;
            float[] x = KemetonePost.process(a, SR, st);
            double[] bands = bands(x);
            double cons = bands[5] + bands[6];      /* 1-3k and 3-5k: where letters live */
            double vow = bands[4];                  /* 0.3-1k: where the vowels sit */
            System.out.printf("        %.2f   %6.3f  %6.1f  %6.1f  %7.2f  %+8.1f dB%n",
                    sp, x.length / (double) SR, medianF0(x), dip(x), onsets(x), cons - vow);
            writeWav(new File(outDir, String.format("speed-%.2f.wav", sp)), x);
        }
        System.out.println();
        System.out.println("        dip dB = median level minus the 10th percentile: how far it drops between");
        System.out.println("        syllables. onsets/s = rising edges over 6 dB per second of audio.");
        System.out.println("        Neither is a verdict on clarity: listen to the WAVs next to them.");
    }

    static float[] concat(float[] a, float[] b) {
        float[] y = new float[a.length + b.length];
        System.arraycopy(a, 0, y, 0, a.length);
        System.arraycopy(b, 0, y, a.length, b.length);
        return y;
    }

    static int gap(float[] x, int at) {
        int i = at - 1, n = 0;
        while (i >= 0 && Math.abs(x[i]) < 1e-3) { i--; n++; }
        i = at;
        while (i < x.length && Math.abs(x[i]) < 1e-3) { i++; n++; }
        return n;
    }

    static double step(float[] x, int at) {
        if (at <= 0 || at >= x.length) { return 0; }
        return Math.abs(x[at] - x[at - 1]);
    }

    static double p99Step(float[] x) {
        float[] d = new float[Math.max(1, x.length - 1)];
        for (int i = 1; i < x.length; i++) { d[i - 1] = Math.abs(x[i] - x[i - 1]); }
        Arrays.sort(d);
        return d[(int) Math.min(d.length - 1, Math.round(d.length * 0.99))];
    }

    static double[] envelopeDb(float[] x) {
        int w = SR / 100;                    /* 10 ms */
        double[] env = new double[Math.max(1, x.length / w)];
        for (int f = 0; f < env.length; f++) {
            double s = 0;
            int from = f * w, to = Math.min(x.length, from + w);
            for (int i = from; i < to; i++) { s += (double) x[i] * x[i]; }
            env[f] = 10 * Math.log10(Math.max(s / Math.max(1, to - from), 1e-12));
        }
        return env;
    }

    static double dip(float[] x) {
        double[] e = envelopeDb(x);
        double[] sorted = e.clone();
        Arrays.sort(sorted);
        double med = sorted[sorted.length / 2];
        double p10 = sorted[(int) (sorted.length * 0.10)];
        return med - p10;
    }

    static double onsets(float[] x) {
        double[] e = envelopeDb(x);
        int n = 0;
        for (int i = 2; i < e.length; i++) {
            if (e[i] - e[i - 2] > 6.0 && e[i - 1] <= e[i - 2]) { n++; }
        }
        return n / (x.length / (double) SR);
    }

    static final double[][] BANDS = {
            {0, 20}, {20, 60}, {60, 150}, {150, 300}, {300, 1000}, {1000, 3000},
            {3000, 5000}, {5000, 8000}, {8000, 12000}
    };

    static double[] bands(float[] x) {
        int n = 1024, hop = 512;
        double[] acc = new double[n / 2 + 1];
        int frames = 0;
        double[] w = new double[n];
        for (int i = 0; i < n; i++) { w[i] = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / (n - 1)); }
        for (int start = 0; start + n <= x.length; start += hop) {
            double[] re = new double[n], im = new double[n];
            for (int i = 0; i < n; i++) { re[i] = x[start + i] * w[i]; }
            fft(re, im);
            for (int k = 0; k <= n / 2; k++) { acc[k] += re[k] * re[k] + im[k] * im[k]; }
            frames++;
        }
        double[] out = new double[BANDS.length];
        if (frames == 0) { return out; }
        for (int b = 0; b < BANDS.length; b++) {
            double e = 0;
            for (int k = 0; k <= n / 2; k++) {
                double hz = k * (double) SR / n;
                if (hz >= BANDS[b][0] && hz < BANDS[b][1]) { e += acc[k]; }
            }
            out[b] = 10 * Math.log10(Math.max(e / frames, 1e-20));
        }
        return out;
    }

    static void fft(double[] re, double[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) { j ^= bit; }
            j ^= bit;
            if (i < j) {
                double t = re[i]; re[i] = re[j]; re[j] = t;
                t = im[i]; im[i] = im[j]; im[j] = t;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2 * Math.PI / len;
            double wr = Math.cos(ang), wi = Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                double cr = 1, ci = 0;
                for (int k = 0; k < len / 2; k++) {
                    double ur = re[i + k], ui = im[i + k];
                    double vr = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci;
                    double vi = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr;
                    re[i + k] = ur + vr; im[i + k] = ui + vi;
                    re[i + k + len / 2] = ur - vr; im[i + k + len / 2] = ui - vi;
                    double ncr = cr * wr - ci * wi;
                    ci = cr * wi + ci * wr;
                    cr = ncr;
                }
            }
        }
    }

    static double medianF0(float[] x) {
        int win = (int) (0.04 * SR), hop = win / 2;
        List<Double> f0s = new ArrayList<Double>();
        int minLag = (int) (SR / 400.0), maxLag = (int) (SR / 60.0);
        for (int start = 0; start + win + maxLag < x.length; start += hop) {
            double energy = 0;
            for (int i = 0; i < win; i++) { energy += (double) x[start + i] * x[start + i]; }
            if (energy / win < 1e-5) { continue; }
            double best = 0;
            int bestLag = -1;
            for (int lag = minLag; lag <= maxLag; lag++) {
                double c = 0;
                for (int i = 0; i < win; i++) { c += (double) x[start + i] * x[start + i + lag]; }
                c /= energy;
                if (c > best) { best = c; bestLag = lag; }
            }
            if (best > 0.45 && bestLag > 0) { f0s.add(SR / (double) bestLag); }
        }
        if (f0s.isEmpty()) { return 0; }
        java.util.Collections.sort(f0s);
        return f0s.get(f0s.size() / 2);
    }

    static void writeWav(File out, float[] audio) throws Exception {
        ByteBuffer buf = ByteBuffer.allocate(44 + audio.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        buf.put("RIFF".getBytes("US-ASCII"));
        buf.putInt(36 + audio.length * 2);
        buf.put("WAVEfmt ".getBytes("US-ASCII"));
        buf.putInt(16);
        buf.putShort((short) 1);
        buf.putShort((short) 1);
        buf.putInt(SR);
        buf.putInt(SR * 2);
        buf.putShort((short) 2);
        buf.putShort((short) 16);
        buf.put("data".getBytes("US-ASCII"));
        buf.putInt(audio.length * 2);
        for (float v : audio) {
            int s = (int) Math.max(-32768f, Math.min(32767f, v * 32767f));
            buf.putShort((short) s);
        }
        try (FileOutputStream fos = new FileOutputStream(out)) {
            fos.write(buf.array());
        }
    }
}
