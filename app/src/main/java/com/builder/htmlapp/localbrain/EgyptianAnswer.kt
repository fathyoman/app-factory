package com.builder.htmlapp.localbrain

/**
 * مسار الإجابة المصرية: تفكير الأول وبعده سطر واحد فيه «الإجابة:». كل حاجة هنا بيانات ومنطق،
 * والموديل بيتنادى من بره عن طريق لامبدا، فالمسار كله يتجرب من غير إنجن.
 *
 * الفلاج [ENABLED] مقفول: مع إنه مقفول [answer] بترجع null، والتطبيق بيتصرف زي ما هو النهاردة
 * بالحرف. اللي ناقص واللي متأكدش منه مكتوب تحت في [NOT_WIRED].
 */
object EgyptianAnswer {

    /** مقفول لحد ما يتقاس على تليفون. مع إنه مقفول المسار ده مش بيفتح بقّه. */
    const val ENABLED = false

    /** الباس الأول: G، حرفيًا كما اتقاس 9/12 مع 2 ترديد. */
    const val PASS1_SYSTEM = "انت مساعد مصري. قبل أي إجابة فكر بالتفصيل. " +
        "اكتب الإجابة بالعامية المصرية وممنوع تعيد السؤال. " +
        "وفي الآخر سطر واحد بس يبدأ بـ «الإجابة:» وفيه الجواب النهائي."

    /** الباس التاني، بس لما الأول ما يطلعش سطر إجابة. */
    const val PASS2_SYSTEM = "انت مساعد مصري بترد بالمصري، وبترد على قد السؤال من غير رغي."
    const val PASS2_SUFFIX = " /no_think"

    /**
     * هل الباس التاني متاح على الجهاز؟ لأ: حلقة التوليد greedy، والباس التاني محتاج sampler chain
     * الإنجن مش عنده. السلم بيتقرا والحلقة دي مقفولة.
     */
    const val PASS2_AVAILABLE = false

    const val PASS1_MAX_TOKENS = 400
    const val PASS2_MAX_TOKENS = 80
    const val SEED = 42

    /**
     * اللي مش متوصل، ومش هنقول إنه شغال: الموديل الحالي في GgufEngine.generate مش بياخد
     * temperature ولا top_k ولا seed، وmaxTokens بيتحدد وقت التحميل. يعني temp 0 وtop_k 1 وseed 42
     * وn_predict 400 مش ممكنين من غير توسيع واجهة الإنجن. ده الجزء اللي محتاج تليفون/إنجن عشان
     * يتأكد، ومش بيتدّعي هنا.
     */
    /**
     * اللي لسه مش متوصل، بعد ما اتقرأ الكود الأصلي: حلقة التوليد في llama_jni.c:100-101 مبنية على
     * greedy بس. فالباس الأول (temp 0، top_k 1، seed 42) هو هو greedy ويتكرر زي ما اتقاس. الباس
     * التاني (temp 0.7، top_p 0.9، top_k 20) مش ممكن من غير sampler chain في C. والوقف على سطر
     * «الإجابة:» مش ممكن جوه الحلقة، فالسقف 400 بيفضل والاستخراج بعد ما ترجع. GenParams بيرفض
     * أي معامل مش مدعوم بدل ما يقبله ويتجاهله.
     */
    const val NOT_WIRED = "pass 2 sampling (temp 0.7, top_p 0.9, top_k 20) needs a sampler chain in " +
        "llama_jni.c; early stop on the finished الإجابة: line needs the stop inside the decode loop, " +
        "so the 400 cap stands and extraction happens after the fact"

    /**
     * الجملة اللي مينفعش حد يقراها غلط: الباس الأول هو هو اللي الموبايل بيعمله النهاردة (greedy)،
     * والباس التاني مش موجود على الموبايل أصلًا. فأي رقم فيه إجابة من الباس التاني هو رقم عن حاجة
     * تانية مش عن التطبيق ده.
     */
    const val PASS2_DOES_NOT_EXIST_ON_DEVICE =
        "pass 1 is greedy and reproducible on the device; pass 2 needs a sampler chain that does not " +
            "exist yet, so any figure that includes a pass-2 answer describes something other than this app"

    /** آخر تطابق لسطر «الإجابة: …»، مش الأول: الموديل ممكن يكتبها في التفكير كمان. */
    private val ANSWER_LINE = Regex("الإجابة\\s*:\\s*([^\\n]+)")

    fun extractAnswer(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val m = ANSWER_LINE.findAll(raw).lastOrNull() ?: return null
        val v = m.groupValues[1].trim().trim('«', '»', '"', '*', '_', '.', '،')
        return v.ifBlank { null }
    }

    /** أول سطر غير فاضي بعد شيل أي بلوك تفكير. */
    fun firstLine(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        var s = raw
        val close = s.indexOf("</think>")
        if (close >= 0) s = s.substring(close + "</think>".length)
        s = s.replace(Regex("(?s) thinking.*?</think>"), "")
        return s.lines().map { it.trim() }.firstOrNull { it.isNotEmpty() }
    }

    /**
     * المسار كامل: باس أول، وباس تاني مرة واحدة بس في حالتين (مفيش سطر إجابة، أو الإجابة ترديد)،
     * وبعدها مقطع من الكتب. مفيش محاولة تالتة.
     */
    fun answer(
        question: String,
        enabled: Boolean = ENABLED,
        pass2Available: Boolean = PASS2_AVAILABLE,
        pass1: (system: String, user: String) -> String?,
        pass2: (system: String, user: String) -> String?,
        excerpt: () -> String?
    ): String? {
        /* الفلاج باراميتر افتراضيًا [ENABLED]، فالإنتاج مقفول زي ما هو، والمنطق نفسه يتجرب. */
        if (!enabled) return null
        val raw1 = try { pass1(PASS1_SYSTEM, question) } catch (t: Throwable) { null }
        val a1 = extractAnswer(raw1)
        if (!pass2Available) {
            /* السلم المنشور بيقول "ارميه وجرب الباس التاني"، والباس التاني مش موجود على الجهاز:
               الحلقة greedy ومحتاجة sampler chain مش موجود. فالخطوة الغير متاحة بتتقفل، والرد
               بيروح للمقطع على طول. ده مش سهو، ده السلوك اللي الجهاز يقدر ينفذه. */
            return if (a1 != null && !EchoGuard.isEcho(question, a1)) a1 else excerpt()
        }
        val second: () -> String? = {
            try { firstLine(pass2(PASS2_SYSTEM, question + PASS2_SUFFIX)) } catch (t: Throwable) { null }
        }
        if (a1 == null) {
            val a2 = second()
            return if (a2 != null && !EchoGuard.isEcho(question, a2)) a2 else excerpt()
        }
        return EchoGuard.choose(question, a1, second, excerpt)
    }
}
