package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Test

/** «شغال دلوقتي» لازم يكون المحرك المحمّل، مش خطة الرام. */
class LiveTierTest {

    @Test
    fun noLoadedManagerMeansNothingIsRunning() {
        assertEquals("", LiveTier.of(false, "medium"))
    }

    @Test
    fun theLoadedManagersOwnTierIsTheRunningOne() {
        assertEquals("large", LiveTier.of(true, "large"))
    }
}
