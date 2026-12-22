package com.builder.htmlapp.localbrain

import com.builder.htmlapp.engine.LlamaEngine
import com.builder.htmlapp.engine.SamplingParams
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * سلسلة التوليد كما توصل للحلقة الأصلية: القيم اللي اتطلبت، رموز الوقوف من القالب، وإعادة
 * المحاولة لما الرد يكرر نفسه. كل ده على إنجن مزيّف بيسجّل اللي وصله، فالتست بيقيس العقد
 * اللي بين الطبقة والحلقة، من غير موديل.
 */
class SamplingChainTest {

    @get:Rule val tmp = TemporaryFolder()

    /** إنجن بيحترم السلسلة: بيسجّل كل نداء ويرجّع الردود بالترتيب. */
    private class SampledFake(private val replies: List<String>) : LlamaEngine {
        val calls = ArrayList<SamplingParams>()
        private var i = 0
        override fun isAvailable() = true
        override fun honoursSampling() = true
        override fun generate(prompt: String, maxTokens: Int): String =
            throw AssertionError("the greedy call was used although this engine has a chain")
        override fun generate(prompt: String, maxTokens: Int, sampling: SamplingParams): String {
            calls.add(sampling)
            val r = replies[if (i < replies.size) i else replies.size - 1]
            i++
            return r
        }
    }

    /** إنجن من غير سلسلة: زي أي بديل، بياخد النداء القديم بس. */
    private class GreedyFake(private val reply: String) : LlamaEngine {
        var calls = 0
        override fun isAvailable() = true
        override fun generate(prompt: String, maxTokens: Int): String { calls++; return reply }
    }

    private fun model(): File = File(tmp.root, "brain.gguf").also { it.writeBytes(ByteArray(16)) }

    private fun engine(fake: LlamaEngine): GgufEngine {
        val e = GgufEngine(BrainPins.SMALL, create = { _, _, _, _ -> fake }, log = {})
        e.load(model().absolutePath, tmp.root.absolutePath, 300)
        return e
    }

    @Test fun the_engine_asks_for_the_tuned_chain() {
        val fake = SampledFake(listOf("الإخلاص تصفية القلب من كل ما سوى الله."))
        val out = engine(fake).generate(null, "ايه هو الإخلاص؟", 5_000L) {}
        assertEquals("الإخلاص تصفية القلب من كل ما سوى الله.", out)
        assertEquals(1, fake.calls.size)
        val s = fake.calls[0]
        assertEquals(0.65f, s.temperature, 0.0001f)
        assertEquals(0.90f, s.topP, 0.0001f)
        assertEquals(30, s.topK)
        assertEquals(GenTuning.DEFAULT_PENALTY.toFloat(), s.repeatPenalty, 0.0001f)
        assertEquals(GenTuning.DEFAULT_LAST_N, s.repeatLastN)
        assertFalse(s.greedy)
    }

    @Test fun the_stop_sequences_are_the_template_ones_not_a_word() {
        val fake = SampledFake(listOf("الجواب"))
        engine(fake).generate(null, "سؤال", 5_000L) {}
        val stop = fake.calls[0].stop
        assertTrue(stop.contains("<|im_end|>"))
        assertTrue(stop.contains("<|endoftext|>"))
        /* A new turn starting is also the end of this one: a small model keeps writing the next turn. */
        assertTrue(stop.contains("<|im_start|>"))
    }

    @Test fun a_repeated_reply_is_retried_once_with_a_new_seed() {
        val repeated = "الإخلاص هو تصفية القلب من كل ما سوى الله. الإخلاص هو تصفية القلب من كل ما سوى الله."
        val clean = "الإخلاص عند الجنيد إفراد الله بالقصد، وأول منازله التوبة ثم الرضا."
        val fake = SampledFake(listOf(repeated, clean))
        val e = engine(fake)
        val out = e.generate(null, "ايه هو الإخلاص؟", 5_000L) {}
        assertEquals(clean, out)
        assertEquals(2, fake.calls.size)
        assertEquals(fake.calls[0].seed + 1, fake.calls[1].seed)
        /* Same chain, different draw: the retry must not change the shape of the sampling. */
        assertEquals(fake.calls[0].temperature, fake.calls[1].temperature, 0.0001f)
        assertEquals(fake.calls[0].topP, fake.calls[1].topP, 0.0001f)
        assertTrue(e.lastRepeatRetried)
        assertFalse(e.lastRepeat.repeated)
    }

    @Test fun an_engine_without_a_chain_is_greedy_and_says_so() {
        val fake = GreedyFake("الجواب")
        val e = engine(fake)
        assertEquals("الجواب", e.generate(null, "سؤال", 5_000L) {})
        assertEquals(1, fake.calls)
        assertFalse(e.lastSamplingHonoured)
    }

    @Test fun a_second_turn_written_by_the_model_is_cut_off() {
        assertEquals("الجواب", Qwen3Prompt.clean("الجواب<|im_start|>user\nسؤال تاني"))
        assertEquals("الجواب", Qwen3Prompt.clean("الجواب<|im_end|>"))
    }

    @Test fun out_of_range_values_are_refused_by_name() {
        assertEquals(1, GenParams(temperature = -1.0).unsupported().size)
        assertEquals(1, GenParams(repeatPenalty = 0.5).unsupported().size)
        assertEquals(1, GenParams(topP = 1.5).unsupported().size)
        assertTrue(GenParams(temperature = -1.0).unsupported()[0].startsWith("temperature="))
    }

    @Test fun the_tuned_defaults_are_the_numbers_that_were_asked_for() {
        val p = GenParams.tuned()
        assertEquals(0.65, p.temperature!!, 0.0001)
        assertEquals(0.90, p.topP!!, 0.0001)
        assertEquals(30, p.topK)
        assertEquals(GenTuning.DEFAULT_PENALTY, p.repeatPenalty!!, 0.0001)
        assertEquals(GenTuning.DEFAULT_LAST_N, p.repeatLastN)
        /* الرقم اللي اتقاس على 0.6B واتطلب صريح: 1.3 على آخر 64 توكن. */
        assertEquals(1.3, GenTuning.DEFAULT_PENALTY, 0.0001)
        assertEquals(64, GenTuning.DEFAULT_LAST_N)
        assertEquals(GenParams.TUNED_N_PREDICT, 160)
        /* The reply budget stays the loaded one unless a caller asks for a different cap. */
        assertEquals(300, p.maxTokensOr(300))
        assertEquals(160, GenParams.tuned(maxTokens = 160).maxTokensOr(300))
    }
}
