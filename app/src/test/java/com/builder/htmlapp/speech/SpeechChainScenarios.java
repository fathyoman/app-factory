package com.builder.htmlapp.speech;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The speech chain's scenarios, written as plain Java so they run without Android and without
 * JUnit: {@code java SpeechChainScenarios.java} prints one line per check. SpeechChainTest calls the
 * same methods under JUnit in CI.
 *
 * What this proves: the order of the chain, that a request ends exactly once, that a late callback
 * from an old request cannot move a new one, that two chunks never play at once, and that a failure
 * in the middle speaks only the remainder instead of the whole reply again.
 * What it does not prove: anything about MediaPlayer, the network or the phone. That needs a device.
 */
public final class SpeechChainScenarios {

    private static int failed = 0;

    /** How many checks have failed so far, so a JUnit run can assert the count did not move. */
    public static int failureCount() { return failed; }

    public static void main(String[] args) {
        oneChunk();
        fiveChunks();
        twelveChunks();
        cancelWhilePlaying();
        newRequestDuringOld();
        downloadFailureMidway();
        playbackErrorMidway();
        timeoutMidway();
        staleCallbacksIgnored();
        staleChunkIndexIgnored();
        prefetchWhilePlaying();
        emptyText();
        fallbackFails();
        stopOncePerRequest();
        System.out.println(failed == 0 ? "ALL PASS" : (failed + " FAILED"));
        if (failed != 0) { System.exit(1); }
    }

    /* ---------------- the checks ---------------- */

    static void oneChunk() {
        Fake h = new Fake();
        SpeechChain c = new SpeechChain(h); h.chain = c;
        int id = c.start("hello", parts("hello fathy"));
        eq(h.downloads.size(), 1, "one chunk: one download");
        h.ready(id, 0, mp3());
        eq(h.plays.size(), 1, "one chunk: one play");
        h.played(id, 0);
        eq(h.finished.size(), 1, "one chunk: one finish");
        eq(h.finished.get(0).ok, true, "one chunk: finished ok");
        eq(h.finished.get(0).id, id, "one chunk: finished with its own id");
    }

    static void fiveChunks() {
        Fake h = new Fake();
        SpeechChain c = new SpeechChain(h); h.chain = c;
        int id = c.start("x", parts("a", "b", "c", "d", "e"));
        eq(h.downloads.size(), 2, "five chunks: the next chunk is fetched before the first one plays");
        for (int i = 0; i < 5; i++) {
            eq(h.downloads.get(i).index, i, "five chunks: download index " + i);
            h.ready(id, i, mp3());
            eq(h.plays.size(), i + 1, "five chunks: play " + i);
            h.played(id, i);
            eq(h.downloads.size(), Math.min(i + 2, 5), "five chunks: exactly one chunk is fetched ahead after " + i);
        }
        eq(h.finished.size(), 1, "five chunks: one finish");
        eq(h.finished.get(0).ok, true, "five chunks: finished ok");
    }

    static void twelveChunks() {
        Fake h = new Fake();
        SpeechChain c = new SpeechChain(h); h.chain = c;
        String[] many = new String[12];
        for (int i = 0; i < many.length; i++) { many[i] = "part " + i; }
        int id = c.start("x", parts(many));
        for (int i = 0; i < 12; i++) { h.ready(id, i, mp3()); h.played(id, i); }
        eq(h.plays.size(), 12, "twelve chunks: all twelve played");
        eq(h.finished.size(), 1, "twelve chunks: one finish");
        eq(h.finished.get(0).ok, true, "twelve chunks: finished ok");
    }

    static void cancelWhilePlaying() {
        Fake h = new Fake();
        SpeechChain c = new SpeechChain(h); h.chain = c;
        int id = c.start("x", parts("a", "b", "c"));
        h.ready(id, 0, mp3());
        c.cancelAll();
        eq(h.stops.size(), 1, "cancel: the player is stopped once");
        eq(h.finished.size(), 1, "cancel: the request ends");
        eq(h.finished.get(0).ok, false, "cancel: ended as not ok");
        eq(h.finished.get(0).why, "cancelled", "cancel: says it was cancelled");
        h.played(id, 0);
        eq(h.downloads.size(), 2, "cancel: a late callback starts no further download");
        eq(h.finished.size(), 1, "cancel: still one finish");
    }

    static void newRequestDuringOld() {
        Fake h = new Fake();
        SpeechChain c = new SpeechChain(h); h.chain = c;
        int a = c.start("x", parts("a", "b"));
        h.ready(a, 0, mp3());
        int b = c.start("y", parts("z"));
        eq(h.stops.size(), 1, "new request: the old one is stopped");
        eq(h.finished.size(), 1, "new request: the old one is closed");
        eq(h.finished.get(0).id, a, "new request: the old id is the one closed");
        eq(h.finished.get(0).why, "replaced", "new request: says it was replaced");
        eq(c.activeRequest(), b, "new request: the new id owns the speaker");
        h.ready(a, 1, mp3());
        eq(h.plays.size(), 1, "new request: the old request cannot play after being replaced");
        h.ready(b, 0, mp3());
        h.played(b, 0);
        eq(h.finished.size(), 2, "new request: the new one finishes too");
        eq(h.finished.get(1).ok, true, "new request: the new one finished ok");
    }

    static void downloadFailureMidway() {
        Fake h = new Fake();
        SpeechChain c = new SpeechChain(h); h.chain = c;
        int id = c.start("x", parts("one", "two", "three", "four"));
        h.ready(id, 0, mp3());
        h.played(id, 0);
        h.failed(id, 1, "http 503");
        eq(h.fallbacks.size(), 1, "midway failure: one fallback");
        eq(h.fallbacks.get(0).remainder, true, "midway failure: marked as a remainder");
        eq(h.fallbacks.get(0).text, "two three four", "midway failure: speaks only what was not heard");
        eq(h.fallbacks.get(0).text.indexOf("one") < 0, true, "midway failure: the heard chunk is not repeated");
        c.fallbackDone(id);
        eq(h.finished.size(), 1, "midway failure: one finish");
        eq(h.finished.get(0).ok, true, "midway failure: reported as spoken, not as silent");
    }

    static void playbackErrorMidway() {
        Fake h = new Fake();
        SpeechChain c = new SpeechChain(h); h.chain = c;
        int id = c.start("x", parts("a", "b", "c"));
        h.ready(id, 0, mp3());
        h.error(id, 0, "what=1 extra=-1004");
        eq(h.fallbacks.size(), 1, "playback error: falls back");
        eq(h.fallbacks.get(0).text, "a b c", "playback error: the failed chunk is included, nothing before it");
        c.fallbackFailed(id, "no engine");
        eq(h.finished.size(), 1, "playback error: one finish");
        eq(h.finished.get(0).ok, false, "playback error: reported as failed when the fallback failed too");
    }

    static void timeoutMidway() {
        Fake h = new Fake();
        SpeechChain c = new SpeechChain(h); h.chain = c;
        int id = c.start("x", parts("a", "b"));
        h.ready(id, 0, mp3());
        c.chunkTimeout(id, 0);
        eq(h.fallbacks.size(), 1, "timeout: falls back");
        eq(h.fallbacks.get(0).text, "a b", "timeout: speaks from the chunk that hung");
    }

    static void staleCallbacksIgnored() {
        Fake h = new Fake();
        SpeechChain c = new SpeechChain(h); h.chain = c;
        int id = c.start("x", parts("a"));
        h.ready(id, 0, mp3());
        h.played(id, 0);
        int before = h.finished.size();
        h.played(id, 0);
        h.error(id, 0, "late");
        h.ready(id, 0, mp3());
        c.chunkTimeout(id, 0);
        c.cancelAll();
        eq(h.finished.size(), before, "stale: a finished request cannot finish again");
        eq(h.plays.size(), 1, "stale: a finished request cannot play again");
        eq(h.stops.size(), 0, "stale: nothing is stopped for a request that already ended");
    }

    static void staleChunkIndexIgnored() {
        Fake h = new Fake();
        SpeechChain c = new SpeechChain(h); h.chain = c;
        int id = c.start("x", parts("a", "b", "c"));
        h.ready(id, 0, mp3());
        h.ready(id, 1, mp3());
        eq(h.plays.size(), 1, "concurrency: a second chunk cannot start while one is playing");
        h.played(id, 0);
        eq(h.plays.size(), 2, "concurrency: the chunk that was already fetched plays next, with no wait");
        h.ready(id, 2, mp3());
        eq(h.plays.size(), 2, "concurrency: a chunk out of order is refused while another plays");
        h.played(id, 1);
        eq(h.plays.size(), 3, "concurrency: the held chunk plays when its turn comes");
    }

    /* The silence between two sentences used to be the time it took to download the next one. */
    static void prefetchWhilePlaying() {
        Fake h = new Fake();
        SpeechChain c = new SpeechChain(h); h.chain = c;
        int id = c.start("x", parts("a", "b", "c"));
        eq(h.downloads.size(), 2, "prefetch: the second chunk is fetched before the first is heard");
        eq(h.downloads.get(1).index, 1, "prefetch: it is the one after the playing chunk");
        h.ready(id, 0, mp3());
        eq(h.plays.size(), 1, "prefetch: the first chunk plays at once");
        h.ready(id, 1, mp3());
        eq(h.plays.size(), 1, "prefetch: a held chunk never interrupts the one playing");
        h.played(id, 0);
        eq(h.plays.size(), 2, "prefetch: the held chunk plays without a download wait");
        eq(h.plays.get(1).index, 1, "prefetch: it is the next chunk");
        eq(h.downloads.size(), 3, "prefetch: the chunk after it is fetched while it plays");
        eq(h.downloads.get(2).index, 2, "prefetch: that is chunk two");
        h.ready(id, 2, mp3());
        h.played(id, 1);
        h.played(id, 2);
        eq(h.finished.size(), 1, "prefetch: the reply still ends once");
        eq(h.finished.get(0).ok, true, "prefetch: and ends ok");
        eq(h.plays.size(), 3, "prefetch: every chunk was played exactly once");
    }

    static void emptyText() {
        Fake h = new Fake();
        SpeechChain c = new SpeechChain(h); h.chain = c;
        int id = c.start("", parts());
        eq(h.downloads.size(), 0, "empty: nothing is downloaded");
        eq(h.finished.size(), 1, "empty: still ends once");
        eq(h.finished.get(0).ok, false, "empty: reported as failed");
    }

    static void fallbackFails() {
        Fake h = new Fake();
        SpeechChain c = new SpeechChain(h); h.chain = c;
        int id = c.start("x", parts("a"));
        h.failed(id, 0, "offline");
        eq(h.fallbacks.get(0).remainder, false, "first chunk failing: the whole text goes to the fallback");
        c.fallbackFailed(id, "engine missing");
        eq(h.finished.size(), 1, "fallback failure: one finish");
        eq(h.finished.get(0).ok, false, "fallback failure: reported as failed");
        c.fallbackDone(id);
        eq(h.finished.size(), 1, "fallback failure: a late fallback callback cannot finish it twice");
    }

    static void stopOncePerRequest() {
        Fake h = new Fake();
        SpeechChain c = new SpeechChain(h); h.chain = c;
        int id = c.start("x", parts("a", "b"));
        h.ready(id, 0, mp3());
        c.cancel(id, "cancelled");
        c.cancel(id, "cancelled");
        c.cancelAll();
        eq(h.stops.size(), 1, "stop: a request is stopped once, however many times it is cancelled");
    }

    /* ---------------- the fake adapter ---------------- */

    static final class Rec {
        final int id, index;
        final String text, why;
        final boolean remainder;
        final boolean ok;
        Rec(int id, int index, String text, String why, boolean remainder, boolean ok) {
            this.id = id; this.index = index; this.text = text; this.why = why;
            this.remainder = remainder; this.ok = ok;
        }
    }

    static final class Fake implements SpeechChain.Host {
        final List<Rec> downloads = new ArrayList<Rec>();
        final List<Rec> plays = new ArrayList<Rec>();
        final List<Rec> stops = new ArrayList<Rec>();
        final List<Rec> fallbacks = new ArrayList<Rec>();
        final List<Rec> finished = new ArrayList<Rec>();
        final List<String> log = new ArrayList<String>();
        final Map<Integer, Integer> finishesPerRequest = new HashMap<Integer, Integer>();
        boolean inPlay = false;

        public void chainDownload(int requestId, int chunkIndex, String text) {
            downloads.add(new Rec(requestId, chunkIndex, text, "", false, true));
        }
        public void chainPlay(int requestId, int chunkIndex, byte[] audio) {
            if (inPlay) { failed++; System.out.println("FAIL: two chunks played at once"); }
            inPlay = true;
            plays.add(new Rec(requestId, chunkIndex, "", "", false, true));
        }
        public void chainStop(int requestId) {
            inPlay = false;
            stops.add(new Rec(requestId, -1, "", "", false, true));
        }
        public void chainFallback(int requestId, int chunkIndex, String text, boolean remainder) {
            inPlay = false;
            fallbacks.add(new Rec(requestId, chunkIndex, text, "", remainder, true));
        }
        public void chainFinished(int requestId, boolean ok, String why) {
            inPlay = false;
            finished.add(new Rec(requestId, -1, "", why, false, ok));
            Integer n = finishesPerRequest.get(requestId);
            finishesPerRequest.put(requestId, n == null ? 1 : n + 1);
            if (n != null) { failed++; System.out.println("FAIL: request " + requestId + " finished more than once"); }
        }
        public void chainLog(String event, int requestId, int chunkIndex, String detail) {
            log.add(event + " " + requestId + " " + chunkIndex + " " + detail);
        }

        void ready(int id, int index, byte[] audio) { chainOf(id).chunkReady(id, index, audio); }
        void played(int id, int index) { inPlay = false; chainOf(id).chunkPlayed(id, index); }
        void failed(int id, int index, String why) { chainOf(id).chunkFailed(id, index, why); }
        void error(int id, int index, String why) { chainOf(id).chunkError(id, index, why); }

        private SpeechChain chainOf(int id) { return chain; }
        SpeechChain chain;
    }

    /* ---------------- helpers ---------------- */

    static List<String> parts(String... s) {
        List<String> out = new ArrayList<String>();
        for (String x : s) { out.add(x); }
        return out;
    }

    static byte[] mp3() {
        byte[] b = new byte[1024];
        b[0] = (byte) 0xFF;
        b[1] = (byte) 0xFB;
        return b;
    }

    static void eq(Object got, Object want, String what) {
        if (got == null ? want == null : got.equals(want)) {
            System.out.println("PASS: " + what);
        } else {
            failed++;
            System.out.println("FAIL: " + what + " (expected " + want + ", got " + got + ")");
        }
    }
}
