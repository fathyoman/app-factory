package com.builder.htmlapp.qa;

import com.builder.htmlapp.speech.ChunkPlayer;

import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * The Google/Gemini chunk player, measured before and after the fix.
 *
 * The thing being modelled is one documented Android behaviour: MediaPlayer's onCompletion fires
 * when the last sample has been handed to the audio output, and the device still holds a buffer
 * after that. stop()/release() discard what is still held. So the amount of a chunk that actually
 * reaches the speaker is
 *
 *     heard = min(chunk, releasedAt - startedAt - buffer)
 *
 * and releasing at onCompletion throws away exactly {@code buffer} milliseconds of every chunk,
 * which is heard as a click (the waveform jumps to zero mid-sample) plus a clipped last word.
 *
 * This is a model of the player, not a recording of the phone. It says what the two lifecycles do
 * with the audio they are given, under the same device behaviour, which is the comparison the fix
 * has to win. The phone recording is still the proof that the phone agrees; this harness is what
 * makes the difference visible before it is shipped.
 *
 *   qa/chunk-player/run.sh [buffer-ms]
 */
public final class ChunkPlayerHarness {

    static final int RATE = 24000;
    static final int CHUNK_MS = 300;
    static int BUFFER_MS = 40;
    static final int CHUNKS = 3;

    /** What one run left on the speaker. */
    static final class Tape {
        final List<Short> samples = new ArrayList<Short>();
        final List<Integer> cuts = new ArrayList<Integer>();   // sample index where audio was cut
        final List<Integer> lostMs = new ArrayList<Integer>();
        int playersAliveAtEnd = 0;

        void append(short[] s, int count) {
            for (int i = 0; i < count; i++) { samples.add(s[i]); }
        }

        long totalMs() { return (samples.size() * 1000L) / RATE; }
    }

    /** One MediaPlayer: decodes in real time, the device holds BUFFER_MS after the callback. */
    static final class FakePlayer {
        final int gen;
        final int chunk;
        final long startedAt;
        final ScheduledExecutorService timer;
        final short[] audio;
        java.util.concurrent.ScheduledFuture<?> completion;
        boolean released = false;

        FakePlayer(int gen, int chunk, long startedAt, ScheduledExecutorService timer, short[] audio) {
            this.gen = gen; this.chunk = chunk; this.startedAt = startedAt; this.timer = timer; this.audio = audio;
        }
    }

    /** The device: starts players, fires onCompletion, and records what the speaker got. */
    static final class FakeDevice implements ChunkPlayer.Device {
        final Tape tape = new Tape();
        final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
        final List<FakePlayer> players = new ArrayList<FakePlayer>();
        ChunkPlayer owner;                       // the new player, when this device drives it
        CountDownLatch completionLatch;          // the old code waits on this

        public void start(final int gen, final String path) {
            final int chunk = Integer.parseInt(path.substring(path.indexOf('#') + 1));
            final short[] audio = chunkAudio(chunk);
            final FakePlayer p = new FakePlayer(gen, chunk, now(), timer, audio);
            players.add(p);
            p.completion = timer.schedule(new Runnable() {
                public void run() {
                    if (p.released) { return; }
                    if (owner != null) { owner.onCompleted(gen); }
                    if (completionLatch != null) { completionLatch.countDown(); }
                }
            }, CHUNK_MS, TimeUnit.MILLISECONDS);
        }

        public void release(int gen, String why) {
            for (FakePlayer p : players) {
                if (p.gen != gen || p.released) { continue; }
                p.released = true;
                if (p.completion != null) { p.completion.cancel(false); }
                long played = now() - p.startedAt - BUFFER_MS;
                int heardSamples = (int) Math.max(0, Math.min(p.audio.length, played * RATE / 1000));
                tape.append(p.audio, heardSamples);
                if (heardSamples < p.audio.length) {
                    tape.cuts.add(tape.samples.size());
                    tape.lostMs.add((p.audio.length - heardSamples) * 1000 / RATE);
                }
                return;
            }
        }

        void shutdown() {
            int alive = 0;
            for (FakePlayer p : players) {
                if (p.released) { continue; }
                /* Nothing released this one. The old code left the last chunk's player alive, so the
                   last chunk did play out - the leak is a leak, not a cut. It is counted, not
                   hidden. */
                alive++;
                p.released = true;
                if (p.completion != null) { p.completion.cancel(false); }
                tape.append(p.audio, p.audio.length);
            }
            tape.playersAliveAtEnd = alive;
            timer.shutdownNow();
        }

        static long now() { return System.nanoTime() / 1000000L; }
    }

    /** A chunk of speech-shaped audio. The last 30 ms stay loud on purpose: a cut there is a click. */
    static short[] chunkAudio(int chunk) {
        int n = CHUNK_MS * RATE / 1000;
        short[] out = new short[n];
        for (int i = 0; i < n; i++) {
            double t = i / (double) RATE;
            double env = 0.55;
            /* syllable envelope: a soft attack every 100 ms, held loud to the very end */
            double phase = (i % (RATE / 10)) / (double) (RATE / 10);
            env *= 0.35 + 0.65 * Math.min(1.0, phase * 12);
            double f0 = 120 + 15 * chunk;
            double v = Math.sin(2 * Math.PI * f0 * t)
                     + 0.5 * Math.sin(2 * Math.PI * 2 * f0 * t)
                     + 0.25 * Math.sin(2 * Math.PI * 3 * f0 * t);
            out[i] = (short) (env * v * 9000);
        }
        return out;
    }

    /* ---------- the old lifecycle, transcribed from MainActivity.playFileSync ---------- */

    static Tape runOld(boolean ownerStopsAtEnd) throws Exception {
        FakeDevice d = new FakeDevice();
        int gen = 0;
        int live = 0;
        for (int i = 0; i < CHUNKS; i++) {
            /* The first thing the old code did for a chunk: stop and release the previous player. */
            if (live != 0) { d.release(live, "next_chunk"); }
            gen++;
            live = gen;
            d.completionLatch = new CountDownLatch(1);
            d.start(gen, "chunk#" + i);
            if (!d.completionLatch.await(5, TimeUnit.SECONDS)) { throw new Exception("old: no completion"); }
            d.completionLatch = null;
            /* and it returned here, on the callback, without releasing */
        }
        if (ownerStopsAtEnd) { d.release(live, "owner_takes_speaker"); }
        d.shutdown();
        return d.tape;
    }

    /* ---------- the new lifecycle ---------- */

    static Tape runNew() throws Exception {
        final FakeDevice d = new FakeDevice();
        ChunkPlayer p = new ChunkPlayer(d, new ChunkPlayer.Clock() {
            public long now() { return FakeDevice.now(); }
            public void postDelayed(Runnable r, long delayMs) {
                d.timer.schedule(r, delayMs, TimeUnit.MILLISECONDS);
            }
            public void removeCallbacks(Runnable r) { }
        }, null);
        d.owner = p;
        for (int i = 0; i < CHUNKS; i++) { p.play("chunk#" + i); }
        d.shutdown();
        return d.tape;
    }

    /* ---------- measuring ---------- */

    static int maxStep(short[] s, int from, int to) {
        int m = 0;
        for (int i = Math.max(1, from); i < Math.min(to, s.length); i++) {
            m = Math.max(m, Math.abs(s[i] - s[i - 1]));
        }
        return m;
    }

    static int maxJumpAtCuts(Tape t) {
        int m = 0;
        for (int cut : t.cuts) {
            if (cut > 0 && cut < t.samples.size()) {
                m = Math.max(m, Math.abs(t.samples.get(cut - 1)));
            }
        }
        return m;
    }

    static int maxStepInside(Tape t) {
        short[] s = new short[t.samples.size()];
        for (int i = 0; i < s.length; i++) { s[i] = t.samples.get(i); }
        return maxStep(s, 0, s.length);
    }

    static void wav(String path, Tape t) throws Exception {
        short[] s = new short[t.samples.size()];
        for (int i = 0; i < s.length; i++) { s[i] = t.samples.get(i); }
        wav(path, s);
    }

    static void wav(String path, short[] s) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        int dataLen = s.length * 2;
        o.write(new byte[]{'R','I','F','F'});
        le32(o, 36 + dataLen);
        o.write(new byte[]{'W','A','V','E','f','m','t',' '});
        le32(o, 16);
        le16(o, 1);
        le16(o, 1);
        le32(o, RATE);
        le32(o, RATE * 2);
        le16(o, 2);
        le16(o, 16);
        o.write(new byte[]{'d','a','t','a'});
        le32(o, dataLen);
        for (short v : s) { le16(o, v & 0xFFFF); }
        FileOutputStream f = new FileOutputStream(path);
        f.write(o.toByteArray());
        f.close();
    }

    static void le32(ByteArrayOutputStream o, int v) {
        o.write(v & 0xFF); o.write((v >> 8) & 0xFF); o.write((v >> 16) & 0xFF); o.write((v >> 24) & 0xFF);
    }

    static void le16(ByteArrayOutputStream o, int v) { o.write(v & 0xFF); o.write((v >> 8) & 0xFF); }

    static void report(String name, Tape t) {
        int expected = CHUNKS * CHUNK_MS;
        System.out.println("run=" + name
            + " chunks=" + CHUNKS
            + " expected_ms=" + expected
            + " heard_ms=" + t.totalMs()
            + " lost_ms=" + (expected - t.totalMs())
            + " cuts=" + t.cuts.size()
            + " lost_per_cut_ms=" + t.lostMs
            + " max_jump_at_cut=" + maxJumpAtCuts(t)
            + " max_step_inside=" + maxStepInside(t)
            + " players_alive_at_end=" + t.playersAliveAtEnd);
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 0) { BUFFER_MS = Integer.parseInt(args[0]); }
        String out = args.length > 1 ? args[1] : ".";
        System.out.println("device_buffer_ms=" + BUFFER_MS + " chunk_ms=" + CHUNK_MS + " chunks=" + CHUNKS + " rate=" + RATE);
        Tape oldPlayed = runOld(false);
        Tape oldStopped = runOld(true);
        Tape fixed = runNew();
        report("old_play", oldPlayed);
        report("old_play_then_owner_stop", oldStopped);
        report("fixed", fixed);
        wav(out + "/before.wav", oldPlayed);
        wav(out + "/before_end.wav", oldStopped);
        wav(out + "/after.wav", fixed);
        /* The whole signal, with no player in the way: what the reply was supposed to sound like. */
        short[] all = new short[CHUNKS * CHUNK_MS * RATE / 1000];
        for (int c = 0; c < CHUNKS; c++) {
            short[] one = chunkAudio(c);
            System.arraycopy(one, 0, all, c * one.length, one.length);
        }
        wav(out + "/reference.wav", all);
        System.out.println("wrote " + out + "/before.wav " + out + "/before_end.wav " + out + "/after.wav " + out + "/reference.wav");
    }
}
