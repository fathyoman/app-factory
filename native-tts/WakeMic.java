package com.builder.htmlapp;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;

import com.builder.htmlapp.engine.wake.WakeSession;
import com.builder.htmlapp.engine.wake.WakeVad;

/**
 * The microphone half of the wake word: one utterance, 16 kHz mono, with the end of it decided by
 * energy rather than by a timer.
 *
 * <p>This class is the I/O; when an utterance starts and ends is {@link WakeVad.Segmenter}, which is
 * plain Kotlin and has tests. What is here is only what a phone needs: an AudioRecord that is always
 * released, a read loop that stops when the segmenter says so, and a transcriber handed in so the
 * recogniser can be chosen without touching this file.
 *
 * <p>It does not take the microphone itself: WakeListener owns that through MicOwner, and opening a
 * second capture here would be the exact bug that ownership exists to prevent.
 */
public final class WakeMic implements WakeSession.Engine {

    /** The rate the segmenter's thresholds and the recogniser are calibrated for. */
    public static final int RATE = 16000;

    /** One read is 40 ms, the frame the segmenter's thresholds were chosen for. */
    private static final int CHUNK_BYTES = 1280;

    /** What turns samples into text. Injected; may throw, which the session counts as a failed cycle. */
    public interface Transcriber {
        String transcribe(byte[] pcm, int sampleRate) throws Exception;
    }

    private final Transcriber transcriber;
    private volatile boolean stopWanted = false;

    public WakeMic(Transcriber transcriber) {
        this.transcriber = transcriber;
    }

    @Override public int getSampleRate() { return RATE; }

    /** Stops the current capture at the next read, so stop() does not wait out the cap. */
    public void stopCapture() { stopWanted = true; }

    /** True once the owner asked to stop; a new capture must not clear it by itself. */
    public boolean stopped() { return stopWanted; }

    /**
     * Records one utterance. Returns null when nothing was said before the wait ran out, so the
     * session can say "silence" instead of handing the recogniser an empty buffer.
     */
    @Override public byte[] recordUtterance() {
        /* No reset here: this used to clear the stop flag, so a capture started after stop() ran a
           whole utterance with the microphone open after the switch was turned off. */
        if (stopWanted) { return null; }
        int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        int size = Math.max(min, CHUNK_BYTES * 4);
        AudioRecord rec;
        try {
            rec = new AudioRecord.Builder()
                    .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(RATE)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                            .build())
                    .setBufferSizeInBytes(size)
                    .build();
        } catch (Throwable t) {
            throw new IllegalStateException("مش قادر أفتح الميك: " + t.getMessage(), t);
        }
        if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
            int st = rec.getState();
            try { rec.release(); } catch (Throwable ignored) { }
            throw new IllegalStateException("الميك مش جاهز (state " + st + ")");
        }
        WakeVad.Segmenter seg = WakeVad.INSTANCE.segmenter(RATE);
        byte[] buf = new byte[CHUNK_BYTES];
        try {
            rec.startRecording();
            while (!stopWanted) {
                int n = rec.read(buf, 0, buf.length);
                if (n <= 0) { break; }
                byte[] chunk = new byte[n];
                System.arraycopy(buf, 0, chunk, 0, n);
                WakeVad.Step step = seg.feed(chunk);
                if (step instanceof WakeVad.Step.Done) { return ((WakeVad.Step.Done) step).getPcm(); }
                if (seg.timedOut()) { return null; }
            }
            return seg.heardSpeech() ? seg.recorded() : null;
        } finally {
            try { rec.stop(); } catch (Throwable ignored) { }
            try { rec.release(); } catch (Throwable ignored) { }
        }
    }

    @Override public String transcribe(byte[] pcm) {
        if (transcriber == null) { throw new IllegalStateException("مفيش محدّد سمعي"); }
        try {
            String t = transcriber.transcribe(pcm, RATE);
            return t == null ? "" : t;
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), e);
        }
    }
}
