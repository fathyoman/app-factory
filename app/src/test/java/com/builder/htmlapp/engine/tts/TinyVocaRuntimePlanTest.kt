package com.builder.htmlapp.engine.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Proves each dialect's model, front-end dictionary, graph controls and voice IDs without ONNX. */
class TinyVocaRuntimePlanTest {

    @Test
    fun levatine_uses_its_own_graph_dictionary_and_selected_tuning() {
        val plan = TinyVocaRuntimePlan.forModel(TtsPins.LEVANTINE)
        assertEquals("tiny-voca-lv", plan.model.id)
        assertFalse(plan.egyptianPipeline)
        assertEquals("lv", plan.dialect)
        assertEquals("onnx/model.json", plan.phonemizerConfig)
        val root = File("/tmp/nova-test")
        assertTrue(plan.modelFile(root).path.replace('\\\\', '/').endsWith("/tts/tiny-voca-lv/onnx/model.onnx"))
        assertTrue(plan.configFile(root)!!.path.replace('\\\\', '/').endsWith("/tts/tiny-voca-lv/onnx/model.json"))
        assertEquals(1.06f, plan.model.speed, 0.0001f)
        assertEquals(1.15f, plan.model.pitchRange, 0.0001f)
        assertEquals("lv_female", plan.model.defaultVoice)
        assertEquals(1, plan.model.voiceValue("lv_female"))
    }

    @Test
    fun saudi_uses_its_own_graph_dictionary_and_selected_tuning() {
        val plan = TinyVocaRuntimePlan.forModel(TtsPins.SAUDI)
        assertEquals("tiny-voca-sa", plan.model.id)
        assertFalse(plan.egyptianPipeline)
        assertEquals("sa", plan.dialect)
        assertEquals("onnx/model.json", plan.phonemizerConfig)
        val root = File("/tmp/nova-test")
        assertTrue(plan.modelFile(root).path.replace('\\\\', '/').endsWith("/tts/tiny-voca-sa/onnx/model.onnx"))
        assertTrue(plan.configFile(root)!!.path.replace('\\\\', '/').endsWith("/tts/tiny-voca-sa/onnx/model.json"))
        assertEquals(1.06f, plan.model.speed, 0.0001f)
        assertEquals(1.15f, plan.model.pitchRange, 0.0001f)
        assertEquals("sacs_female", plan.model.defaultVoice)
        assertEquals(1, plan.model.voiceValue("sacs_female"))
    }

    @Test
    fun the_graph_receives_the_model_speed_and_pitch_and_rejects_foreign_voice_ids() {
        listOf(
            TtsPins.LEVANTINE to "lv_female",
            TtsPins.SAUDI to "sacs_female"
        ).forEach { (model, voiceId) ->
            var graphSpeed = -1f
            var graphPitch = -1f
            var graphVoice = -1L
            val e = TinyVocaEngine(
                model,
                object : TinyVocaEngine.Phonemizer {
                    override fun phonemize(text: String) =
                        TinyVocaEngine.Phones(longArrayOf(1L, 2L), longArrayOf(0L, 0L))
                },
                TinyVocaEngine.Runner { _, _, voice, speed, pitch ->
                    graphVoice = voice
                    graphSpeed = speed
                    graphPitch = pitch
                    floatArrayOf(0.5f, -0.5f, 0.25f, -0.25f)
                }
            )
            e.synthesize("مرحبا", voiceId)
            assertEquals(model.id + " voice index", 1L, graphVoice)
            assertEquals(model.id + " speed", 1.06f, graphSpeed, 0.0001f)
            assertEquals(model.id + " pitch", 1.15f, graphPitch, 0.0001f)

            try {
                e.synthesize("مرحبا", "arzcs_female")
                throw AssertionError(model.id + " accepted an Egyptian voice id")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message!!.contains("arzcs_female"))
                assertTrue(expected.message!!.contains(model.id))
            }
        }
    }

    @Test
    fun temporary_fallback_selects_the_installed_model_before_resolving_its_graph() {
        val actual = TinyVocaRuntimePlan.selectSpeakingModel(
            TtsPins.LEVANTINE,
            listOf(TtsPins.SAUDI, TtsPins.EGYPTIAN)
        )
        val plan = TinyVocaRuntimePlan.forModel(actual)
        assertEquals("tiny-voca-sa", actual.id)
        assertEquals("sa", plan.dialect)
        assertEquals("onnx/model.json", plan.phonemizerConfig)
        assertEquals(1.06f, plan.model.speed, 0.0001f)
        assertEquals(1.15f, plan.model.pitchRange, 0.0001f)
    }

    @Test
    fun selected_installed_voice_wins_and_missing_all_models_keeps_selected_for_error_reporting() {
        assertEquals(
            TtsPins.LEVANTINE.id,
            TinyVocaRuntimePlan.selectSpeakingModel(TtsPins.LEVANTINE, listOf(TtsPins.LEVANTINE)).id
        )
        assertEquals(
            TtsPins.LEVANTINE.id,
            TinyVocaRuntimePlan.selectSpeakingModel(TtsPins.LEVANTINE, emptyList()).id
        )
    }

    @Test
    fun egyptian_alone_uses_the_egyptian_preprocessing_pipeline() {
        val plan = TinyVocaRuntimePlan.forModel(TtsPins.EGYPTIAN)
        assertTrue(plan.egyptianPipeline)
        assertEquals(null, plan.dialect)
        assertEquals(null, plan.phonemizerConfig)
    }
}
