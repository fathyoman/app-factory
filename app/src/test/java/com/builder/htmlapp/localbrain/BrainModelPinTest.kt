package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * البصمة اللي الموديل بيتنزّل عليها — مثبتة بالقياس من Hugging Face (٢٦ ديسمبر ٢٠٢٦)، مش من الذاكرة.
 * التست بيفشل لو حد غيّر رقم من غير ما يحدّث الدليل، أو رجّع Qwen بدل Gemma من غير ما يقول.
 */
class BrainModelPinTest {

    @Test fun pinIsGemma4E2bGpuVariant() {
        assertEquals("litert-community/gemma-4-E2B-it-litert-lm", BrainModelPin.REPO)
        assertEquals("c6a1202a829ddd234650c1adaebfa7215c935c8b", BrainModelPin.REVISION)
        assertEquals("gemma-4-E2B-it-gpu.litertlm", BrainModelPin.FILE)
        assertEquals(2_386_877_044L, BrainModelPin.BYTES)
        assertEquals("3128b3d7ac7f261fce24d69fb25f1c6138be9abda54f54d6693c759564121396", BrainModelPin.SHA256)
    }

    @Test fun urlIsTheRevisionedHuggingFaceResolve() {
        assertEquals(
            "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/" +
                "c6a1202a829ddd234650c1adaebfa7215c935c8b/gemma-4-E2B-it-gpu.litertlm",
            BrainModelPin.url()
        )
    }

    @Test fun sizeMatchesOnlyThePinnedSize() {
        assertTrue(BrainModelPin.sizeMatches(BrainModelPin.BYTES))
        assertFalse(BrainModelPin.sizeMatches(BrainModelPin.BYTES - 1))
        assertFalse(BrainModelPin.sizeMatches(BrainModelPin.LEGACY_BYTES))
    }

    @Test fun theOldModelIsRecognisedAsLegacyNotAsMissing() {
        assertTrue(BrainModelPin.isLegacy(BrainModelPin.LEGACY_BYTES, BrainModelPin.LEGACY_FILE))
        assertFalse(BrainModelPin.isLegacy(BrainModelPin.BYTES, BrainModelPin.FILE))
    }

    @Test fun theFileCheckUsesThePinNotACopiedNumber() {
        assertEquals(BrainModelPin.BYTES, ModelFileCheck.KNOWN_MODEL_BYTES)
        assertEquals(BrainModelPin.FILE, LocalBrain.MODEL_NAME)
    }
}
