package com.builder.htmlapp.engine.tts

import java.io.File

/** Resolves every runtime input from the same model that will actually speak. */
data class TinyVocaRuntimePlan(
    val model: TtsPins.TtsModel,
    val egyptianPipeline: Boolean,
    val dialect: String?,
    val phonemizerConfig: String?
) {
    fun modelFile(baseDir: File): File {
        val onnx = model.onnx() ?: throw IllegalStateException("موديل " + model.id + " مفيهوش ملف ONNX")
        return File(TtsInstall.dirFor(baseDir, model), onnx.name)
    }

    fun configFile(baseDir: File): File? =
        phonemizerConfig?.let { File(TtsInstall.dirFor(baseDir, model), it) }

    companion object {
        @JvmStatic
        fun forModel(model: TtsPins.TtsModel): TinyVocaRuntimePlan = when (model.id) {
            TtsPins.EGYPTIAN.id -> TinyVocaRuntimePlan(model, true, null, null)
            TtsPins.LEVANTINE.id -> TinyVocaRuntimePlan(model, false, "lv", "onnx/model.json")
            TtsPins.SAUDI.id -> TinyVocaRuntimePlan(model, false, "sa", "onnx/model.json")
            else -> throw IllegalArgumentException("موديل Tiny Voca غير معروف: " + model.id)
        }
    }
}
