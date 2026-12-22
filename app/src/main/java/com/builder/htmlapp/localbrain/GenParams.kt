package com.builder.htmlapp.localbrain

import com.builder.htmlapp.engine.SamplingParams

/**
 * معاملات التوليد اللي طبقة التوليد محتاجاها، واللي الإنجن يقدر يحترمها فعلًا.
 *
 * القاعدة اللي الملف ده موجود عشانها: معامل "مقبول ومتجاهَل" أسوأ من معامل ناقص، لأن القياس الجاي
 * هيبان قابل للتكرار وهو مش قابل. فكل معامل هنا بيتقال عنه واحد من تلاتة: محترم، أو مالوش تأثير
 * (بنقولها صريح)، أو قيمة غلط وبنرفضها بخطأ واضح.
 *
 * اللي اتغيّر: الحلقة الأصلية (app/src/main/cpp-llama/llama_jni.c) كانت llama_sampler_init_greedy()
 * بس، فـtemperature وtop_p وtop_k وstop كانوا بيترفضوا. بقت الحلقة بتبني sampler chain حقيقية:
 * penalties ← top_k ← top_p ← temperature ← dist، والوقوف على رموز نهاية الدور من القالب.
 * فالمعاملات دي بقت محترمة، و[unsupported] بقت بترفض القيم الغلط بس مش المعاملات نفسها.
 */
data class GenParams(
    val maxTokens: Int? = null,
    val temperature: Double? = null,
    val topK: Int? = null,
    val topP: Double? = null,
    val seed: Int? = null,
    val stop: String? = null,
    /** عقوبة التكرار على آخر [repeatLastN] توكن. 1.0 = مقفولة. */
    val repeatPenalty: Double? = null,
    /** كام توكن لفوق بتبص عقوبة التكرار. 0 = مقفولة. */
    val repeatLastN: Int? = null
) {

    /** القيم اللي الحلقة ما تقدرش تحترمها، أو اللي غلط أصلًا. دلوقتي التانية بس. */
    fun unsupported(): List<String> {
        val out = ArrayList<String>()
        if (temperature != null && temperature < 0.0)
            out.add("temperature=$temperature (must be 0.0 or more; 0.0 is greedy)")
        if (topK != null && topK < 0)
            out.add("top_k=$topK (must be 0 or more; 0 turns the cutoff off, 1 is greedy)")
        if (topP != null && (topP <= 0.0 || topP > 1.0))
            out.add("top_p=$topP (must be above 0.0 and at most 1.0)")
        if (repeatPenalty != null && repeatPenalty < 1.0)
            out.add("repeat_penalty=$repeatPenalty (must be 1.0 or more; 1.0 turns it off)")
        if (repeatLastN != null && repeatLastN < 0)
            out.add("repeat_last_n=$repeatLastN (must be 0 or more; 0 turns it off)")
        return out
    }

    /** التوكنز الفعلية: معامل صريح، وإلا اللي اتحدد وقت التحميل. الافتراضي بيرجع المحمّل زي ما هو. */
    fun maxTokensOr(loaded: Int): Int = maxTokens ?: loaded

    /**
     * المعاملات اللي بتتقبل ومالهاش تأثير في الحالة دي. بتتقال، مش بتتساب تبان شغالة.
     * الـseed بقى ليه تأثير لما فيه سحب فعلي؛ تحت greedy مفيش عشوائية فمفيش تأثير.
     */
    fun inert(): List<String> {
        val out = ArrayList<String>()
        if (seed != null && (temperature ?: 0.0) <= 0.0)
            out.add("seed=$seed (temperature is 0.0, so the loop is greedy and the seed cannot change the output)")
        return out
    }

    /**
     * الخريطة اللي بتتبعت للحلقة الأصلية. [stopTokens] هي رموز نهاية الدور اللي القالب بيمليها،
     * فبتتضاف لوقف المستخدم مش بتستبدله.
     */
    fun sampling(stopTokens: List<String> = emptyList()): SamplingParams {
        val stops = ArrayList<String>()
        stop?.takeIf { it.isNotEmpty() }?.let { stops.add(it) }
        for (s in stopTokens) if (s.isNotEmpty() && !stops.contains(s)) stops.add(s)
        return SamplingParams(
            temperature = (temperature ?: 0.0).toFloat(),
            topP = (topP ?: 1.0).toFloat(),
            topK = topK ?: 0,
            repeatPenalty = (repeatPenalty ?: 1.0).toFloat(),
            repeatLastN = repeatLastN ?: 0,
            seed = seed ?: DEFAULT_SEED,
            stop = stops
        )
    }

    /** نفس المعاملات بزرع تاني. إعادة المحاولة بعد التكرار بتستخدمه عشان تسأل سؤال تاني. */
    fun withSeed(other: Int): GenParams = copy(seed = other)

    companion object {
        /** الزرع اللي بيتحط لما مفيش زرع مطلوب. */
        const val DEFAULT_SEED = 42

        /**
         * الافتراضي = سلوك f96cb41 بالحرف: مفيش أي معامل بيتغيّر.
         * حلقة native بتقراه كـgreedy، فسلوك اللي مبيطلبش حاجة ما اتغيّرش.
         */
        val DEFAULT = GenParams()

        /** الباس الأول كما اتقاس: 400 توكن، temp 0، top_k 1، seed 42. */
        fun pass1(): GenParams = GenParams(maxTokens = 400, temperature = 0.0, topK = 1, seed = 42)

        /** الباس التاني كما اتقاس: 80 توكن، temp 0.7، top_p 0.9، top_k 20. بقى محترم. */
        fun pass2(): GenParams = GenParams(maxTokens = 80, temperature = 0.7, topK = 20, topP = 0.9, seed = 42)

        /** القيمة اللي اتجربت لـn_predict. قيم بداية مش نهائية. */
        const val TUNED_N_PREDICT = 160

        /**
         * قيم البداية اللي الحلقة بتشتغل بيها: temperature 0.65، top_p 0.90، top_k 30،
         * وعقوبة التكرار من [GenTuning] (الافتراضي 1.3 على آخر 64 توكن، مقاس على 0.6B،
         * وقابل للتغيير من الإعدادات من غير بناء).
         *
         * [maxTokens] افتراضيًا null، يعني ميزانية الرد اللي المحمّل بيحددها (زي ما كانت). القيمة
         * TUNED_N_PREDICT موجودة لللي عايز يقيّد الرد بـ160 توكن صريح.
         */
        fun tuned(maxTokens: Int? = null): GenParams = GenParams(
            maxTokens = maxTokens,
            temperature = 0.65,
            topK = 30,
            topP = 0.90,
            repeatPenalty = GenTuning.penalty,
            repeatLastN = GenTuning.lastN
        )
    }
}
