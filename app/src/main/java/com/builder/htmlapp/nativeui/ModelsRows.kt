package com.builder.htmlapp.nativeui

import com.builder.htmlapp.localbrain.BrainModelState
import com.builder.htmlapp.localbrain.EngineKind

/**
 * سطور شاشة الموديلات: سطور التيّرز (gguf) وسطر محرك LiteRT-LM.
 *
 * العيب اللي كان: `NativeModels.snapshot` بيلف على `BrainPins.ALL` بس — يعني سطور gguf. لو المحرك
 * المختار LiteRT-LM، الشاشة كانت بتعرض موديلات مش بتاعت المحرك الشغال، والملف اللي المحرك بيقراه
 * فعلًا مالوش أي سطر: لا حالته ولا إنه منزّل ولا إنه شغال.
 *
 * السطر هنا من نفس مصدر المحرك ([BrainModelInstall.state])، ومابيتعاملش كتير من التيّرز: مفيش
 * «اختار» ولا «امسح» بتاع `BrainPins` على تير مش في الجدول.
 */
object ModelsRows {

    /** معرّف سطر LiteRT-LM. مش تير في `BrainPins`، فمابيتنادى عليه `byTier`. */
    const val LITERT_TIER = "litertlm"

    fun litert(
        engine: EngineKind,
        state: BrainModelState?,
        percent: Int,
        reason: String,
        sizeText: String
    ): NativeModels.Row {
        val ready = state == BrainModelState.READY
        return NativeModels.Row(
            tier = LITERT_TIER,
            label = "LiteRT-LM",
            sizeText = sizeText,
            ramText = "—",
            stateText = if (state == null) "مش معروف" else ModelRowText.state(state, percent, reason),
            percent = percent,
            ready = ready,
            downloading = state == BrainModelState.DOWNLOADING,
            /* «مختار» معناه المحرك المختار دلوقت، مش تير في الخطة. */
            chosen = engine == EngineKind.LITERTLM,
            /* «شغال» بس لو المحرك المختار LiteRT وملفه جاهز — نفس شرط المحرك نفسه. */
            running = engine == EngineKind.LITERTLM && ready,
            fitsRam = true,
            managed = false
        )
    }
}
