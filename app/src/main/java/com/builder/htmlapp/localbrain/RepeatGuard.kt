package com.builder.htmlapp.localbrain

/**
 * كاشف التكرار، على مراحل، وكل مرحلة بترجّع سببها.
 *
 * ليه أكتر من مرحلة: العيب اللي اتقاس مش واحد. الموديل الصغير بيعمل تلات حاجات مختلفة:
 *   ١. يرد بنفس السؤال (وده اللي EchoGuard كان بيمسكه لوحده).
 *   ٢. يكرر جملة كاملة مرتين جوّه الرد نفسه، وده مش تشابه مع السؤال، فالحارس القديم كان بيعديه.
 *   ٣. يكرر مقطع من كام كلمة في النص (حلقة على مستوى المقطع)، وده بيفضل يعدي لحد ما الرد يخلص وقته.
 *   ٤. يكمّل بعد نهاية الدور ويكتب دور تاني (علامة قالب) — وده مش تكرار، ده وقوف في المكان الغلط.
 *
 * الترتيب مقصود: الأخف والأرخص الأول، وكل مرحلة بتوقف عند أول دليل. المراحل كلها بيانات ومقارنة
 * نصوص، مش جزء من البرومبت، وبتتجرّب من غير موديل.
 *
 * مفيش إجابة قصيرة بتتفحص: «تمام» أو «الجواب» مش تكرار، والإجابة القصيرة هي اللي المفروض تعدي.
 */
object RepeatGuard {

    /** أقل عدد كلمات في جملة تتحسب: أقصر من كده ممكن تتكرر طبيعي. */
    const val MIN_SENTENCE_WORDS = 4

    /** طول المقطع اللي بيتحسب تكراره. */
    const val SEGMENT_WORDS = 8

    /** كام مرة يتكرر المقطع عشان يتحسب حلقة. مرتين كفاية على ٨ كلمات. */
    const val SEGMENT_REPEATS = 2

    /** مرحلة الكشف اللي مسكت. */
    enum class Stage(val label: String) {
        NONE("clean"),
        ECHO("echo"),
        TURN_MARKER("turn-marker"),
        SENTENCE("sentence-loop"),
        SEGMENT("segment-loop")
    }

    data class Verdict(val stage: Stage, val detail: String) {
        val repeated: Boolean get() = stage != Stage.NONE
        companion object { val CLEAN = Verdict(Stage.NONE, "") }
    }

    /**
     * المراحل بالترتيب. [question] هو اللي المستخدم كتبه، و[answer] هو اللي الموديل رجّعه بعد التنضيف.
     */
    fun inspect(question: String, answer: String?): Verdict {
        val text = answer?.trim().orEmpty()
        if (text.isEmpty()) return Verdict.CLEAN

        /* ١. نفس السؤال. الحد اللي في EchoGuard (٤٠ توكن) مقصود: الإجابة الحقيقية الطويلة نسبة
           تشابهها بالسؤال منخفضة أصلًا. */
        if (EchoGuard.isEcho(question, text))
            return Verdict(Stage.ECHO, "the reply repeats the question instead of answering it")

        /* ٤. علامة دور جوّه الرد: الموديل كتب <|im_start|> أو <|im_end|> بنفسه، يعني عدّى نهاية
           دوره. الوقوف الصح هو اللي بيمنع ده، والكاشف بيسجّله لو حصل. */
        if (text.contains("<|im_start|>") || text.contains("<|im_end|>"))
            return Verdict(Stage.TURN_MARKER, "the reply carries a chat turn marker, so it ran past its turn")

        /* ٢. الجملة المتكررة مباشرة: التكرار المتباعد قد يكون لازمة شعرية/دينية مقصودة،
           لذلك لا نرفض بيتًا عاد في مقطع لاحق لمجرد أنه مطابق حرفيًا. */
        val sentences = sentences(text)
        var previousSentence = ""
        for (s in sentences) {
            val key = EchoGuard.clean(s)
            if (key.split(" ").count { it.isNotEmpty() } < MIN_SENTENCE_WORDS) {
                previousSentence = key
                continue
            }
            if (key.isNotEmpty() && key == previousSentence)
                return Verdict(Stage.SENTENCE, "the same sentence appears twice in succession: " + s.take(60))
            previousSentence = key
        }

        /* ٣. حلقة مقطع: نلتقط إعادة المقطع غير المتداخلة القريبة، لا اللازمة التي تعود بعد
           بيت/مقطع آخر. التداخل وحده لا يُحسب تكرارًا لأنه قد يظهر طبيعيًا في الكلام. */
        val words = EchoGuard.clean(text).split(" ").filter { it.isNotEmpty() }
        if (words.size >= SEGMENT_WORDS * SEGMENT_REPEATS) {
            val lastAt = HashMap<String, Int>()
            for (i in 0..words.size - SEGMENT_WORDS) {
                val key = words.subList(i, i + SEGMENT_WORDS).joinToString(" ")
                val previous = lastAt[key]
                if (previous != null) {
                    val distance = i - previous
                    if (distance >= SEGMENT_WORDS && distance <= SEGMENT_WORDS * 2)
                        return Verdict(Stage.SEGMENT, "a nearby " + SEGMENT_WORDS + "-word segment repeats: " + key.take(60))
                }
                lastAt[key] = i
            }
        }
        return Verdict.CLEAN
    }

    /** الجمل: بتتقسم على علامات الوقف والسطر الجديد، والفراغات بتتشال. */
    fun sentences(text: String): List<String> =
        text.split(Regex("[.!?؟!\\n،;]+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
}
