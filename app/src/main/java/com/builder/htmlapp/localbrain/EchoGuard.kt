package com.builder.htmlapp.localbrain

/**
 * حارس الترديد: الموديل الصغير أحيانًا يرد بنفس السؤال بدل ما يجاوب. الحارس ده بيمسك الحالة دي
 * ويسلّمها للخطة اللي بعدها، ومش بيدخل في أي إجابة حقيقية.
 *
 * ليه ٤٠ توكن: الإجابة القصيرة هي اللي بتتردّد (السؤال نفسه قصير)، والإجابة الطويلة الحقيقية
 * نسبة تشابهها بالسؤال منخفضة أصلًا، فمفيش داعي ندفع تمن المقارنة.
 *
 * الحارس كله بيانات ومقارنة نصوص، مش جزء من البرومبت، ومحتاجش موديل عشان يتجرب.
 */
object EchoGuard {

    /** أقل من كده يعتبر إجابة قصيرة ممكن تتردّد. */
    const val SHORT_TOKENS = 40

    /** تشابه difflib فوق الرقم ده = ترديد. */
    const val THRESHOLD = 0.8

    /** ينضّف النص للمقارنة: يشيل «الإجابة:» من الأول و[end of text] من الآخر، ويحوّل الترقيم لمسافات. */
    fun clean(raw: String?): String {
        if (raw == null) return ""
        var s = raw.trim()
        s = s.replace(Regex("(?s)\\[\\s*end of text\\s*]\\s*$"), "")
        s = s.replace(Regex("^\\s*[*_«\"]*\\s*الإجابة\\s*[*_»\"]*\\s*[:：]\\s*"), "")
        s = s.replace(Regex("^\\s*[*_«\"]+"), "").replace(Regex("[*_»\"]+\\s*$"), "")
        s = s.replace(Regex("[\\p{Punct}\\p{IsArabic}&&[^\\p{IsAlphabetic}]]+"), " ")
        s = s.replace(Regex("[\\u060C\\u061B\\u061F\\u066B\\u066C\\u06D4]+"), " ")
        s = s.replace(Regex("\\s+"), " ")
        /* نفس تطبيع العربي في BrainWalk: «الإخلاص» و«الاخلاص» و«الاخلاص» كلمة واحدة. */
        val out = StringBuilder(s.length)
        for (ch in s.trim().lowercase()) {
            out.append(when (ch) {
                'أ', 'إ', 'آ' -> 'ا'
                'ى' -> 'ي'
                'ة' -> 'ه'
                'ؤ' -> 'و'
                'ئ' -> 'ي'
                else -> ch
            })
        }
        return out.toString().trim()
    }

    /** عدد الكلمات. تقريب كافٍ: التوكنات في العربية قريبة من الكلمات. */
    fun tokens(raw: String?): Int = clean(raw).split(" ").count { it.isNotEmpty() }

    /**
     * نسبة difflib.SequenceMatcher.ratio: 2*M/T، وM هو أطول تطابق مشترك (LCS) بين النصين.
     * الفرق الوحيد عن بايثون إن بايثون بيحسب أطول بلوك متطابق recursively، وLCS بيدي نفس النتيجة
     * أو أعلى بقليل في الحالات النادرة، وده في اتجاه الحماية (يمسك الترديد مش يسيبه).
     */
    fun similarity(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val n = a.length; val m = b.length
        var prev = IntArray(m + 1); var cur = IntArray(m + 1)
        for (i in 1..n) {
            for (j in 1..m) {
                cur[j] = if (a[i - 1] == b[j - 1]) prev[j - 1] + 1 else maxOf(prev[j], cur[j - 1])
            }
            val t = prev; prev = cur; cur = t
            java.util.Arrays.fill(cur, 0)
        }
        return 2.0 * prev[m] / (n + m)
    }

    /** هل الرد ده ترديد للسؤال؟ الإجابة الطويلة مبتتفحصش خالص. */
    fun isEcho(question: String, answer: String?): Boolean {
        if (answer == null) return false
        if (tokens(answer) >= SHORT_TOKENS) return false
        val q = clean(question); val a = clean(answer)
        if (q.isEmpty() || a.isEmpty()) return false
        return similarity(q, a) >= THRESHOLD
    }

    /**
     * الخطة: الأول لو مش ترديد نمشي بيه. لو ترديد، نديله فرصة تانية واحدة (pass 2). لو التانية
     * كمان ترديد، نرجع لأفضل مقطع من الكتب ومش بنجرب تالتة. أي مسار بيرجع null معناه مفيش نص،
     * وبنسيب القرار للي بعدنا.
     */
    fun choose(question: String, pass1: String?, pass2: (() -> String?)?, excerpt: (() -> String?)?): String? {
        if (pass1 != null && pass1.isNotBlank() && !isEcho(question, pass1)) return pass1
        val second = try { pass2?.invoke() } catch (t: Throwable) { null }
        if (second != null && second.isNotBlank() && !isEcho(question, second)) return second
        return try { excerpt?.invoke() } catch (t: Throwable) { null }
    }
}
