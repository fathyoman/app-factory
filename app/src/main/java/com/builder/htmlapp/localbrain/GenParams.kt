package com.builder.htmlapp.localbrain

/**
 * معاملات التوليد اللي المسار المصرية محتاجها، واللي الإنجن يقدر يحترمها فعلًا.
 *
 * القاعدة اللي الملف ده موجود عشانها: معامل "مقبول ومتجاهَل" أسوأ من معامل ناقص، لأن القياس الجاي
 * هيبان قابل للتكرار وهو مش قابل. فكل معامل هنا بيتقال عنه واحد من تلاتة: محترم، أو مالوش تأثير
 * (بنقولها صريح)، أو مش مدعوم وبنرفضه بخطأ واضح.
 *
 * الحقيقة من الكود الأصلي (app/src/main/cpp-llama/llama_jni.c:100-101): حلقة التوليد مبنية على
 * llama_sampler_init_greedy() بس. يعني:
 *   maxTokens   محترم، بيتبعت للحلقة كل نداء.
 *   temperature 0.0 و topK 1 مساويين للـgreedy بالظبط، فالباس الأول بيتكرر زي ما اتقاس.
 *   temperature > 0 و topK > 1 و topP مش مدعومين، ومحتاجين sampler chain في C.
 *   seed مالوش أي تأثير تحت greedy، وبنقولها بدل ما نسيبها تبان محترمة.
 *   stop مش مدعوم جوه الحلقة: الحلقة بتقف على EOG بس، فأي وقف بيتعمل بعد ما التوكنز تتصرف،
 *   وده مش وقف.
 */
data class GenParams(
    val maxTokens: Int? = null,
    val temperature: Double? = null,
    val topK: Int? = null,
    val topP: Double? = null,
    val seed: Int? = null,
    val stop: String? = null
) {

    /** المعاملات اللي الحلقة الحالية ما تقدرش تحترمها وتغيّر النتيجة فعلًا. */
    fun unsupported(): List<String> {
        val out = ArrayList<String>()
        if (temperature != null && temperature > 0.0)
            out.add("temperature=$temperature (the native loop is greedy; only 0.0 is honoured)")
        if (topK != null && topK > 1)
            out.add("top_k=$topK (the native loop is greedy; only 1 is honoured)")
        if (topP != null)
            out.add("top_p=$topP (no nucleus sampling in the native loop)")
        if (stop != null)
            out.add("stop=\"$stop\" (the loop stops on EOG only; a stop applied after generate returns is not a stop)")
        return out
    }

    /** التوكنز الفعلية: معامل صريح، وإلا اللي اتحدد وقت التحميل. الافتراضي بيرجع المحمّل زي ما هو. */
    fun maxTokensOr(loaded: Int): Int = maxTokens ?: loaded

    /** المعاملات اللي بتتقبل ومالهاش تأثير. بتتقال، مش بتتساب تبان شغالة. */
    fun inert(): List<String> {
        val out = ArrayList<String>()
        if (seed != null) out.add("seed=$seed (greedy sampling has no randomness, so the seed cannot change the output)")
        return out
    }

    companion object {
        /** الافتراضي = سلوك f96cb41 بالحرف: مفيش أي معامل بيتغيّر. */
        val DEFAULT = GenParams()

        /** الباس الأول كما اتقاس: 400 توكن، temp 0، top_k 1، seed 42. */
        fun pass1(): GenParams = GenParams(maxTokens = 400, temperature = 0.0, topK = 1, seed = 42)

        /** الباس التاني كما اتقاس: 80 توكن، temp 0.7، top_p 0.9، top_k 20. مش مدعوم حاليًا. */
        fun pass2(): GenParams = GenParams(maxTokens = 80, temperature = 0.7, topK = 20, topP = 0.9, seed = 42)
    }
}
