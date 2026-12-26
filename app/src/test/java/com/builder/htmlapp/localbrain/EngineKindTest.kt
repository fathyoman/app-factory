package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Test

/** اختيار المحرك: الافتراضي هو الشغال، وأي قيمة غريبة مابتكسرش التطبيق. */
class EngineKindTest {

    @Test fun defaultIsTheEngineThatAlreadyWorks() {
        assertEquals(EngineKind.GGUF, EngineKind.of(null))
        assertEquals(EngineKind.GGUF, EngineKind.of(""))
        assertEquals(EngineKind.GGUF, EngineKind.of("شيء مش معروف"))
    }

    @Test fun bothEnginesHaveStableIds() {
        assertEquals("gguf", EngineKind.GGUF.id)
        assertEquals("litertlm", EngineKind.LITERTLM.id)
        assertEquals(EngineKind.LITERTLM, EngineKind.of("litertlm"))
        assertEquals(EngineKind.GGUF, EngineKind.of("gguf"))
    }

    @Test fun theStoredIdRoundTrips() {
        for (k in EngineKind.entries) {
            assertEquals(k, EngineKind.of(k.id))
        }
    }

    @Test fun whitespaceIsToleratedButNotInvented() {
        assertEquals(EngineKind.LITERTLM, EngineKind.of(" litertlm "))
        assertEquals(EngineKind.GGUF, EngineKind.of(" litertlm-x "))
    }
}
