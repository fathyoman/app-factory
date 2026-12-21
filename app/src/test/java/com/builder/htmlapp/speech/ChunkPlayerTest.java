package com.builder.htmlapp.speech;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * The rules of one chunk's playback, on the JVM.
 *
 * What a green run says: a chunk is released exactly once on every path (played, error, timeout,
 * cancelled, replaced), the chunk only ends after the drain that lets the device empty, and a late
 * callback from a player that was already replaced cannot end the chunk playing now.
 *
 * What it does not say: that the phone's speaker agrees. That needs a recording from the phone;
 * qa/chunk-player models the device and qa/chunk-player/measure.py compares the WAVs.
 */
public class ChunkPlayerTest {

    /** A player that does what the test tells it to, and records every release. */
    private static final class Fake implements ChunkPlayer.Device {
        final List<String> releases = Collections.synchronizedList(new ArrayList<String>());
        final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
        volatile boolean autoComplete = false;
        volatile long completeAfterMs = 5;

        public void start(final int generation, String path) {
            if (!autoComplete) { return; }
            timer.schedule(new Runnable() {
                public void run() { owner.onCompleted(generation); }
            }, completeAfterMs, TimeUnit.MILLISECONDS);
        }

        public void release(int generation, String why) {
            releases.add(generation + ":" + why);
        }

        ChunkPlayer owner;
    }

    private static final ChunkPlayer.Clock CLOCK = new ChunkPlayer.Clock() {
        final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
        public long now() { return System.nanoTime() / 1000000L; }
        public void postDelayed(Runnable r, long delayMs) { timer.schedule(r, delayMs, TimeUnit.MILLISECONDS); }
        public void removeCallbacks(Runnable r) { }
    };

    @Test
    public void aPlayedChunkIsReleasedOnceAfterTheDrain() throws Exception {
        Fake d = new Fake();
        d.autoComplete = true;
        ChunkPlayer p = new ChunkPlayer(d, CLOCK, null, 60, 2000);
        d.owner = p;
        long t0 = System.currentTimeMillis();
        p.play("/tmp/chunk.wav");
        long took = System.currentTimeMillis() - t0;
        assertEquals("a chunk is released exactly once", 1, d.releases.size());
        assertTrue("released as played, not as a failure: " + d.releases, d.releases.get(0).endsWith(":played"));
        assertTrue("the chunk ended before the drain, so the device still held audio: " + took + "ms", took >= 50);
        assertFalse("no player may stay alive after a chunk", p.hasPlayer());
    }

    @Test
    public void anErrorReleasesThePlayer() throws Exception {
        final Fake d = new Fake();
        final ChunkPlayer p = new ChunkPlayer(d, CLOCK, null, 60, 2000);
        d.owner = p;
        Thread t = new Thread(new Runnable() {
            public void run() {
                try { p.play("/tmp/chunk.wav"); } catch (Exception expected) { }
            }
        });
        t.start();
        Thread.sleep(30);
        p.onError(p.generation(), "what=1 extra=-1004");
        t.join(2000);
        assertEquals("a failed chunk still releases its player", 1, d.releases.size());
        assertFalse(p.hasPlayer());
    }

    @Test
    public void aChunkThatNeverEndsTimesOutAndIsReleased() throws Exception {
        Fake d = new Fake();
        ChunkPlayer p = new ChunkPlayer(d, CLOCK, null, 60, 150);
        d.owner = p;
        try {
            p.play("/tmp/chunk.wav");
            fail("a chunk that never completed must not be reported as played");
        } catch (Exception expected) {
            assertTrue(expected.getMessage().contains("timeout"));
        }
        assertEquals(1, d.releases.size());
        assertFalse(p.hasPlayer());
    }

    @Test
    public void aLateCompletionCannotEndTheChunkPlayingNow() throws Exception {
        final Fake d = new Fake();
        final ChunkPlayer p = new ChunkPlayer(d, CLOCK, null, 40, 2000);
        d.owner = p;
        Thread first = new Thread(new Runnable() {
            public void run() { try { p.play("/tmp/one.wav"); } catch (Exception ignored) { } }
        });
        first.start();
        Thread.sleep(20);
        final int oldGeneration = p.generation();
        p.cancel("replaced");
        first.join(2000);
        Thread second = new Thread(new Runnable() {
            public void run() { try { p.play("/tmp/two.wav"); } catch (Exception ignored) { } }
        });
        second.start();
        Thread.sleep(20);
        /* The replaced player finishes late: it must not end the chunk that is playing now. */
        p.onCompleted(oldGeneration);
        Thread.sleep(30);
        assertTrue("the new chunk is still playing after a stale completion", second.isAlive());
        p.onCompleted(p.generation());
        second.join(2000);
        assertFalse(second.isAlive());
    }

    @Test
    public void cancelUnblocksTheWaiterAndReleasesOnce() throws Exception {
        final Fake d = new Fake();
        final ChunkPlayer p = new ChunkPlayer(d, CLOCK, null, 40, 5000);
        d.owner = p;
        final Exception[] thrown = new Exception[1];
        Thread t = new Thread(new Runnable() {
            public void run() { try { p.play("/tmp/chunk.wav"); } catch (Exception e) { thrown[0] = e; } }
        });
        t.start();
        Thread.sleep(30);
        p.cancel("stop");
        t.join(2000);
        assertFalse("cancel must not leave the caller waiting", t.isAlive());
        assertTrue("cancel is reported to the caller", thrown[0] != null);
        assertEquals(1, d.releases.size());
        assertFalse(p.hasPlayer());
    }

    @Test
    public void releasingTheSameGenerationTwiceDoesNothing() throws Exception {
        Fake d = new Fake();
        d.autoComplete = true;
        ChunkPlayer p = new ChunkPlayer(d, CLOCK, null, 20, 2000);
        d.owner = p;
        p.play("/tmp/chunk.wav");
        p.cancel("stop");
        assertEquals("the player was released more than once", 1, d.releases.size());
    }
}
