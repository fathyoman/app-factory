package com.builder.htmlapp.nativeui

import com.builder.htmlapp.localbrain.BrainModelState
import com.builder.htmlapp.localbrain.EngineKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** سطر محرك LiteRT-LM: بيقول حالته الحقيقية، ومابيدّعيش إنه شغال وهو مش المحرك المختار. */
class ModelsRowsTest {

    @Test
    fun aReadyLiteRtFileShowsAsRunningWhenItIsTheChosenEngine() {
        val row = ModelsRows.litert(EngineKind.LITERTLM, BrainModelState.READY, 100, "", "2.6 جيجا")
        assertEquals(ModelsRows.LITERT_TIER, row.tier)
        assertEquals("LiteRT-LM", row.label)
        assertTrue("مختار = المحرك المختار", row.chosen)
        assertTrue("جاهز + مختار = شغال", row.running)
        assertTrue(row.ready)
        assertFalse("مش تير في الجدول", row.managed)
    }

    @Test
    fun theSameFileIsNotRunningWhileLlamaCppIsTheChosenEngine() {
        val row = ModelsRows.litert(EngineKind.GGUF, BrainModelState.READY, 100, "", "2.6 جيجا")
        assertFalse("المحرك المختار gguf", row.running)
        assertFalse(row.chosen)
        assertTrue("الملف موجود وده حقيقي", row.ready)
    }

    @Test
    fun aMissingFileSaysSoInsteadOfLookingReady() {
        val row = ModelsRows.litert(EngineKind.LITERTLM, BrainModelState.ABSENT, 0, "", "2.6 جيجا")
        assertFalse(row.ready)
        assertFalse(row.running)
        assertTrue(row.stateText.isNotBlank())
    }
}
