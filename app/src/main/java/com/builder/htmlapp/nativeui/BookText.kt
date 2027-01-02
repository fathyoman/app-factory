package com.builder.htmlapp.nativeui

/**
 * تطبيع النص العربي وبحثه — من غير أندرويد، عشان التست يقيسه على الكمبيوتر.
 *
 * ليه الكلام ده في ملف لوحده: نفس المنطق كان في الصفحة بالجافاسكريبت (`bkNorm`/`bkRanges`/`bkCtx`)،
 * ومكانش مقيس بحاجة. لو التطبيع اختلف بين القايمة والبحث جوه الكتاب، الكلمة اللي في الكتاب بتطلع
 * «مفيش نتيجة» — وده أسوأ عيب في قارئ: بيقول للواحد الكتاب مش فيه الكلمة وهي فيه.
 * القواعد دي هي نفس قواعد الصفحة بالحرف: التشكيل والتطويل بيتشالوا، والألف بأشكالها بتتوحّد،
 * والى والة والؤ والئ بيتوحدوا، والأرقام العربية بتتحوّل لاتينية، والقارن بيبقى lowercase.
 */
object BookText {

    /** موضع في النص الأصلي: من [start] لـ[end] غير شامل، بأرقام حروف النص زي ما هو. */
    data class Span(val start: Int, val end: Int) {
        val length: Int get() = end - start
    }

    /**
     * نافذة سياق حوالين نتيجة بحث: النص المقصوص، ومواضع الكلمات جوه النافذة (بأرقامها الجديدة)،
     * وهل اتقص من الأول أو من الآخر — عشان الواجهة تحط «…» في المكان الصح.
     */
    data class Window(val text: String, val marks: List<Span>, val head: Boolean, val tail: Boolean)

    /** نفس حد الصفحة: بعد ٨٠ موضع مفيش فايدة من التظليل، والنص كله بيبقى أخضر. */
    private const val MAX_SPANS = 80

    /** حرف واحد بعد التطبيع، أو null لو الحرف بيتشال خالص (تشكيل أو تطويل). */
    fun normCh(c: Char): Char? = when (c) {
        in '\u0610'..'\u061A', in '\u064B'..'\u065F', '\u0670', in '\u06D6'..'\u06ED', '\u0640' -> null
        '\u0623', '\u0625', '\u0622', '\u0671' -> '\u0627' // أ إ آ ٱ ← ا
        '\u0649' -> '\u064A'                               // ى ← ي
        '\u0629' -> '\u0647'                               // ة ← ه
        '\u0624' -> '\u0648'                               // ؤ ← و
        '\u0626' -> '\u064A'                               // ئ ← ي
        in '\u0660'..'\u0669' -> ('0' + (c - '\u0660'))    // ٠-٩ ← 0-9
        else -> c
    }

    /** النص اللي بيتقارن: مطبّع وحروفه صغيرة. */
    fun norm(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            val n = normCh(c)
            if (n != null) sb.append(n)
        }
        return sb.toString().lowercase()
    }

    /**
     * النص المطبع + رقم كل حرف منه في النص الأصلي.
     *
     * الخريطة هي اللي بتخلي التظليل ينزل على الكلمة الحقيقية مش على نسخة مطبعة: حرف واحد في
     * المطبع = حرف واحد في الأصل، فمفيش إزاحة.
     */
    private class Mapped(val text: String, val idx: IntArray)

    private fun map(s: String): Mapped {
        val sb = StringBuilder(s.length)
        val idx = ArrayList<Int>(s.length)
        for (i in s.indices) {
            val n = normCh(s[i])
            if (n != null) {
                sb.append(n)
                idx.add(i)
            }
        }
        return Mapped(sb.toString().lowercase(), idx.toIntArray())
    }

    /** كل مواضع كلمات الاستعلام في [text]، مدموجة ومش متداخلة، بترتيب النص. */
    fun spans(text: String, query: String): List<Span> {
        val q = norm(query)
        if (q.isEmpty() || text.isEmpty()) return emptyList()
        val m = map(text)
        val out = ArrayList<Span>()
        for (term in q.split(' ', '\t', '\n', '\r', '\u00A0').filter { it.isNotEmpty() }) {
            var from = 0
            while (true) {
                val p = m.text.indexOf(term, from)
                if (p < 0) break
                out.add(Span(m.idx[p], m.idx[p + term.length - 1] + 1))
                from = p + term.length
                if (out.size > MAX_SPANS) break
            }
        }
        out.sortBy { it.start }
        val merged = ArrayList<Span>(out.size)
        for (s in out) {
            val last = merged.lastOrNull()
            if (last != null && s.start <= last.end) {
                merged[merged.size - 1] = Span(last.start, maxOf(last.end, s.end))
            } else {
                merged.add(s)
            }
        }
        return merged
    }

    /**
     * سطر سياق حوالين النتائج: ١١٠ حرف قبل أول نتيجة و١٥٠ بعد آخرها.
     * من غير نتيجة بترجع أول ١٦٠ حرف من النص — السطر بيبقى موجود دايمًا، مش فاضي.
     */
    fun window(text: String, query: String, before: Int = 110, after: Int = 150, head: Int = 160): Window {
        val all = spans(text, query)
        if (all.isEmpty()) {
            val cut = minOf(text.length, head)
            return Window(text.substring(0, cut), emptyList(), false, cut < text.length)
        }
        val a = maxOf(0, all.first().start - before)
        val b = minOf(text.length, all.last().end + after)
        val marks = ArrayList<Span>()
        for (s in all) {
            if (s.start >= a && s.end <= b) marks.add(Span(s.start - a, s.end - a))
        }
        return Window(text.substring(a, b), marks, a > 0, b < text.length)
    }
}
