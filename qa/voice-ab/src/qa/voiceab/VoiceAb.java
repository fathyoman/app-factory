/* The same sentence through both Egyptian voices in the repository, so the two can be listened to
 * side by side, plus the numbers that describe each one.
 *
 *   qa/voice-ab/run.sh [out-dir]
 *
 * What it does, and what it deliberately does not:
 *  - The sentence is the model card's reference Egyptian sentence, the same IPA the KemeTone
 *    measurement uses, so the two engines read exactly the same phonemes:
 *    امبارح رحت وسط البلد مع صاحبي واتفرقنا على المحلات القديمة
 *  - tiny-voca is fed those phonemes through the model's own id table (TinyVocaIds) instead of the
 *    espeak-arz front end, which is not in this environment. The ids are the model's, the rules are
 *    the model's (`code/arz_frontend/vocab.py`), and any symbol the model does not know throws rather
 *    than passing through as unknown — but this is not a text-to-speech path, it is the graph reading
 *    a phoneme string. Pronunciation of arbitrary Arabic text still needs that front end.
 *  - All renders go through the identical post chain (high pass 70 Hz, presence +1.5 dB at 3.2 kHz,
 *    no stretch, level to 0.9 peak) so the only difference between the files is the voice.
 */
package qa.voiceab;

import com.builder.htmlapp.KemetoneEngine;
import com.builder.htmlapp.KemetonePost;
import com.builder.htmlapp.KemetoneVoice;
import com.builder.htmlapp.tts.TinyVocaOrt;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

public final class VoiceAb {

    static final int SR = 24000;

    static final String IPA =
            "\u0294imb\u02c8a\u02d0ri\u0127 r\u02c8u\u02d0\u0127t w\u02c8ast alb\u02c8alad m\u02c8a\u0295 s\u02c8a\u02d0\u0127bi\u02d0 w\u02ccia\u02d0tf\u02c8arra\u0261n\u02cca\u02d0 \u0295\u02c8ala\u02d0 alm\u02c8a\u0127all\u02cca\u02d0t al\u0294ad\u02c8i\u02d0mat";

    /** The model's table, in the model's order (TinyVocaIds.SYMBOLS). The index is the id. */
    static final String[] SYMBOLS = {
            "<pad>", "<bos>", "<eos>", "<sp>", "<unk>", ",", ".", "?", "!", ";", ":", "\u2026",
            "b", "t", "d", "k", "\u0261", "q", "\u0294", "f", "v", "p", "s", "z", "\u0283", "\u0292",
            "x", "\u0263", "\u0127", "\u0295", "h", "m", "n", "l", "r", "w", "j", "\u03b8", "\u00f0",
            "\u014b", "\u0279", "t\u0283", "d\u0292", "\u027e", "a", "a\u02d0", "i", "i\u02d0", "u", "u\u02d0",
            "e", "e\u02d0", "o", "o\u02d0", "\u0251", "\u0251\u02d0", "\u0259", "\u0250", "\u025a", "\u1d7b",
            "\u026a", "\u025b", "\u00e6", "\u028c", "\u0254", "\u0254\u02d0", "\u028a", "\u025c\u02d0",
            "e\u026a", "a\u026a", "\u0254\u026a", "o\u028a", "a\u028a", "i\u0259", "\u0251\u02d0\u0279",
            "\u0254\u02d0\u0279", "o\u02d0\u0279", "\u026a\u0279", "\u025b\u0279", "\u028a\u0279",
            "a\u026a\u025a", "a\u026a\u0259", "\u0259l", "n\u0329"
    };

    static final List<String> CONSONANTS = Arrays.asList(
            "b", "t", "d", "k", "\u0261", "q", "\u0294", "f", "v", "p", "s", "z", "\u0283", "\u0292",
            "x", "\u0263", "\u0127", "\u0295", "h", "m", "n", "l", "r", "w", "j");

    static final List<String> VOWELS = Arrays.asList(
            "a", "a\u02d0", "i", "i\u02d0", "u", "u\u02d0", "e", "e\u02d0", "o", "o\u02d0", "\u0251", "\u0251\u02d0");

    public static void main(String[] args) throws Exception {
        String kemDirPath = args.length > 0 ? args[0] : null;
        File tinyOnnx = args.length > 1 ? new File(args[1]) : null;
        String outDir = args.length > 2 ? args[2] : "/tmp";

        /* The table has to be the model's: three ids are pinned by the model's own front end and the
           adapter check, and a table that is off by one would still "work" and say the wrong sounds. */
        check(SYMBOLS.length == 84, "the table is 84 symbols, which is vocab_size in the model config");
        check(idOf("\u0261") == 16 && idOf("a") == 44 && idOf("m") == 31
                && idOf("i\u02d0") == 47 && idOf("l") == 33 && idOf("b") == 12 && idOf("a\u02d0") == 45,
                "the ids match the ones the adapter check uses");

        List<String> tokens = tokens(IPA);
        int[] ids = new int[tokens.size()];
        int[] stress = new int[tokens.size()];
        int pending = 0, n = 0;
        for (String t : tokens) {
            if ("\u02c8".equals(t)) { pending = 1; continue; }
            if ("\u02cc".equals(t)) { pending = 2; continue; }
            ids[n] = idOf(t);
            stress[n] = pending;
            pending = 0;
            n++;
        }
        ids = Arrays.copyOf(ids, n);
        stress = Arrays.copyOf(stress, n);
        System.out.println("phoneme tokens: " + n + " (from the same IPA the KemeTone measurement uses)");
        System.out.println();

        KemetonePost.Settings post = new KemetonePost.Settings();
        post.speed = 1.0;       /* no stretch: this is a voice comparison, not a speed test */
        post.shelfDb = 0;
        post.presenceDb = 1.5;

        List<String> labels = new ArrayList<String>();
        List<float[]> rendered = new ArrayList<float[]>();

        if (kemDirPath != null) {
            File dir = new File(kemDirPath);
            String config = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get(new File(dir, "config.json").getAbsolutePath())), "UTF-8");
            Map<String, Integer> vocab = KemetoneVoice.vocabFromConfig(config);
            float[][] voice = KemetoneVoice.parseNpy(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get(new File(dir, "voice.npy").getAbsolutePath())));
            long t0 = System.nanoTime();
            KemetoneEngine engine = new KemetoneEngine(dir, new File("/tmp/voiceab-work"), vocab, voice);
            float[] raw = engine.synthesize(IPA);
            engine.close();
            System.out.printf("kemetone int8: synth %d ms%n", (System.nanoTime() - t0) / 1_000_000L);
            labels.add("kemetone-int8");
            rendered.add(KemetonePost.process(raw, SR, post));
        } else {
            System.out.println("kemetone int8: skipped (no model dir given)");
        }

        if (tinyOnnx != null && tinyOnnx.isFile()) {
            try (TinyVocaOrt ort = new TinyVocaOrt(tinyOnnx, 1)) {
                System.out.println("tiny-voca graph: " + ort.describe());
                for (long v : new long[]{1L, 0L}) {
                    long[] tk = new long[n];
                    long[] st = new long[n];
                    for (int i = 0; i < n; i++) { tk[i] = ids[i]; st[i] = stress[i]; }
                    long t0 = System.nanoTime();
                    float[] raw = ort.run(tk, st, v, 1.0f);
                    long ms = (System.nanoTime() - t0) / 1_000_000L;
                    System.out.printf("tiny-voca voice %d: synth %d ms, %d samples%n", v, ms, raw.length);
                    labels.add("tinyvoca-v" + v);
                    rendered.add(KemetonePost.process(raw, SR, post));
                }
            }
        } else {
            System.out.println("tiny-voca: skipped (no onnx given)");
        }

        System.out.println();
        System.out.println("### the same sentence through each voice, same post chain");
        System.out.println("        render          dur      peak     rms dBFS   clip   f0 Hz");
        for (int i = 0; i < labels.size(); i++) {
            float[] x = rendered.get(i);
            double peak = 0, sum = 0;
            int clip = 0;
            for (float s : x) {
                double a = Math.abs(s);
                if (a > peak) { peak = a; }
                sum += (double) s * s;
                if (a >= 0.999) { clip++; }
            }
            double rms = Math.sqrt(sum / Math.max(1, x.length));
            System.out.printf("        %-14s %6.3f s  %.4f  %8.2f  %5d  %6.1f%n",
                    labels.get(i), x.length / (double) SR, peak,
                    20 * Math.log10(Math.max(rms, 1e-9)), clip, medianF0(x));
        }
        System.out.println();
        System.out.println("### band levels, dB");
        System.out.println("        render           0-20    20-60   60-150  150-300  0.3-1k  1-3k    3-5k    5-8k    8-12k");
        for (int i = 0; i < labels.size(); i++) {
            double[] b = bands(rendered.get(i));
            StringBuilder sb = new StringBuilder(String.format("        %-14s", labels.get(i)));
            for (double v : b) { sb.append(String.format(" %7.1f", v)); }
            System.out.println(sb);
        }
        System.out.println();

        for (int i = 0; i < labels.size(); i++) {
            File f = new File(outDir, labels.get(i) + ".wav");
            writeWav(f, rendered.get(i));
            System.out.println("wrote " + f);
        }
    }

    static void check(boolean ok, String what) {
        if (!ok) {
            System.out.println("FAIL: " + what);
            System.exit(1);
        }
    }

    static int idOf(String symbol) {
        for (int i = 0; i < SYMBOLS.length; i++) { if (SYMBOLS[i].equals(symbol)) { return i; } }
        return 4; /* <unk> */
    }

    /** The model's own tokenising rules, ported: stress before a vowel, Vː for long, nothing else. */
    static List<String> tokens(String ipa) {
        List<String> out = new ArrayList<String>();
        for (String word : ipa.split(" ")) {
            if (word.isEmpty()) { continue; }
            int i = 0;
            while (i < word.length()) {
                char ch = word.charAt(i);
                String one = String.valueOf(ch);
                if ("\u02c8".equals(one) || "\u02cc".equals(one)) {
                    if (i + 1 >= word.length() || "aiueo\u0251".indexOf(word.charAt(i + 1)) < 0) {
                        throw new IllegalArgumentException("stress mark not before a vowel in " + word);
                    }
                    out.add(one);
                    i++;
                } else if ("aiueo\u0251".indexOf(ch) >= 0) {
                    if (i + 1 < word.length() && word.charAt(i + 1) == '\u02d0') {
                        out.add(one + "\u02d0");
                        i += 2;
                    } else {
                        out.add(one);
                        i++;
                    }
                } else if (CONSONANTS.contains(one)) {
                    if (i + 1 < word.length() && word.charAt(i + 1) == '\u02d0') {
                        throw new IllegalArgumentException("length mark after a consonant in " + word);
                    }
                    out.add(one);
                    i++;
                } else {
                    throw new IllegalArgumentException("symbol the model has no token for: " + one
                            + " in " + word);
                }
            }
        }
        return out;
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
