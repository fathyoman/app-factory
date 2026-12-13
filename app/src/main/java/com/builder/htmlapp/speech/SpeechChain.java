package com.builder.htmlapp.speech;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The rules of one spoken reply, with no Android types in it so it can be tested on the JVM.
 *
 * It owns three things and nothing else: which request owns the speaker, which chunk plays next, and
 * that a request ends exactly once. The adapter (NovaSpeech) does the downloading and the
 * MediaPlayer work; this decides the order and refuses anything that arrives late.
 *
 * Two rules matter more than the rest. A callback carrying an old request id can never move the
 * current one: every entry point checks the id first and logs the stale call instead of acting on
 * it. And a failure in the middle of a reply never re-reads the reply: it hands the fallback only
 * the chunks that were not heard, so nothing is said twice.
 */
public final class SpeechChain {

    /** What the adapter has to do. Every call may be answered later, and only once per chunk. */
    public interface Host {
        void chainDownload(int requestId, int chunkIndex, String text);
        void chainPlay(int requestId, int chunkIndex, byte[] audio);
        void chainStop(int requestId);
        void chainFallback(int requestId, int chunkIndex, String text, boolean remainder);
        void chainFinished(int requestId, boolean ok, String why);
        void chainLog(String event, int requestId, int chunkIndex, String detail);
    }

    private final Host host;
    private int nextId = 0;
    private int active = 0;
    private List<String> chunks = new ArrayList<String>();
    private int next = 0;
    private boolean playing = false;
    private int playingIndex = -1;
    private final Set<Integer> finishedIds = new HashSet<Integer>();

    public SpeechChain(Host host) {
        if (host == null) { throw new IllegalArgumentException("host"); }
        this.host = host;
    }

    public synchronized int activeRequest() { return active; }

    public synchronized boolean isFinished(int requestId) { return finishedIds.contains(requestId); }

    /** Start a reply. Returns its id; a request already speaking is stopped and closed first. */
    public synchronized int start(String text, List<String> parts) {
        int id = ++nextId;
        if (active != 0 && !finishedIds.contains(active)) {
            host.chainStop(active);
            finish(active, false, "replaced");
        }
        active = id;
        chunks = parts == null ? new ArrayList<String>() : new ArrayList<String>(parts);
        next = 0;
        playing = false;
        playingIndex = -1;
        host.chainLog("request_started", id, -1, "chunks=" + chunks.size() + " chars=" + (text == null ? 0 : text.length()));
        if (chunks.isEmpty()) { finish(id, false, "empty text"); return id; }
        host.chainDownload(id, 0, chunks.get(0));
        return id;
    }

    /** The adapter has decodable audio for a chunk. */
    public synchronized void chunkReady(int requestId, int chunkIndex, byte[] audio) {
        if (!current(requestId, "chunk_ready", chunkIndex)) { return; }
        if (chunkIndex != next) { host.chainLog("stale_chunk_index", requestId, chunkIndex, "want=" + next); return; }
        if (playing) { host.chainLog("stale_chunk_busy", requestId, chunkIndex, "playing=" + playingIndex); return; }
        if (audio == null || audio.length == 0) { failChunk(requestId, chunkIndex, "empty audio"); return; }
        playing = true;
        playingIndex = chunkIndex;
        host.chainPlay(requestId, chunkIndex, audio);
    }

    /** The adapter could not get or decode this chunk. */
    public synchronized void chunkFailed(int requestId, int chunkIndex, String why) {
        if (!current(requestId, "chunk_failed", chunkIndex)) { return; }
        failChunk(requestId, chunkIndex, why == null ? "download failed" : why);
    }

    /** The player played a chunk to its end. */
    public synchronized void chunkPlayed(int requestId, int chunkIndex) {
        if (!current(requestId, "chunk_played", chunkIndex)) { return; }
        if (!playing || chunkIndex != playingIndex) {
            host.chainLog("stale_chunk_played", requestId, chunkIndex, "playing=" + playingIndex);
            return;
        }
        playing = false;
        playingIndex = -1;
        if (chunkIndex + 1 >= chunks.size()) { finish(requestId, true, "done"); return; }
        next = chunkIndex + 1;
        host.chainDownload(requestId, next, chunks.get(next));
    }

    /** The player reported an error for this chunk. */
    public synchronized void chunkError(int requestId, int chunkIndex, String why) {
        if (!current(requestId, "chunk_error", chunkIndex)) { return; }
        failChunk(requestId, chunkIndex, why == null ? "player error" : why);
    }

    /** The chunk never finished in time. */
    public synchronized void chunkTimeout(int requestId, int chunkIndex) {
        if (!current(requestId, "chunk_timeout", chunkIndex)) { return; }
        failChunk(requestId, chunkIndex, "timeout");
    }

    /** The fallback engine finished the remainder. */
    public synchronized void fallbackDone(int requestId) {
        if (!current(requestId, "fallback_done", -1)) { return; }
        finish(requestId, true, "fallback done");
    }

    /** The fallback engine failed too. */
    public synchronized void fallbackFailed(int requestId, String why) {
        if (!current(requestId, "fallback_failed", -1)) { return; }
        finish(requestId, false, why == null ? "fallback failed" : why);
    }

    /** Stop this request, once. */
    public synchronized void cancel(int requestId, String why) {
        if (requestId == 0 || finishedIds.contains(requestId)) { return; }
        if (requestId == active) { host.chainStop(requestId); }
        finish(requestId, false, why == null ? "cancelled" : why);
    }

    public synchronized void cancelAll() {
        if (active != 0) { cancel(active, "cancelled"); }
    }

    /* ---------- the one place a reply ends ---------- */

    private void failChunk(int requestId, int chunkIndex, String why) {
        playing = false;
        playingIndex = -1;
        /* Only what was not heard: from this chunk to the end, never the whole reply again. */
        StringBuilder rest = new StringBuilder();
        for (int i = chunkIndex; i < chunks.size(); i++) {
            if (rest.length() > 0) { rest.append(' '); }
            rest.append(chunks.get(i));
        }
        String remainder = rest.toString().trim();
        host.chainLog("fallback_started", requestId, chunkIndex,
            "reason=" + why + " from=" + chunkIndex + " chars=" + remainder.length());
        if (remainder.length() == 0) { finish(requestId, false, why); return; }
        host.chainFallback(requestId, chunkIndex, remainder, chunkIndex > 0);
    }

    private boolean current(int requestId, String event, int chunkIndex) {
        if (requestId == active && !finishedIds.contains(requestId)) { return true; }
        host.chainLog("stale_" + event, requestId, chunkIndex, "active=" + active);
        return false;
    }

    private void finish(int requestId, boolean ok, String why) {
        if (finishedIds.contains(requestId)) {
            host.chainLog("finish_ignored", requestId, -1, why);
            return;
        }
        finishedIds.add(requestId);
        playing = false;
        playingIndex = -1;
        host.chainLog("request_finished", requestId, -1, (ok ? "ok:" : "failed:") + why);
        host.chainFinished(requestId, ok, why);
    }
}
