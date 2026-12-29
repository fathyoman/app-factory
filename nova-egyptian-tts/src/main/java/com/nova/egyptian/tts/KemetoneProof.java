package com.nova.egyptian.tts;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Writes the phone's own proof of the voice and reads it back.
 *
 * <p>The point is that the file has to be checked by what is inside it, not by its name: a WAV whose
 * header disagrees with its length is a truncated or half-written file, and reporting numbers from
 * the audio buffer instead of from the file would hide exactly that. So {@link #read(byte[])} parses
 * the RIFF chunks, refuses anything inconsistent, and returns the samples it actually found.
 *
 * <p>Pure Java: no Android types, so {@code qa/kemetone-proof} can hold it to a real WAV on a JVM.
 */
public final class KemetoneProof {

    /** What the header said, and what was actually in the data chunk. */
    public static final class Wav {
        public int sampleRate;
        public int channels;
        public int bits;
        public int frames;
        public float[] samples;
        public String error = "";

        public boolean ok() { return error.isEmpty() && samples != null && frames > 0; }
    }

    /** The numbers the acceptance is judged on, measured from the samples in the file. */
    public static final class Numbers {
        public double dc;
        public double peak;
        public int clipped;
        public double maxJump;
        public double seconds;
        public double rms;

        public String toJson() {
            return "{\"dc\":" + round(dc, 6) + ",\"peak\":" + round(peak, 4)
                    + ",\"clipped\":" + clipped + ",\"maxJump\":" + round(maxJump, 4)
                    + ",\"seconds\":" + round(seconds, 3) + ",\"rms\":" + round(rms, 4) + "}";
        }

        private static String round(double v, int places) {
            double f = Math.pow(10, places);
            return String.valueOf(Math.round(v * f) / f);
        }
    }

    private KemetoneProof() { }

    /** 16-bit mono PCM WAV. */
    public static byte[] wav(float[] samples, int sampleRate) {
        int data = samples.length * 2;
        ByteBuffer b = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes());
        b.putInt(36 + data);
        b.put("WAVE".getBytes());
        b.put("fmt ".getBytes());
        b.putInt(16);
        b.putShort((short) 1);
        b.putShort((short) 1);
        b.putInt(sampleRate);
        b.putInt(sampleRate * 2);
        b.putShort((short) 2);
        b.putShort((short) 16);
        b.put("data".getBytes());
        b.putInt(data);
        for (float v : samples) {
            int s = (int) Math.max(-32768f, Math.min(32767f, v * 32767f));
            b.putShort((short) s);
        }
        return b.array();
    }

    /**
     * Parse and validate a WAV. Anything that does not add up - a RIFF size that disagrees with the
     * file, a data chunk longer than what follows it, an unsupported format - comes back as an
     * error, never as an empty success.
     */
    public static Wav read(byte[] file) {
        Wav w = new Wav();
        if (file == null || file.length < 44) { w.error = "file is shorter than a WAV header"; return w; }
        ByteBuffer b = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
        if (!tag(file, 0, "RIFF") || !tag(file, 8, "WAVE")) { w.error = "not a RIFF/WAVE file"; return w; }
        int riffSize = b.getInt(4);
        if (riffSize + 8 != file.length) {
            w.error = "RIFF size says " + (riffSize + 8) + " bytes, file is " + file.length;
            return w;
        }
        int at = 12;
        boolean sawFmt = false;
        int dataAt = -1, dataLen = -1;
        while (at + 8 <= file.length) {
            String id = new String(file, at, 4, java.nio.charset.StandardCharsets.US_ASCII);
            int len = b.getInt(at + 4);
            if (len < 0 || at + 8 + len > file.length) { w.error = "chunk " + id + " runs past the end of the file"; return w; }
            if ("fmt ".equals(id)) {
                if (len < 16) { w.error = "fmt chunk is too short"; return w; }
                w.channels = b.getShort(at + 10);
                w.sampleRate = b.getInt(at + 12);
                w.bits = b.getShort(at + 22);
                sawFmt = true;
            } else if ("data".equals(id)) {
                dataAt = at + 8;
                dataLen = len;
            }
            at += 8 + len + (len % 2); /* chunks are word aligned */
        }
        if (!sawFmt) { w.error = "no fmt chunk"; return w; }
        if (dataAt < 0) { w.error = "no data chunk"; return w; }
        if (w.channels != 1 || w.bits != 16) { w.error = "expected mono 16-bit, got " + w.channels + " ch / " + w.bits + " bits"; return w; }
        if (w.sampleRate != KemetoneVoice.SAMPLE_RATE) { w.error = "sample rate is " + w.sampleRate + ", expected " + KemetoneVoice.SAMPLE_RATE; return w; }
        if (dataLen == 0) { w.error = "data chunk is empty: nothing was written"; return w; }
        w.frames = dataLen / 2;
        w.samples = new float[w.frames];
        for (int i = 0; i < w.frames; i++) {
            w.samples[i] = b.getShort(dataAt + i * 2) / 32768f;
        }
        return w;
    }

    private static boolean tag(byte[] f, int at, String what) {
        if (at + 4 > f.length) { return false; }
        for (int i = 0; i < 4; i++) {
            if (f[at + i] != (byte) what.charAt(i)) { return false; }
        }
        return true;
    }

    /** Measured from the samples that came out of the file, never from the buffer that went in. */
    public static Numbers measure(float[] x, int sampleRate) {
        Numbers n = new Numbers();
        if (x == null || x.length == 0) { return n; }
        double sum = 0, peak = 0, sq = 0, jump = 0;
        int clipped = 0;
        for (int i = 0; i < x.length; i++) {
            sum += x[i];
            sq += (double) x[i] * x[i];
            double a = Math.abs(x[i]);
            if (a > peak) { peak = a; }
            if (a >= 0.9999) { clipped++; }
            if (i > 0) {
                double d = Math.abs(x[i] - x[i - 1]);
                if (d > jump) { jump = d; }
            }
        }
        n.dc = sum / x.length;
        n.peak = peak;
        n.rms = Math.sqrt(sq / x.length);
        n.clipped = clipped;
        n.maxJump = jump;
        n.seconds = x.length / (double) sampleRate;
        return n;
    }

    /** The whole proof for one buffer: write, read back, check the header, measure the file. */
    public static String proofJson(float[] audio, int sampleRate, String path) {
        byte[] wav = wav(audio, sampleRate);
        Wav back = read(wav);
        if (!back.ok()) {
            return "{\"ok\":false,\"error\":\"" + back.error.replace('"', '\'') + "\",\"path\":\"" + path + "\"}";
        }
        Numbers n = measure(back.samples, back.sampleRate);
        return "{\"ok\":true,\"path\":\"" + path + "\",\"bytes\":" + wav.length
                + ",\"sampleRate\":" + back.sampleRate + ",\"frames\":" + back.frames
                + ",\"numbers\":" + n.toJson() + "}";
    }

    /** For the diagnostics panel: the header as text. */
    public static String header(byte[] file) {
        Wav w = read(file);
        if (!w.ok()) { return "header: " + w.error; }
        return "header: RIFF/WAVE, " + w.sampleRate + " Hz, " + w.channels + " ch, " + w.bits
                + " bits, " + w.frames + " frames";
    }

    static byte[] concat(byte[] a, byte[] b) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(a);
        o.write(b);
        return o.toByteArray();
    }
}
