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

    const val PASS1_MAX_TOKENS = 400
    const val PASS2_MAX_TOKENS = 80
    const val SEED = 42

    /**
     * اللي مش متوصل، ومش هنقول إنه شغال: الموديل الحالي في GgufEngine.generate مش بياخد
     * temperature ولا top_k ولا seed، وmaxTokens بيتحدد وقت التحميل. يعني temp 0 وtop_k 1 وseed 42
     * وn_predict 400 مش ممكنين من غير توسيع واجهة الإنجن. ده الجزء اللي محتاج تليفون/إنجن عشان
     * يتأكد، ومش بيتدّعي هنا.
     */
    const val NOT_WIRED = "sampling params (temp 0, top_k 1, seed 42, n_predict 400/80) need an engine " +
        "surface that does not exist yet; early stop on the finished الإجابة: line is not wired either, " +
        "so the 400 cap stays and extraction happens after the fact"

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
        pass1: (system: String, user: String) -> String?,
        pass2: (system: String, user: String) -> String?,
        excerpt: () -> String?
    ): String? {
        /* الفلاج باراميتر افتراضيًا [ENABLED]، فالإنتاج مقفول زي ما هو، والمنطق نفسه يتجرب. */
        if (!enabled) return null
        val raw1 = try { pass1(PASS1_SYSTEM, question) } catch (t: Throwable) { null }
        val a1 = extractAnswer(raw1)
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
