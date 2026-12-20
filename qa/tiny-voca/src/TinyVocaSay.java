/*
 * Say one sentence with the pinned Egyptian model and write it as a WAV.
 *
 * Ids and stresses come from a file the front end produced (espeak-arz -> clean -> tokens -> ids), so
 * this driver has no opinion about phonemes: it runs the graph, clamps the float samples to 16-bit the
 * same way TinyVocaEngine does, and writes a canonical 24 kHz mono WAV.
 *
 * Usage: TinyVocaSay <model.onnx> <ids.txt> <out.wav> [voice]
 *   ids.txt: two lines of space-separated integers — ids, then stress.
 */
package qa.tinyvoca;

import com.builder.htmlapp.tts.TinyVocaOrt;

import java.io.File;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class TinyVocaSay {

    public static void main(String[] args) throws Exception {
        File model = new File(args[0]);
        Path idsFile = new File(args[1]).toPath();
        File out = new File(args[2]);
        long voice = args.length > 3 ? Long.parseLong(args[3]) : 1L;

        List<String> lines = Files.readAllLines(idsFile);
        long[] tokens = parse(lines.get(0));
        long[] stress = parse(lines.get(1));
        if (tokens.length == 0 || tokens.length != stress.length) {
            System.out.println("FAIL: ids and stress do not line up");
            System.exit(1);
        }

        float[] audio;
        try (TinyVocaOrt ort = new TinyVocaOrt(model, 1)) {
            audio = ort.run(tokens, stress, voice, 1.0f);
        }
        if (audio.length == 0) { System.out.println("FAIL: the model returned no samples"); System.exit(1); }

        short[] pcm = new short[audio.length];
        int peak = 0;
        for (int i = 0; i < audio.length; i++) {
            float v = audio[i];
            if (v > 1f) v = 1f;
            if (v < -1f) v = -1f;
            pcm[i] = (short) (int) (v * 32767f);
            int a = Math.abs(pcm[i]);
            if (a > peak) peak = a;
        }
        if (peak == 0) { System.out.println("FAIL: the model returned silence"); System.exit(1); }

        writeWav(out, pcm, 24000);
        System.out.printf("PASS: %d tokens, %d samples (%.2f s at 24 kHz), peak %d/32767 -> %s%n",
                tokens.length, pcm.length, pcm.length / 24000.0, peak, out.getAbsolutePath());
    }

    private static long[] parse(String line) {
        List<Long> out = new ArrayList<Long>();
        for (String s : line.trim().split("\\s+")) {
            if (!s.isEmpty()) out.add(Long.parseLong(s));
        }
        long[] a = new long[out.size()];
        for (int i = 0; i < a.length; i++) a[i] = out.get(i);
        return a;
    }

    private static void writeWav(File f, short[] pcm, int rate) throws Exception {
        int data = pcm.length * 2;
        byte[] head = new byte[44];
        ascii(head, 0, "RIFF");
        int32(head, 4, 36 + data);
        ascii(head, 8, "WAVE");
        ascii(head, 12, "fmt ");
        int32(head, 16, 16);
        int16(head, 20, 1);
        int16(head, 22, 1);
        int32(head, 24, rate);
        int32(head, 28, rate * 2);
        int16(head, 32, 2);
        int16(head, 34, 16);
        ascii(head, 36, "data");
        int32(head, 40, data);
        try (PrintWriter w = new PrintWriter(f, "UTF-8")) { w.flush(); }
        try (java.io.FileOutputStream os = new java.io.FileOutputStream(f)) {
            os.write(head);
            byte[] buf = new byte[data];
            for (int i = 0; i < pcm.length; i++) {
                buf[i * 2] = (byte) (pcm[i] & 0xFF);
                buf[i * 2 + 1] = (byte) ((pcm[i] >> 8) & 0xFF);
            }
            os.write(buf);
        }
    }

    private static void ascii(byte[] b, int at, String s) {
        for (int i = 0; i < s.length(); i++) b[at + i] = (byte) s.charAt(i);
    }

    private static void int32(byte[] b, int at, int v) {
        b[at] = (byte) (v & 0xFF);
        b[at + 1] = (byte) ((v >> 8) & 0xFF);
        b[at + 2] = (byte) ((v >> 16) & 0xFF);
        b[at + 3] = (byte) ((v >> 24) & 0xFF);
    }

    private static void int16(byte[] b, int at, int v) {
        b[at] = (byte) (v & 0xFF);
        b[at + 1] = (byte) ((v >> 8) & 0xFF);
    }
}
