package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * معاملات التوليد: الافتراضي ما بيتغيّرش، واللي الإنجن ما يقدرش يحترمه بيتقال مش بيتساب.
 * من غير موديل ومن غير إنجن.
 */
class GenParamsTest {

    @Test fun the_default_changes_nothing() {
        val d = GenParams.DEFAULT
        assertEquals(null, d.maxTokens)
        assertEquals(null, d.temperature)
        assertEquals(null, d.topK)
        assertEquals(null, d.topP)
        assertEquals(null, d.seed)
        assertEquals(null, d.stop)
        // النداء القديم اللي مبياخدش معاملات بيوصل بنفس التوكنز اللي وقت التحميل.
        assertEquals(512, d.maxTokensOr(512))
        assertEquals(0, d.unsupported().size)
        assertEquals(0, d.inert().size)
    }

    @Test fun pass1_is_honoured_by_the_greedy_loop() {
        val p = GenParams.pass1()
        assertEquals(0, p.unsupported().size)
        assertEquals(400, p.maxTokensOr(512))
        // seed بيتقبل ومالوش تأثير تحت greedy، وبيتقال.
        assertEquals(1, p.inert().size)
        assertTrue(p.inert()[0].contains("seed=42"))
    }

    /* الحلقة الأصلية بقت بتبني sampler chain، فpass2 بقى محترم. التست القديم كان بيثبت العيب. */
    @Test fun pass2_is_now_honoured_by_the_chain() {
        val p = GenParams.pass2()
        assertEquals(0, p.unsupported().size)
        val s = p.sampling()
        assertEquals(0.7f, s.temperature, 0.0001f)
        assertEquals(20, s.topK)
        assertEquals(0.9f, s.topP, 0.0001f)
        assertFalse(s.greedy)
    }

    @Test fun an_explicit_stop_reaches_the_loop_with_the_template_stops() {
        val p = GenParams(stop = "<|im_end|>")
        assertEquals(0, p.unsupported().size)
        assertEquals(listOf("<|im_end|>", "<|endoftext|>"), p.sampling(listOf("<|endoftext|>")).stop)
    }

    @Test fun a_lower_max_tokens_is_honoured_not_rejected() {
        val p = GenParams(maxTokens = 80)
        assertEquals(0, p.unsupported().size)
        assertEquals(80, p.maxTokensOr(512))
    }

    @Test fun temperature_zero_and_top_k_one_are_exactly_greedy() {
        assertFalse(GenParams(temperature = 0.0, topK = 1).unsupported().any { it.contains("temperature") })
        assertFalse(GenParams(temperature = 0.0, topK = 1).unsupported().any { it.contains("top_k") })
    }
}
