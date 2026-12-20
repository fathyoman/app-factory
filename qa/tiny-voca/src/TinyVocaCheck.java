/*
 * Does the adapter actually run the real graph?
 *
 * It loads the pinned ONNX, feeds a token sequence (ids from the model's own table, stresses from the
 * mark that precedes each token), and checks what comes back: samples, at 24 kHz by the model's own
 * declaration, not silence, and the same samples on a second run (the graph has no random ops).
 *
 * What this does NOT claim: that the audio is a word. The ids here are not a phonemised sentence —
 * that needs the espeak-arz front end. This proves the plumbing, not the pronunciation.
 */
package qa.tinyvoca;

import com.builder.htmlapp.tts.TinyVocaOrt;

import java.io.File;

public final class TinyVocaCheck {

    public static void main(String[] args) throws Exception {
        File onnx = new File(args[0]);
        if (!onnx.isFile()) { System.out.println("FAIL: no model at " + onnx); System.exit(1); }

        /* Ids read off the model's own table (TinyVocaIds): 16 = ɡ, 44 = a, 31 = m, 47 = iː, 33 = l,
           12 = b, 45 = aː. The sequence is not a phonemised sentence — the front end does that — it is a
           shape the graph accepts, so the adapter can be measured on its own. */
        long[] tokens = {16, 44, 31, 47, 33, 12, 44, 45, 33, 44};
        long[] stress = {0, 1, 0, 0, 0, 0, 0, 0, 0, 0};

        try (TinyVocaOrt ort = new TinyVocaOrt(onnx, 1)) {
            System.out.println("graph: " + ort.describe());

            long t0 = System.nanoTime();
            float[] a = ort.run(tokens, stress, 1L, 1.0f);
            long ms = (System.nanoTime() - t0) / 1_000_000L;

            if (a.length == 0) { System.out.println("FAIL: the model returned no samples"); System.exit(1); }
            double seconds = a.length / 24000.0;
            float peak = 0f;
            for (float v : a) { if (Math.abs(v) > peak) peak = Math.abs(v); }
            System.out.println(String.format("samples=%d (%.2f s at 24 kHz) peak=%.4f in %d ms",
                    a.length, seconds, peak, ms));

            if (peak == 0f) { System.out.println("FAIL: the model returned silence"); System.exit(1); }
            if (Float.isNaN(peak) || Float.isInfinite(peak)) { System.out.println("FAIL: samples are not finite"); System.exit(1); }

            float[] b = ort.run(tokens, stress, 1L, 1.0f);
            if (a.length != b.length) { System.out.println("FAIL: two runs differ in length"); System.exit(1); }
            for (int i = 0; i < a.length; i++) {
                if (a[i] != b[i]) { System.out.println("FAIL: two runs differ at sample " + i); System.exit(1); }
            }
            System.out.println("PASS: the adapter runs the pinned graph, returns audio, and is deterministic");

            /* The male voice is a different embedding: it must not be byte-identical to the female. */
            float[] male = ort.run(tokens, stress, 0L, 1.0f);
            boolean different = male.length != a.length;
            for (int i = 0; !different && i < a.length; i++) { if (a[i] != male[i]) different = true; }
            if (!different) { System.out.println("FAIL: voice 0 and voice 1 gave the same samples"); System.exit(1); }
            System.out.println("PASS: the two voices are different embeddings, not one speaker twice");
        }
    }
}
