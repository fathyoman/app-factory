package com.builder.htmlapp.engine.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AsrWindowResultTest {

    /**
     * The regression this file exists for.
     *
     * A 20 s window decodes words and then the last frames are silence, so the token counter is
     * back at zero when the loop ends. The old rule in NawahAsr.decode (`emitted == 0` -> empty
     * piece) threw the words away with it. The window must keep them.
     */
    @Test fun windowThatEndsOnSilenceKeepsItsText() {
        val raw = "\u2581لم \u2581يبدو \u2581لي \u2581ذلك \u2581منطقيا \u2581بالتأكيد \u2581لم \u2581يكن \u2581عادلا"
        val p = AsrWindowResult.of(raw, -9.5, 0)
        assertNotNull("a window with words lost its text because its last frame was blank", p)
        assertEquals("لم يبدو لي ذلك منطقيا بالتأكيد لم يكن عادلا", p!!.text)
        assertEquals(0, p.tokens)
        assertTrue("confidence out of range: ${p.confidence}", p.confidence > 0.0 && p.confidence <= 1.0)
    }

    /** Silence must stay silence: nothing is invented when the window decoded no tokens. */
    @Test fun windowOfSilenceStaysEmpty() {
        assertNull(AsrWindowResult.of("", 0.0, 0))
        assertNull(AsrWindowResult.of("   ", 0.0, 0))
        assertNull(AsrWindowResult.of("\u2581 ", -1.0, 0))
    }

    @Test fun confidenceIsTheMeanTokenProbability() {
        val p = AsrWindowResult.of("\u2581باب", -2.0, 4)!!
        assertEquals(kotlin.math.exp(-0.5), p.confidence, 1e-12)
        assertEquals(4, p.tokens)
    }

    @Test fun spaceMarksAreNormalised() {
        assertEquals("a b", AsrWindowResult.text("\u0120a \u2581b"))
        assertEquals("باب دار", AsrWindowResult.text("\u2581باب  \u2581دار"))
    }
}
