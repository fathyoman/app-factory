package com.builder.htmlapp.localbrain

/**
 * حارس «قيس الموديل»: القياس ده بيقيس محرك واحد، والرد بيقول أنهي واحد.
 *
 * كان [BrainBench.run] بينادي `GgufBrain.manager` مهما كان المحرك المختار. يعني لو المحرك LiteRT-LM،
 * «قيس الموديل» كان بيحمّل محرك تاني في الرام ويرجّع أرقام llama.cpp في سطر مكتوب عليه «قياس الموديل»
 * — رقم محرك مش هو اللي بيرد، ومفيش حاجة في السطر بتقول كده. والمحركين مش بيتحملوا مع بعض.
 *
 * القاعدة: لو المختار مش llama.cpp، الأمر بيرفض ويقول السبب بدل ما يقيس حاجة تانية؛ والسطر اللي
 * بيتولد دايمًا بينصّ على اسم المحرك اللي اتقاس.
 */
object BenchGate {

    /** اسم المحرك اللي القياس بيخصّه — اللي بيتكتب في أول السطر. */
    fun engineName(kind: EngineKind): String = when (kind) {
        EngineKind.GGUF -> "llama.cpp"
        EngineKind.LITERTLM -> "LiteRT-LM"
    }

    /** سبب الرفض، أو null لو القياس ينفع على المحرك ده. */
    fun refusal(kind: EngineKind): String? = when (kind) {
        EngineKind.GGUF -> null
        EngineKind.LITERTLM ->
            "القياس ده بيقيس llama.cpp (ملفات gguf) بس، والمحرك المختار LiteRT-LM. " +
                "مش هحمّل محرك تاني في الرام عشان أقيس موديل مش هو اللي بيرد. " +
                "لو عايز القياس ده، بدّل المحرك لـllama.cpp من الإعدادات."
    }
}
