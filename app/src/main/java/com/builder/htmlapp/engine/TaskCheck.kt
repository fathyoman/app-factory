package com.builder.htmlapp.engine

/**
 * Whether the task is actually done, from evidence rather than from the model's word.
 *
 * The loop used to return "خلصت: ..." whenever the model said done, which is a claim about the work
 * made by the thing that did the work. Nothing checked it against anything: not the task, not the
 * screen at the end, not the answer itself.
 *
 * This is the check that can be made with what the loop already holds - the person's request, the
 * model's final answer, and the last screen it read - and it has three outcomes, not two:
 *
 *  - **pass**: the model says it finished, with a summary, and nothing contradicts it.
 *  - **fail**: it finished without the thing the request named, or it stopped without finishing.
 *  - **stopped**: the loop stopped on purpose ("وقفت"/"اتلغت"); not a failure.
 *  - **inconclusive**: there is nothing to check against - an empty summary, a summary that says it
 *    could not do it, or a stop that is waiting for the person.
 *
 * "Inconclusive" is a real outcome and not a polite pass: the person is told the claim was not
 * checked, instead of being told it worked.
 *
 * Idea from droidpilot's harness/verify.py (MIT), rewritten for what Nova holds; no code was copied.
 */
object TaskCheck {

    enum class Outcome { PASS, FAIL, INCONCLUSIVE, STOPPED }

    /** [why] is one line for the person and for the audit log. */
    data class Verdict(val outcome: Outcome, val why: String)

    /**
     * دليل إن الفعل حصل فعلاً: اسم الفعل، هل اتنفذ، الشاشة قبله وبعده، وهل اتأكد إن الشاشة اتغيرت.
     * «خلصت» من غير دليل = INCONCLUSIVE، مش PASS.
     */
    data class ActionEvidence(
        val action: String,
        val ran: Boolean,
        val before: String = "",
        val after: String = "",
        val verified: Boolean = false
    )

    /** What a summary says when the task did not actually happen. */
    private val failureWords = listOf(
        "مش قادر", "مقدرتش", "معرفتش", "فشل", "مش لاقي", "مش عارف", "مقدر", "مستحيل"
    )

    /** A target the request names in quotes: «...» or "...". */
    private val quoted = Regex("[«\"]([^»\"]{2,80})[»\"]")

    /**
     * [result] is what the loop is about to return, [lastScreen] the last screen it read (empty when
     * it never read one).
     */
    /**
     * كلمات مابتحددش هدف: أوامر ووصلات وأسماء عامة. الهدف الحقيقي هو أطول كلمة معنى في الطلب.
     * مثال: «افتح يوتيوب وابحث عن القاهرة» → «القاهرة».
     */
    private val stopWords = setOf(
        "افتح", "اقفل", "ابحث", "ابعت", "اكتب", "اضغط", "دوس", "روح", "ادخل", "اختار", "اعمل",
        "المهمة", "التطبيق", "تطبيق", "الشاشة", "وبعدين", "بعدين", "وبعد", "على", "إلى", "الى",
        "من", "في", "عن", "مع", "ثم", "أو", "او", "ده", "دي", "اللي", "عايز", "عاوز",
        "open", "app", "then", "the", "and", "search", "type", "tap", "press", "for", "with"
    )

    /** أهم كلمة في الطلب. فاضي لو مفيش كلمة معنى (ساعتها مفيش دليل هدف، والتحقق بيفضل زي ما هو). */
    fun goalWord(task: String): String {
        val words = task.split(Regex("""[^\p{L}\p{N}]+"""))
            .map { it.trim() }
            .filter { it.length >= 4 && it.lowercase() !in stopWords }
        return words.maxByOrNull { it.length } ?: ""
    }

    /** هل الكلمة موجودة على الشاشة؟ بلا تشكيل وبلا فروق في الهمزة/الياء/التاء المربوطة. */
    fun hasGoal(screen: String, goal: String): Boolean = containsNormalized(screen, goal)

    /**
     * G-03: «القاهرة» و«القاهره» و«القاهرةِ» و«إعدادات»/«اعدادات» حاجة واحدة.
     *
     * المقارنة الحرفية كانت بترجّع FAIL («الطلب فيه … ومش موجود») على شغل سليم لمجرد اختلاف
     * تشكيل أو همزة أو تاء مربوطة. FAIL ادعاء قوي، فمايتقالش على اختلاف في الرسم.
     */
    fun containsNormalized(text: String, target: String): Boolean {
        if (target.isBlank() || text.isBlank()) return false
        return norm(text).contains(norm(target))
    }

    private fun norm(x: String): String = x
        .replace(Regex("[\u064B-\u0652\u0670]"), "")
        .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ٱ', 'ا')
        .replace('ى', 'ي').replace('ة', 'ه')
        .lowercase()

    fun judge(
        task: String,
        result: String,
        lastScreen: String,
        evidence: List<ActionEvidence> = emptyList(),
        goalWord: String = "",
        goalAfterAction: Boolean = false
    ): Verdict {
        val r = result.trim()
        if (r.startsWith("خلصت")) {
            val summary = r.substringAfter(':', "").trim()
            val target = quoted.find(task)?.groupValues?.get(1)?.trim()?.ifBlank { null }
            if (target != null && !containsNormalized(summary, target) && !containsNormalized(lastScreen, target)) {
                return Verdict(Outcome.FAIL, "الطلب فيه «$target» ومش موجود في النتيجة ولا في الشاشة")
            }
            if (summary.length < 3) {
                return Verdict(Outcome.INCONCLUSIVE, "قال خلص من غير ما يقول عمل إيه")
            }
            if (failureWords.any { summary.contains(it) }) {
                return Verdict(Outcome.INCONCLUSIVE, "ملخص الخلاص بيقول إنه ما قدرش")
            }
            /* الكلام لوحده مش دليل: لازم فعل اتنفذ واتأكد إن الشاشة اتغيرت بعده. */
            val proven = evidence.filter { it.ran && it.verified }
            if (proven.isEmpty()) {
                val ran = evidence.count { it.ran }
                val why = if (ran == 0) "قال خلص من غير ما ينفذ أي فعل"
                else "$ran فعل اتنفذ ومفيش ولا واحد اتأكد إن الشاشة اتغيرت بعده"
                return Verdict(Outcome.INCONCLUSIVE, why)
            }
            /* «كلمة الهدف ظهرت» مش دليل لو كانت على الشاشة من الأول: لازم تكون على شاشة
               اتقرأت **بعد** فعل. غير كده الحكم INCONCLUSIVE مش PASS. */
            if (goalWord.isNotEmpty() && !goalAfterAction) {
                return Verdict(Outcome.INCONCLUSIVE, "كلمة الهدف «$goalWord» ماظهرتش على الشاشة بعد أي فعل")
            }
            return Verdict(Outcome.PASS, "قال خلص، و${proven.size} فعل اتنفذ واتأكد: " + proven.joinToString("، ") { it.action })
        }
        if (r.startsWith("محتاج قرار")) return Verdict(Outcome.INCONCLUSIVE, "مستني قرار منك")
        /* ٣١ ديسمبر: الإيقاف المقصود مش فشل. «وقفت» أو «اتلغت» معناه إن الحلقة قفلت نفسها، والفشل الحقيقي بيتحسب من خطوات فشلت فعلًا (evidence) مش من كلمة في الختام. */
        if (r.startsWith("وقفت") || r.startsWith("اتلغت")) return Verdict(Outcome.STOPPED, "الحلقة وقفت قبل ما تخلص — إيقاف مقصود، مش فشل")
        return Verdict(Outcome.INCONCLUSIVE, "مفيش نتيجة تتأكد")
    }
}
