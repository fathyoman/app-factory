package com.builder.htmlapp.see

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BargeInPolicyTest {
    @Test fun acceptsOnlyHighConfidenceLocalInterruptions() {
        assertTrue(BargeInPolicy.accepts(0.90f, ImmediateVoiceCommands.parse("اسكتي")))
        assertTrue(BargeInPolicy.accepts(0.80f, ImmediateVoiceCommands.parse("استني")))
        assertTrue(BargeInPolicy.accepts(0.90f, ImmediateVoiceCommands.parse("وقفي")))
        assertFalse(BargeInPolicy.accepts(0.77f, ImmediateVoiceCommands.parse("وقفي")))
        assertFalse(BargeInPolicy.accepts(0.99f, ImmediateVoiceCommands.parse("افتح واتساب")))
        assertFalse(BargeInPolicy.accepts(Float.NaN, ImmediateVoiceCommands.parse("اسكتي")))
    }
}
