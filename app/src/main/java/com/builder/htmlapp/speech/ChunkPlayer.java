package com.builder.htmlapp.speech;

/**
 * One chunk of spoken audio: one owner, one release, one generation.
 *
 * The rule this class exists for: a player's completion callback says the last sample reached the
 * output, not that it left the speaker. Releasing there, or starting the next chunk there, throws
 * away what the device still holds. That is heard as a click and a clipped last word - the same
 * thing {@link NovaSpeech} already waits out for the phone's own engine (its waitForTail). The
 * Gemini path had no such wait: it released the player when the next chunk started, and it told the
 * page the reply was over the moment the callback fired.
 *
 * Every chunk carries a generation. A callback for an older generation is logged and dropped, so a
 * late completion from a player that was already replaced can never end the chunk playing now.
 * A chunk is released exactly once, on every path: played to its end, error, timeout, cancelled, or
 * replaced by a newer one.
 *
 * No Android types here. The player itself is behind {@link Device}, so these rules run on the JVM
 * (see qa/chunk-player and ChunkPlayerTest).
 */
public final class ChunkPlayer {

    /** What the player has to do. {@link #start} may report a failure through {@link #onError}. */
    public interface Device {
        /** Create, configure, prepare and start the chunk for this generation. */
        void start(int generation, String path);
        /** Stop and release the player of this generation. Called at most once per generation. */
        void release(int generation, String why);
    }

    /** The clock the drain and the timeout are measured on. */
    public interface Clock {
        long now();
        void postDelayed(Runnable r, long delayMs);
        void removeCallbacks(Runnable r);
    }

    /** One line per event, for the app's log. */
    public interface Log {
        void line(String event, int generation, String detail);
    }

    /**
     * How long the audio device is given to empty after the last sample was handed to it, before
     * the player is released. The codebase already measured this window on this phone: 20-200 ms
     * (voice-layer.js, outputDelay; NovaSpeech.waitForTail). 120 ms sits inside it and costs a
     * reply 120 ms between sentences, which is shorter than the pause the speaker makes anyway.
     */
    public static final long DRAIN_MS = 120;

    /** The longest one chunk may take from start to its end before it is a timeout. */
    public static final long CHUNK_TIMEOUT_MS = 30000;

    private final Device device;
    private final Clock clock;
    private final Log log;
    private final long drainMs;
    private final long timeoutMs;

    /* Everything below is guarded by this. */
    private int generation = 0;
    private int activeGeneration = 0;
    private int releasedGeneration = 0;
    private boolean finished = true;
    private boolean failed = false;
    private String why = "";
    private Runnable drain = null;

    public ChunkPlayer(Device device, Clock clock, Log log) {
        this(device, clock, log, DRAIN_MS, CHUNK_TIMEOUT_MS);
    }

    public ChunkPlayer(Device device, Clock clock, Log log, long drainMs, long timeoutMs) {
        if (device == null || clock == null) { throw new IllegalArgumentException("device/clock"); }
        this.device = device;
        this.clock = clock;
        this.log = log;
        this.drainMs = Math.max(0, drainMs);
        this.timeoutMs = Math.max(1, timeoutMs);
    }

    /** The chunk being played now, or 0. */
    public synchronized int generation() { return generation; }

    /** True when a player for the current generation is alive. */
    public synchronized boolean hasPlayer() { return activeGeneration != 0; }

    /**
     * Play one chunk and return when its audio has left the speaker. Throws when the chunk failed,
     * timed out, or was cancelled. The player is released before this returns, on every path.
     */
    public void play(String path) throws Exception {
        final int g;
        synchronized (this) {
            g = ++generation;
            activeGeneration = g;
            finished = false;
            failed = false;
            why = "";
            drain = null;
        }
        log(g, "chunk_start", "path=" + path);
        /* Outside the lock: a device that fails immediately calls onError from inside start(). */
        device.start(g, path);
        synchronized (this) {
            long until = clock.now() + timeoutMs;
            while (!finished) {
                long left = until - clock.now();
                if (left <= 0) { break; }
                try { wait(Math.min(500, left)); } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            boolean ok = finished && !failed;
            String reason = ok ? why : (finished ? why : "timeout");
            if (!ok) { finishLocked(g, false, reason.length() == 0 ? "timeout" : reason); }
            if (!ok) { throw new Exception("playback: " + reason); }
        }
    }

    /** The player says it is prepared and started. Only used to arm the watchdog. */
    public synchronized void onStarted(int g) {
        if (g != generation || finished) { stale("started", g); return; }
        log(g, "chunk_started", "");
    }

    /**
     * The player reached the end of the chunk. That is the end of the data handed to the output,
     * not the end of the sound, so the chunk ends after the drain, never here.
     */
    public synchronized void onCompleted(int g) {
        if (g != generation || finished) { stale("completed", g); return; }
        if (drain != null) { return; }
        log(g, "chunk_completed", "drain_ms=" + drainMs);
        drain = new Runnable() {
            public void run() {
                synchronized (ChunkPlayer.this) {
                    drain = null;
                    if (g != generation || finished) { stale("drained", g); return; }
                    finishLocked(g, true, "played");
                }
            }
        };
        clock.postDelayed(drain, drainMs);
    }

    /** The player failed. The chunk ends now: there is nothing left to hear. */
    public synchronized void onError(int g, String why) {
        if (g != generation || finished) { stale("error", g); return; }
        finishLocked(g, false, why == null ? "player error" : why);
    }

    /** Stop the chunk now and release its player. Safe to call when nothing is playing. */
    public synchronized void cancel(String reason) {
        int g = generation;
        generation++;
        if (drain != null) { clock.removeCallbacks(drain); drain = null; }
        if (activeGeneration != 0) {
            log(activeGeneration, "chunk_cancel", "why=" + reason);
            releaseLocked(activeGeneration, "cancelled");
        }
        if (!finished) {
            finished = true;
            failed = true;
            why = reason == null ? "cancelled" : reason;
            notifyAll();
        }
        if (g == 0) { log(0, "chunk_cancel", "why=" + reason + " idle=1"); }
    }

    /* ---------- the one place a chunk ends ---------- */

    private void finishLocked(int g, boolean ok, String reason) {
        if (g != generation) { stale("finish", g); return; }
        if (finished) { log(g, "chunk_finish_ignored", "why=" + reason); return; }
        if (drain != null) { clock.removeCallbacks(drain); drain = null; }
        /* Release first: the caller is about to start the next chunk, and two players must never
           hold the output at once. */
        releaseLocked(g, ok ? "played" : reason);
        finished = true;
        failed = !ok;
        why = reason == null ? "" : reason;
        log(g, ok ? "chunk_end" : "chunk_failed", "why=" + why);
        notifyAll();
    }

    private void releaseLocked(int g, String reason) {
        if (g == 0) { return; }
        if (g == releasedGeneration) { log(g, "chunk_release_ignored", "why=" + reason + " already=1"); return; }
        releasedGeneration = g;
        if (activeGeneration == g) { activeGeneration = 0; }
        log(g, "chunk_release", "why=" + reason);
        device.release(g, reason);
    }

    private void stale(String event, int g) {
        log(g, "chunk_stale_" + event, "current=" + generation + " finished=" + (finished ? 1 : 0));
    }

    private void log(int g, String event, String detail) {
        if (log != null) { log.line(event, g, detail); }
    }
}
