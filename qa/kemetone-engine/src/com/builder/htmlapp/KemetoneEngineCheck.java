/* Runs the three KemeTone ONNX graphs through the same Java class the phone uses, on a desktop
 * JVM, and writes a WAV. This is the check that the tensor plumbing (ids, style split, shapes)
 * is right before any of it goes near Android.
 *
 *   qa/kemetone-engine/run.sh <model-dir> <config.json> <voice.npy> <out.wav>
 *
 * The IPA is the first sentence of the model card's third sample, which the published reference
 * renders in about 5.9 s — so the length is a real comparison, not a smoke test.
 */
package com.builder.htmlapp;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Map;

public final class KemetoneEngineCheck {

    private static final String REFERENCE_IPA =
            "ʔimbˈaːriħ rˈuːħt wˈast albˈalad mˈaʕ sˈaːħbiː wˌiaːtfˈarraɡnˌaː ʕˈalaː almˈaħallˌaːt alʔadˈiːmat";

    public static void main(String[] args) throws Exception {
        if (args.length < 4) {
            System.out.println("usage: KemetoneEngineCheck <model-dir> <config.json> <voice.npy> <out.wav>");
            System.exit(2);
        }
        File dir = new File(args[0]);
        String config = new String(Files.readAllBytes(Paths.get(args[1])), "UTF-8");
        Map<String, Integer> vocab = KemetoneVoice.vocabFromConfig(config);
        float[][] voice = KemetoneVoice.parseNpy(Files.readAllBytes(Paths.get(args[2])));
        if (voice == null) { System.out.println("FAIL: voice.npy did not parse"); System.exit(1); }

        long t0 = System.currentTimeMillis();
        /* The engine opens its graphs through a scratch directory now (it lowers a declared opset
           byte in a copy, never in the downloaded file), so the constructor takes one. */
        KemetoneEngine engine = new KemetoneEngine(dir, new File(dir, "work"), vocab, voice);
        long loadMs = System.currentTimeMillis() - t0;
        long t1 = System.currentTimeMillis();
        float[] audio = engine.synthesize(REFERENCE_IPA);
        long synthMs = System.currentTimeMillis() - t1;
        engine.close();

        double seconds = audio.length / (double) KemetoneVoice.SAMPLE_RATE;
        float peak = 0f;
        double sum = 0;
        for (float v : audio) {
            peak = Math.max(peak, Math.abs(v));
            sum += v * (double) v;
        }
        double rms = Math.sqrt(sum / Math.max(1, audio.length));
        System.out.printf("load_ms=%d synth_ms=%d samples=%d seconds=%.2f peak=%.3f rms=%.4f%n",
                loadMs, synthMs, audio.length, seconds, peak, rms);

        writeWav(new File(args[3]), audio, KemetoneVoice.SAMPLE_RATE);
        System.out.println("wrote " + args[3]);

        int failures = 0;
        if (audio.length < KemetoneVoice.SAMPLE_RATE) { System.out.println("FAIL: less than a second of audio"); failures++; }
        /* This IPA is the first sentence of the reference sample; the published render of it runs
           about 5.9 s. A length far off means the style row or the token count is wrong. */
        if (seconds < 4.5 || seconds > 7.5) { System.out.println("FAIL: length is not near the 5.9 s this sentence renders at"); failures++; }
        if (peak < 0.05f || rms < 0.005) { System.out.println("FAIL: audio is silent"); failures++; }
        if (failures > 0) { System.exit(1); }
        System.out.println("ALL OK");
    }

    private static void writeWav(File out, float[] audio, int rate) throws Exception {
        ByteBuffer buf = ByteBuffer.allocate(44 + audio.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        buf.put("RIFF".getBytes("US-ASCII"));
        buf.putInt(36 + audio.length * 2);
        buf.put("WAVEfmt ".getBytes("US-ASCII"));
        buf.putInt(16);
        buf.putShort((short) 1);
        buf.putShort((short) 1);
        buf.putInt(rate);
        buf.putInt(rate * 2);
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
