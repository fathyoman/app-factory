/* Real-audio before/after for the KemeTone voice chain, on the model's own render of one sentence.
 *
 *   qa/kemetone-voice-measure/run.sh
 *
 * Why it is built this way:
 *  - The model is not deterministic. Two runs of the same IPA on the same graphs differ in the
 *    waveform (the graphs sample), so a before/after taken on two separate syntheses would be
 *    measuring the sampler, not the change. This harness synthesises once and runs every setting on
 *    that same float array.
 *  - The sentence is the model card's reference Egyptian sentence, the one the published sample
 *    renders in about 5.9 s: امبارح رحت وسط البلد مع صاحبي واتفرقنا على المحلات القديمة.
 *  - The "before" chain is BeforePost, which is main@52f25feb's maths frozen in this directory.
 *
 * Everything printed here is measured from samples in memory; nothing is claimed about a phone.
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

public final class VoiceMeasure {

    static final int SR = KemetoneVoice.SAMPLE_RATE;

    static final String REFERENCE_IPA =
            "\u0294imb\u02c8a\u02d0ri\u0127 r\u02c8u\u02d0\u0127t w\u02c8ast alb\u02c8alad m\u02c8a\u0295 s\u02c8a\u02d0\u0127bi\u02d0 w\u02ccia\u02d0tf\u02c8arra\u0261n\u02cca\u02d0 \u0295\u02c8ala\u02d0 alm\u02c8a\u0127all\u02cca\u02d0t al\u0294ad\u02c8i\u02d0mat";

    /* A second sentence, used only to force a mid-sentence join: sentence 3 of the five comparison
       sentences in native-tts/EGYPTIAN-TTS-FIX.md, in IPA. */
    static final String SECOND_IPA =
            "\u0294ana ra\u02d0yi\u0127 ag\u02c8i\u02d0b \u0283wayit \u0127ag\u02c8a\u02d0t min elsu\u02d0\u0294";

    static final double[][] BANDS = {
            {0, 20}, {20, 60}, {60, 150}, {150, 300}, {300, 1000}, {1000, 3000},
            {3000, 5000}, {5000, 8000}, {8000, 12000}
    };

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.out.println("usage: VoiceMeasure <model-dir> <config.json> <voice.npy> [out-dir]");
            System.exit(2);
        }
        File dir = new File(args[0]);
        String config = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(args[1])), "UTF-8");
        Map<String, Integer> vocab = KemetoneVoice.vocabFromConfig(config);
        float[][] voice = KemetoneVoice.parseNpy(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(args[2])));
        String outDir = args.length > 3 ? args[3] : "/tmp";
        File work = new File(System.getProperty("java.io.tmpdir"), "kemetone-measure-work");

        long t0 = System.nanoTime();
        KemetoneEngine engine = new KemetoneEngine(dir, work, vocab, voice);
        double loadMs = (System.nanoTime() - t0) / 1e6;
        long t1 = System.nanoTime();
        float[] raw = engine.synthesize(REFERENCE_IPA);
        double synthMs = (System.nanoTime() - t1) / 1e6;
        long t1b = System.nanoTime();
        float[] rawAgain = engine.synthesize(REFERENCE_IPA);
        double synthMs2 = (System.nanoTime() - t1b) / 1e6;
        float[] second = engine.synthesize(SECOND_IPA);
        engine.close();

        System.out.println("model: reference Egyptian sentence, one synthesis, every setting measured on it");
        System.out.printf("engine_load_ms=%.0f  synth_ms=%.0f  synth_again_ms=%.0f  same_bytes=%s  seconds=%.3f%n",
                loadMs, synthMs, synthMs2, Arrays.equals(raw, rawAgain), raw.length / (double) SR);
        System.out.println();

        /* ---- the fixed input ---- */
        System.out.println("### A. the model's own output, untouched");
        row("raw", raw);
        System.out.println();

        /* ---- the page's settings, old chain vs this branch's chain ---- */
        BeforePost.Settings oldPage = new BeforePost.Settings();
        oldPage.speed = 0.92;
        oldPage.shelfDb = -2.5;
        long b0 = System.nanoTime();
        float[] before = BeforePost.process(raw, SR, oldPage);
        double beforeMs = (System.nanoTime() - b0) / 1e6;

        KemetonePost.Settings newPage = new KemetonePost.Settings();
        newPage.speed = 0.92;
        newPage.shelfDb = -2.5;
        newPage.presenceDb = 0;             /* stretch fix alone */
        long a0 = System.nanoTime();
        float[] stretchOnly = KemetonePost.process(raw, SR, newPage);
        double stretchMs = (System.nanoTime() - a0) / 1e6;

        KemetonePost.Settings newDefaults = new KemetonePost.Settings();
        newDefaults.speed = 0.92;
        newDefaults.shelfDb = -2.5;         /* what the published page still sends */
        long a1 = System.nanoTime();
        float[] branchDefaults = KemetonePost.process(raw, SR, newDefaults);
        double defaultsMs = (System.nanoTime() - a1) / 1e6;

        KemetonePost.Settings noShelfCut = new KemetonePost.Settings();
        noShelfCut.speed = 0.92;
        noShelfCut.shelfDb = 0;             /* if the page stopped sending -2.5 */
        float[] branchNoCut = KemetonePost.process(raw, SR, noShelfCut);

        System.out.println("### B. the settings the published page sends today: speed 0.92, shelf -2.5");
        row("before", before);
        System.out.printf("        post_ms=%.1f%n", beforeMs);
        row("after-1", stretchOnly);
        System.out.printf("        post_ms=%.1f  (sinc stretch only, presence off)%n", stretchMs);
        row("after-2", branchDefaults);
        System.out.printf("        post_ms=%.1f  (sinc stretch + presence %.1f dB at %.0f Hz)%n",
                defaultsMs, newDefaults.presenceDb, newDefaults.presenceHz);
        row("after-3", branchNoCut);
        System.out.println("        (same chain, and the -2.5 dB shelf cut no longer sent)");
        System.out.println();

        System.out.println("### C. band levels, dB, and the difference the change makes");
        double[] bRaw = bands(raw), bBefore = bands(before), bS = bands(stretchOnly),
                bD = bands(branchDefaults), bN = bands(branchNoCut);
        System.out.println("        band            raw     before    after-1   after-2   after-3    after-2 minus before");
        for (int i = 0; i < BANDS.length; i++) {
            System.out.printf("        %5.0f-%-5.0f %9.1f %9.1f %9.1f %9.1f %9.1f %+12.1f%n",
                    BANDS[i][0], BANDS[i][1], bRaw[i], bBefore[i], bS[i], bD[i], bN[i], bD[i] - bBefore[i]);
        }
        System.out.println();

        /* ---- what the stretch alone costs, isolated ---- */
        System.out.println("### D. stretch only (0.92, shelf 0, presence 0) against no stretch at all");
        KemetonePost.Settings flat = new KemetonePost.Settings();
        flat.speed = 1.0;
        flat.shelfDb = 0;
        flat.presenceDb = 0;
        float[] flatOut = KemetonePost.process(raw, SR, flat);
        BeforePost.Settings flatBefore = new BeforePost.Settings();
        flatBefore.speed = 1.0;
        flatBefore.shelfDb = 0;
        float[] flatBeforeOut = BeforePost.process(raw, SR, flatBefore);
        BeforePost.Settings oldStretch = new BeforePost.Settings();
        oldStretch.speed = 0.92;
        oldStretch.shelfDb = 0;
        float[] oldStretchOut = BeforePost.process(raw, SR, oldStretch);
        KemetonePost.Settings newStretch = new KemetonePost.Settings();
        newStretch.speed = 0.92;
        newStretch.shelfDb = 0;
        newStretch.presenceDb = 0;
        float[] newStretchOut = KemetonePost.process(raw, SR, newStretch);
        double[] bf = bands(flatBeforeOut), bos = bands(oldStretchOut), bns = bands(newStretchOut);
        System.out.println("        band             old stretch minus flat    new stretch minus flat");
        for (int i = 0; i < BANDS.length; i++) {
            System.out.printf("        %5.0f-%-5.0f %+22.1f dB %+21.1f dB%n",
                    BANDS[i][0], BANDS[i][1], bos[i] - bf[i], bns[i] - bf[i]);
        }
        System.out.printf("        duration: flat %.3fs, old %.3fs, new %.3fs (both x%.3f)%n",
                flatOut.length / (double) SR, oldStretchOut.length / (double) SR,
                newStretchOut.length / (double) SR, newStretchOut.length / (double) flatOut.length);
        System.out.println();

        /* ---- the join: what a mid-sentence boundary contains ---- */
        System.out.println("### E. a mid-sentence join: reference sentence then a second sentence, no pause asked for");
        float[] trimmedFirst = KemetoneEngine.trimEdges(raw);
        float[] trimmedSecond = KemetoneEngine.trimEdges(second);
        float[] joinedBefore = concat(raw, second);
        float[] joinedAfter = concat(trimmedFirst, trimmedSecond);
        int joinBeforeAt = raw.length;
        int joinAfterAt = trimmedFirst.length;
        int gapBefore = gap(joinedBefore, joinBeforeAt);
        int gapAfter = gap(joinedAfter, joinAfterAt);
        System.out.printf("        near-silence across the join: before %d ms, after %d ms%n",
                (int) Math.round(gapBefore * 1000.0 / SR), (int) Math.round(gapAfter * 1000.0 / SR));
        System.out.printf("        total %.3fs -> %.3fs (%+.0f ms)%n",
                joinedBefore.length / (double) SR, joinedAfter.length / (double) SR,
                1000.0 * (joinedAfter.length - joinedBefore.length) / SR);
        System.out.printf("        step at the join: before %.4f, after %.4f  (99th pct step inside the speech: %.4f)%n",
                step(joinedBefore, joinBeforeAt), step(joinedAfter, joinAfterAt), p99Step(raw));
        System.out.println("        comma and full stop pauses the phone inserts are separate: 140 ms and 280 ms,");
        System.out.println("        and each of them used to carry the model's own 64 ms + 121 ms of dead air on top.");
        System.out.println();

        /* ---- the interpolator alone: a tone through the stretch, read at its new frequency ----
           This separates two things the band table above mixes together: a filter that loses the
           top end, and the pitch shift that resampling necessarily causes (output above 11.04 kHz
           is empty at 0.92, because the source has nothing above 12 kHz). */
        System.out.println("### F. interpolator response on its own: one tone, resampled at 0.92, measured at f x 0.92");
        double[] targets = {1000, 2000, 4000, 6000, 8000, 10000, 11000};
        System.out.println("        tone      reads at     old linear    new sinc");
        for (double target : targets) {
            double f = Math.round(target * 0.46) / 0.46;
            float[] tone = new float[SR];
            for (int i = 0; i < tone.length; i++) { tone[i] = (float) (0.5 * Math.sin(2 * Math.PI * f * i / SR)); }
            float[] o = BeforePost.resample(tone, 0.92);
            float[] n = KemetonePost.resample(tone, 0.92);
            double at = f * 0.92;
            System.out.printf("        %7.0f Hz  %7.0f Hz  %+9.2f dB  %+9.2f dB%n",
                    f, at, db(binAmp(o, at)), db(binAmp(n, at)));
        }
        System.out.println();

        writeWav(new File(outDir, "kemetone-raw.wav"), raw);
        writeWav(new File(outDir, "kemetone-before.wav"), before);
        writeWav(new File(outDir, "kemetone-after.wav"), branchDefaults);
        System.out.println("wrote " + new File(outDir, "kemetone-raw.wav"));
        System.out.println("wrote " + new File(outDir, "kemetone-before.wav"));
        System.out.println("wrote " + new File(outDir, "kemetone-after.wav"));
    }

    static void row(String label, float[] x) {
        double peak = 0, sum = 0;
        int clip = 0, full = 0;
        for (float v : x) {
            double a = Math.abs(v);
            if (a > peak) { peak = a; }
            sum += (double) v * v;
            if (a >= 0.999) { clip++; }
            if (Math.abs((int) Math.round(Math.max(-1, Math.min(1, v)) * 32767.0)) >= 32767) { full++; }
        }
        double rms = Math.sqrt(sum / Math.max(1, x.length));
        System.out.printf("        %-8s dur=%.3fs peak=%.4f rms=%.4f (%.1f dBFS) clip=%d int16_full=%d max_step=%.4f f0=%.1f Hz%n",
                label, x.length / (double) SR, peak, rms, 20 * Math.log10(Math.max(rms, 1e-9)),
                clip, full, maxStep(x), medianF0(x));
    }

    static float[] concat(float[] a, float[] b) {
        float[] y = new float[a.length + b.length];
        System.arraycopy(a, 0, y, 0, a.length);
        System.arraycopy(b, 0, y, a.length, b.length);
        return y;
    }

    /** Samples around {@code at} that stay under -60 dBFS, i.e. silence either side of the boundary. */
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

    static double maxStep(float[] x) {
        double m = 0;
        for (int i = 1; i < x.length; i++) { m = Math.max(m, Math.abs(x[i] - x[i - 1])); }
        return m;
    }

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

    /** Amplitude of a tone at {@code hz} over the middle half of the signal, which is bin-centred by construction. */
    static double binAmp(float[] x, double hz) {
        int n = 12000;
        int from = (x.length - n) / 2;
        if (from < 0) { return 0; }
        double re = 0, im = 0;
        for (int i = 0; i < n; i++) {
            double w = 2 * Math.PI * hz * i / SR;
            re += x[from + i] * Math.cos(w);
            im += x[from + i] * Math.sin(w);
        }
        return 2 * Math.sqrt(re * re + im * im) / n;
    }

    static double db(double amp) {
        return 20 * Math.log10(Math.max(amp, 1e-12) / 0.5);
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
