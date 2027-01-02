package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * «قيس الموديل» بيقيس llama.cpp بس. العيب اللي كان: القياس كان بيعمل `GgufBrain.manager` مهما كان
 * المحرك المختار، فمحرك LiteRT-LM كان بيترجّع أرقام محرك تاني في سطر مش بيقول أنهي محرك.
 */
class BenchGateTest {

    @Test
    fun llamaCppIsTheEngineTheBenchMeasures() {
        assertNull(BenchGate.refusal(EngineKind.GGUF))
        assertEquals("llama.cpp", BenchGate.engineName(EngineKind.GGUF))
    }

    @Test
    fun litertlmIsRefusedAndTheReasonNamesBothEngines() {
        val why = BenchGate.refusal(EngineKind.LITERTLM)
        assertTrue("لازم سبب مكتوب", why != null)
        assertTrue("السبب لازم يسمّي المحرك المختار", why!!.contains("LiteRT-LM"))
        assertTrue("والسبب لازم يسمّي المحرك اللي القياس بيقيسه", why.contains("llama.cpp"))
        assertEquals("LiteRT-LM", BenchGate.engineName(EngineKind.LITERTLM))
    }

    /** السطر نفسه لازم ينص على المحرك، وإلا رقم محرك بيتقري على إنه رقم التاني. */
    @Test
    fun theLineNamesTheEngineItMeasured() {
        val m = ReplyMetrics(firstChunkMs = 120L, totalMs = 900L, chunks = 7, chars = 40, memory = null)
        val gguf = BrainBench.line(m, 500L, EngineKind.GGUF)
        assertTrue(gguf, gguf.startsWith("قياس الموديل (llama.cpp): تحميل "))
        assertTrue("الأرقام مكانها زي ما هي", gguf.contains("500 مللي"))
        assertTrue("مفيش سرعة مقاسة يعني بتقول كده", gguf.contains("السرعة مش مقاسة"))
    }
}
