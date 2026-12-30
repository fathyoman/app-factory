/* One sample, from Arabic text, through the path the app uses.
 *
 *   qa/kemetone-realpath/run.sh <espeak-ng-data> <arz_phon_file> [out.wav]
 *
 * Text -> Egyptian diacritics (KemetoneArabicTashkeel) -> the arz front end (the same pinned fork the
 * app links, called through a small CLI so the text never becomes part of a command line) ->
 * KemetoneG2P with the four exception lexicons -> the model -> the post chain at speed 1.00.
 *
 * It prints the phonemes it produced, so the pronunciation can be read and not only heard, and the
 * before/after of the presence lift on the same audio.
 */
package com.builder.htmlapp;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

public final class RealPathSample {

    static final int SR = KemetoneVoice.SAMPLE_RATE;
    static final Charset UTF8 = Charset.forName("UTF-8");

    public static void main(String[] args) throws Exception {
        if (args.length < 4) {
            System.out.println("usage: RealPathSample <model-dir> <espeak-ng-data> <arz_phon_file> <text-file> [out.wav]");
            System.exit(2);
        }
        File modelDir = new File(args[0]);
        final String data = args[1];
        final String phonCli = args[2];
        String textPath = args[3];
        String outWav = args.length > 4 ? args[4] : "/tmp/realpath.wav";

        String text = new String(Files.readAllBytes(Paths.get(textPath)), UTF8).trim();
        System.out.println("text: " + text);

        /* 1. the Egyptian diacritics the app applies before phonemising. */
        String marked = KemetoneArabicTashkeel.applyEgyptian(text);
        System.out.println("diacritics applied: " + (marked.equals(text) ? "no change" : "changed"));

        /* 2. the arz front end, through the same shim the app links. */
        final File tmp = File.createTempFile("arz", ".txt");
        KemetoneG2P g2p = new KemetoneG2P(new KemetoneG2P.Phonemizer() {
            public String phonemize(String t) {
                try {
                    Files.write(tmp.toPath(), t.getBytes(UTF8));
                    ProcessBuilder pb = new ProcessBuilder(phonCli, data, tmp.getAbsolutePath());
                    pb.redirectErrorStream(true);
                    Process p = pb.start();
                    StringBuilder sb = new StringBuilder();
                    BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), UTF8));
                    String line;
                    while ((line = r.readLine()) != null) { sb.append(line); }
                    p.waitFor();
                    return sb.toString().trim();
                } catch (Exception e) {
                    throw new IllegalStateException("arz front end failed: " + e, e);
                }
            }
        });
        /* 3. the four exception lexicons the app loads. */
        /* The four lexicons, by the letter named in each file's own header. The desktop JVM's path
           encoding cannot open the Arabic file names, so run.sh copies them to l1..l4.tsv first; the
           letter comes from the content, never from the copy's name. */
        File lexDir = new File(args.length > 5 ? args[5] : "/tmp/lex");
        if (lexDir.isDirectory()) {
            File[] fs = lexDir.listFiles();
            if (fs != null) {
                Arrays.sort(fs);
                String letters = "\u0642\u062b\u0630\u0638";
                for (File f : fs) {
                    if (!f.getName().endsWith(".tsv")) { continue; }
                    String body = new String(Files.readAllBytes(f.toPath()), UTF8);
                    int firstLineEnd = body.indexOf('\n');
                    String header = firstLineEnd < 0 ? body : body.substring(0, firstLineEnd);
                    String letter = null;
                    for (int i = 0; i < letters.length(); i++) {
                        if (header.indexOf(letters.charAt(i)) >= 0) { letter = letters.substring(i, i + 1); }
                    }
                    if (letter == null) { continue; }
                    g2p.addLexicon(letter, body);
                    System.out.println("lexicon " + letter + ": " + f.getName());
                }
            }
        }
        String ipa = g2p.phonemizeMarked(marked);
        System.out.println("ipa: " + ipa);
        System.out.println("g2p: " + g2p.stats());
        tmp.delete();

        /* 4. the model. */
        String config = new String(Files.readAllBytes(Paths.get(new File(modelDir, "config.json").getAbsolutePath())), UTF8);
        Map<String, Integer> vocab = KemetoneVoice.vocabFromConfig(config);
        float[][] voice = KemetoneVoice.parseNpy(Files.readAllBytes(Paths.get(new File(modelDir, "voice.npy").getAbsolutePath())));
        KemetoneEngine engine = new KemetoneEngine(modelDir, new File("/tmp/realpath-work"), vocab, voice);
        long t0 = System.currentTimeMillis();
        float[] raw = engine.synthesize(ipa);
        long synthMs = System.currentTimeMillis() - t0;
        engine.close();

        /* 5. the chain: speed fixed at 1.00 (what the measurement picked), presence on, no shelf cut. */
        KemetonePost.Settings flat = new KemetonePost.Settings();
        flat.speed = 1.0;
        flat.shelfDb = 0;
        flat.presenceDb = 0;
        KemetonePost.Settings clear = new KemetonePost.Settings();
        clear.speed = 1.0;
        clear.shelfDb = 0;

        float[] before = KemetonePost.process(raw, SR, flat);
        float[] after = KemetonePost.process(raw, SR, clear);

        System.out.printf("synthesised %d samples (%.3f s) in %d ms%n", raw.length, raw.length / (double) SR, synthMs);
        System.out.println("### the presence lift, on this audio, same input");
        double[] b0 = bands(before), b1 = bands(after);
        String[] names = {"0-20", "20-60", "60-150", "150-300", "300-1k", "1-3k", "3-5k", "5-8k", "8-12k"};
        for (int i = 0; i < names.length; i++) {
            System.out.printf("        %-8s %+6.1f dB%n", names[i], b1[i] - b0[i]);
        }
        System.out.printf("        level: peak %.4f -> %.4f, rms %.1f -> %.1f dBFS, clipping %d -> %d%n",
                peak(before), peak(after), dbfs(before), dbfs(after), clip(before), clip(after));
        System.out.printf("        consonant band (2-6 kHz) against vowels (0.3-1 kHz): %+.1f -> %+.1f dB%n",
                (b0[5] + b0[6]) - b0[4], (b1[5] + b1[6]) - b1[4]);

        writeWav(new File(outWav), after);
        System.out.println("wrote " + outWav);
    }

    static double peak(float[] x) {
        double p = 0;
        for (float v : x) { p = Math.max(p, Math.abs(v)); }
        return p;
    }

    static double dbfs(float[] x) {
        double s = 0;
        for (float v : x) { s += (double) v * v; }
        return 20 * Math.log10(Math.max(Math.sqrt(s / Math.max(1, x.length)), 1e-9));
    }

    static int clip(float[] x) {
        int n = 0;
        for (float v : x) { if (Math.abs(v) >= 0.999f) { n++; } }
        return n;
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
