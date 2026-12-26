package com.builder.htmlapp.localbrain

import org.junit.Assert.*
import org.junit.Test

/**
 * The download used to live in a thread inside the Activity, so it died with the screen. These are
 * the cases the foreground service decides on: keep going, resume from the bytes already on disk,
 * or wait for the network. Each one is a state a phone actually reaches.
 */
class ModelDownloadRuleTest {

    private val expected = 2_000_000_000L

    @Test fun aPartialFileOnDiskIsResumedNotRestarted() {
        assertTrue(ModelDownloadRule.shouldStart(700_000_000L, expected, false, true))
        assertEquals(700_000_000L, ModelDownloadRule.startFrom(700_000_000L))
    }

    @Test fun nothingToDoWhenTheFileIsAlreadyComplete() {
        assertFalse(ModelDownloadRule.shouldStart(expected, expected, false, true))
        assertFalse(ModelDownloadRule.shouldStart(expected + 1, expected, false, true))
    }

    @Test fun aFreshDownloadStartsFromZero() {
        assertTrue(ModelDownloadRule.shouldStart(0L, expected, false, true))
        assertEquals(0L, ModelDownloadRule.startFrom(0L))
    }

    @Test fun noSecondWorkerWhileOneIsRunning() {
        assertFalse(ModelDownloadRule.shouldStart(100L, expected, true, true))
    }

    @Test fun offlineWaitsInsteadOfFailing() {
        assertFalse(ModelDownloadRule.shouldStart(100L, expected, false, false))
    }

    @Test fun anUnknownExpectedSizeIsNotADownload() {
        assertFalse(ModelDownloadRule.shouldStart(0L, 0L, false, true))
    }
}
