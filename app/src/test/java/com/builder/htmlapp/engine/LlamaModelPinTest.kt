package com.builder.htmlapp.engine

import com.builder.htmlapp.localbrain.BrainPins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * One model definition, one place.
 *
 * The app shipped two: this path pinned Qwen2.5-1.5B while the brain screen downloaded Qwen3-0.6B, and
 * Fathy's phone report named the second while this code would have fetched the first. The test fails if
 * they ever disagree again, which is the only way that stays true after the next edit.
 */
class LlamaModelPinTest {

    @Test
    fun the_agent_path_loads_the_same_file_the_brain_tier_picks() {
        val pin = BrainPins.SMALL
        assertEquals(pin.file, LlamaModel.FILE_NAME)
        assertEquals(pin.bytes, LlamaModel.SIZE_BYTES)
        assertEquals(pin.sha256, LlamaModel.SHA256)
    }

    @Test
    fun the_old_second_pin_is_gone() {
        assertNotEquals("qwen2.5-1.5b-instruct-q4_k_m.gguf", LlamaModel.FILE_NAME)
        assertNotEquals(1_117_320_736L, LlamaModel.SIZE_BYTES)
    }

    @Test
    fun a_phone_with_two_gigabytes_free_gets_the_light_tier() {
        // Fathy's phone reported 2.1 GB free. The medium tier asks for 2.2 GB, so it must not be picked.
        val picked = BrainPins.pick(override = null, freeRamBytes = 2_100_000_000L, freeDiskBytes = 8_401_000_000L)
        /* ٣١ ديسمبر: القايمة الافتراضية بقى فيها Jais 3 (1.25 جيجا)، فبقى هو الأنسب عند ٢.١ جيجا.
           الشرط اللي التست ده اتكتب عشانه لسه قايم: المتوسط (2.2 جيجا) مايتاخدش على تليفون فيه ٢.١. */
        assertEquals(BrainPins.TIER_JAIS, picked.pin.tier)
        assertNotEquals(BrainPins.TIER_MEDIUM, picked.pin.tier)
    }
}
