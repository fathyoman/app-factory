package com.builder.htmlapp.speech;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

/**
 * The speech chain under JUnit, so CI runs the same scenarios that {@code java
 * SpeechChainScenarios.java} prints locally.
 *
 * These are JVM tests of the ordering rules only: no MediaPlayer, no network, no phone. A green run
 * here says the chain cannot double-finish a request, cannot let a stale callback move a newer
 * request, cannot play two chunks at once, and does not re-read a reply after a mid-reply failure.
 * It says nothing about whether the "noise at the end" is gone; that needs the device.
 */
public class SpeechChainTest {

    private static void run(Runnable scenario) {
        int before = SpeechChainScenarios.failureCount();
        scenario.run();
        assertEquals("scenario reported a failed check", before, SpeechChainScenarios.failureCount());
    }

    @Test public void oneChunkFinishesOnce() { run(SpeechChainScenarios::oneChunk); }

    @Test public void fiveChunksPlayInOrder() { run(SpeechChainScenarios::fiveChunks); }

    @Test public void twelveChunksPlayInOrder() { run(SpeechChainScenarios::twelveChunks); }

    @Test public void cancelStopsTheChainOnce() { run(SpeechChainScenarios::cancelWhilePlaying); }

    @Test public void newRequestReplacesTheOldOne() { run(SpeechChainScenarios::newRequestDuringOld); }

    @Test public void downloadFailureSpeaksOnlyTheRemainder() { run(SpeechChainScenarios::downloadFailureMidway); }

    @Test public void playbackErrorSpeaksOnlyTheRemainder() { run(SpeechChainScenarios::playbackErrorMidway); }

    @Test public void timeoutSpeaksFromTheHungChunk() { run(SpeechChainScenarios::timeoutMidway); }

    @Test public void staleCallbacksAreIgnored() { run(SpeechChainScenarios::staleCallbacksIgnored); }

    @Test public void chunksNeverPlayConcurrently() { run(SpeechChainScenarios::staleChunkIndexIgnored); }

    @Test public void emptyTextStillFinishes() { run(SpeechChainScenarios::emptyText); }

    @Test public void fallbackFailureEndsOnce() { run(SpeechChainScenarios::fallbackFails); }

    @Test public void stopHappensOncePerRequest() { run(SpeechChainScenarios::stopOncePerRequest); }

    @Test public void chunksAreSplitAtWordBoundaries() {
        java.util.List<String> parts = NovaSpeech.chunkText("one two three four five six seven eight nine ten", 20);
        assertEquals("one two three four", parts.get(0));
        for (String p : parts) {
            assertFalse("a chunk is never empty", p.length() == 0);
            assertFalse("a chunk never starts with a space", p.startsWith(" "));
        }
    }
}
