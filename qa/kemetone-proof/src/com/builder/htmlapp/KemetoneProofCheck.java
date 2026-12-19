/* Desktop checks for native-tts/KemetoneProof.java.
 *
 * The tool exists so the phone can hand back a file that proves itself. That only holds if the
 * reader refuses a file whose header disagrees with its contents, and if the numbers come from the
 * samples in the file rather than from the buffer that was written. Both are checked here, on real
 * WAV bytes, including the truncated and half-written shapes a failed write actually produces.
 */
package com.builder.htmlapp;

public final class KemetoneProofCheck {

    private static int failures = 0;

    private static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS: " : "FAIL: ") + what);
        if (!ok) { failures++; }
    }

    private static float[] tone(int frames, double hz, double amp) {
        float[] x = new float[frames];
        for (int i = 0; i < frames; i++) {
            x[i] = (float) (amp * Math.sin(2 * Math.PI * hz * i / 24000.0));
        }
        return x;
    }

    public static void main(String[] args) {
        float[] x = tone(24000, 220, 0.5);
        byte[] wav = KemetoneProof.wav(x, 24000);

        /* 1) round trip: what comes back is what went in */
        KemetoneProof.Wav back = KemetoneProof.read(wav);
        check(back.ok(), "the written file reads back: " + (back.ok() ? "ok" : back.error));
        check(back.sampleRate == 24000 && back.channels == 1 && back.bits == 16,
                "header says 24000 Hz mono 16-bit");
        check(back.frames == 24000, "frame count is 24000: " + back.frames);
        double worst = 0;
        for (int i = 0; i < x.length; i++) { worst = Math.max(worst, Math.abs(x[i] - back.samples[i])); }
        check(worst < 1e-4, "samples round-trip within 16-bit precision: " + worst);

        /* 2) the numbers are measured from the file */
        KemetoneProof.Numbers n = KemetoneProof.measure(back.samples, back.sampleRate);
        check(Math.abs(n.seconds - 1.0) < 0.01, "duration measured as 1.00 s: " + n.seconds);
        check(Math.abs(n.peak - 0.5) < 0.01, "peak measured as 0.50: " + n.peak);
        check(Math.abs(n.dc) < 1e-3, "dc measured near zero: " + n.dc);
        check(n.clipped == 0, "no samples counted as clipped: " + n.clipped);

        /* 3) a clipped buffer is counted, not rounded away */
        float[] hot = tone(2400, 220, 1.6);
        KemetoneProof.Numbers hn = KemetoneProof.measure(hot, 24000);
        check(hn.clipped > 0, "a buffer over full scale reports clipped samples: " + hn.clipped);

        /* 4) the header must agree with the file */
        byte[] cut = new byte[wav.length - 100];
        System.arraycopy(wav, 0, cut, 0, cut.length);
        check(!KemetoneProof.read(cut).ok(), "a truncated file is refused: " + KemetoneProof.read(cut).error);

        byte[] notWav = "this is not a wav file at all, just text padding padding".getBytes();
        check(!KemetoneProof.read(notWav).ok(), "a text file is refused: " + KemetoneProof.read(notWav).error);

        byte[] empty = new byte[0];
        check(!KemetoneProof.read(empty).ok(), "an empty file is refused: " + KemetoneProof.read(empty).error);

        /* 5) a header that claims a different rate or channel count is refused, not silently used */
        byte[] wrongRate = wav.clone();
        wrongRate[24] = (byte) 0x80;   // 24000 -> 32768 in the fmt chunk
        wrongRate[25] = (byte) 0x00;
        check(!KemetoneProof.read(wrongRate).ok(), "a file claiming 32 kHz is refused: " + KemetoneProof.read(wrongRate).error);

        /* 6) proofJson reports a verdict and the path, and refuses to claim success on a bad write */
        String ok = KemetoneProof.proofJson(x, 24000, "/tmp/x.wav");
        check(ok.indexOf("\"ok\":true") > 0, "a good proof says ok: " + ok);
        check(ok.indexOf("\"seconds\":1.0") > 0, "and carries the measured duration: " + ok);
        String bad = KemetoneProof.proofJson(new float[0], 24000, "/tmp/y.wav");
        check(bad.indexOf("\"ok\":false") > 0, "an empty buffer does not report success: " + bad);

        if (failures > 0) { System.out.println("FAILURES: " + failures); System.exit(1); }
        System.out.println("ALL OK");
    }
}
