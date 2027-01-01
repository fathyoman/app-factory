package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** برومبت الشات الأصلي: الشخصية أولًا، وبعدها صورة نوفا عن نفسها بحد معروف. */
class NativePromptTest {

    @Test
    fun personaComesFirstAndTheSelfImageFollows() {
        val p = NativePrompt.compose("شخصية", "صورة")
        assertEquals("شخصية\n\nصورة", p)
    }

    @Test
    fun noSelfImageLeavesThePersonaAlone() {
        assertEquals("شخصية", NativePrompt.compose("شخصية", "   "))
    }

    @Test
    fun noPersonaLeavesTheSelfImage() {
        assertEquals("صورة", NativePrompt.compose("", "صورة"))
    }

    @Test
    fun theSelfImageIsCutAtTheCap() {
        val long = "ا".repeat(500)
        val p = NativePrompt.compose("شخصية", long, maxSelf = 100)
        assertTrue(p.contains("…"))
        assertFalse(p.contains("ا".repeat(101)))
    }

    @Test
    fun aShortSelfImageIsNotCut() {
        val p = NativePrompt.compose("شخصية", "قصيرة", maxSelf = 100)
        assertFalse(p.contains("…"))
        assertTrue(p.endsWith("قصيرة"))
    }
}
