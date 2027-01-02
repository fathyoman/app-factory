package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * زرار «نزّل» في صف الموديل لازم ينزّل تير الصف، مش تير الخطة.
 */
class DownloadTierTest {

    private val known = setOf("small", "medium", "large")

    @Test
    fun theRequestedTierWins() {
        assertEquals("large", DownloadTier.pick("large", "small") { it in known })
    }

    @Test
    fun noRequestKeepsThePlan() {
        assertEquals("small", DownloadTier.pick(null, "small") { it in known })
        assertEquals("small", DownloadTier.pick("   ", "small") { it in known })
    }

    /** تير مش معروف مابيتنزّلش بالغلط: الخطة هي اللي بتشتغل. */
    @Test
    fun anUnknownTierFallsBackToThePlan() {
        assertEquals("medium", DownloadTier.pick("huge", "medium") { it in known })
    }
}
