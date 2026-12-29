package com.nova.egyptian.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KemetoneCoreTest {
    @Test fun numberNormalizerUsesEgyptianForms() {
        assertEquals("أنا عندي اتنين", KemetoneNumbers.normalize("أنا عندي 2"))
    }

    @Test fun chunksStayWithinModelContext() {
        val chunks = KemetoneVoice.chunk((1..120).joinToString(" ") { "ab" }, KemetoneVoice.CONTEXT)
        assertTrue(chunks.isNotEmpty())
        assertTrue(chunks.all { it.length <= KemetoneVoice.CONTEXT - 2 })
    }

    @Test fun settingsRejectUnboundedSpeed() {
        var rejected = false
        try { EgyptianTtsSettings(speed = 1.8f) } catch (_: IllegalArgumentException) { rejected = true }
        assertTrue(rejected)
    }
}
