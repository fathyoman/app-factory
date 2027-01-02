package com.builder.htmlapp.engine.chat

/**
 * مين بيرد، وبأي ترتيب — من كلام فا: «علشان لو حصل حاجه فى السرفر ولا حاجه الطريق القديم يشتغل
 * مايقفش».
 *
 * فالزرارين مش إما/أو صارمين، هما **ترتيب**: المصدر اللي اختاره الأول، والتاني بديل لما الأول
 * يقع، والموديل اللي على الموبايل آخر واحد. الشات مايقفش.
 *
 * اللي ممنوع إنه يبقى صامت: لما المصدر يتبدّل، الفقاعة بتقول مين رد — عشان هو يشوف بعينه أي دماغ
 * جاوبت، مش يفتكر إن البوت هو اللي رد وهو مش هو.
 *
 * الأربع حالات اللي كل واحدة ليها كلام:
 *  ١) المصدر المختار رد.
 *  ٢) ماردّش، والتاني رد (الفقاعة بتقول إن الأول ماردّش).
 *  ٣) الاتنين ماردّوا، والموديل اللي على الموبايل رد (نفس الكلام، والسبب من الأول).
 *  ٤) كلهم ماردّوا: الرسالة بتقول إيه اللي حصل، بالسبب.
 */
object ReplyPlan {

    /** نفس بادئة فشل المزوّد اللي [com.builder.htmlapp.engine.keys.MultiProviderClient] بيرجّعها. */
    const val CLOUD_FAILED = "خطأ من مزوّد النموذج: "

    enum class Brain(val raw: String, val label: String) {
        BOT("bot", "البوت"),
        CLOUD("cloud", "موديل التطبيق"),
        DEVICE("device", "الموديل اللي على الموبايل")
    }

    /** الترتيب: المختار الأول، والتاني بديل، والموبايل آخر واحد. */
    fun order(first: AnswerSource): List<Brain> = when (first) {
        AnswerSource.BOT -> listOf(Brain.BOT, Brain.CLOUD, Brain.DEVICE)
        AnswerSource.MODEL -> listOf(Brain.CLOUD, Brain.BOT, Brain.DEVICE)
    }

    /** رد المزوّد فاشل؟ (بادئة الفشل، أو نص فاضي). */
    fun cloudFailed(text: String): Boolean {
        val t = text.trim()
        return t.isEmpty() || t.startsWith(CLOUD_FAILED)
    }

    /** السبب من غير البادئة التقنية. */
    fun cloudWhy(text: String): String {
        val t = text.trim()
        return if (t.startsWith(CLOUD_FAILED)) t.removePrefix(CLOUD_FAILED).trim() else "مفيش رد من المزوّد"
    }

    /** جملة الفقاعة لما حصل تبديل: بتقول مين ماردّش ومين رد. */
    fun switchNote(failed: List<Brain>, answered: Brain): String =
        switchNote(failed, answered, emptySet())

    /**
     * نفس الجملة، ومعاها الفرق اللي كان بيضيع: دماغ ردّت **رد فاضي** مش «ماردّتش».
     *
     * البوت لما الموديل بتاعه يطلب بحث والبحث يفشل بيرجع ٢٠٠ ورد فاضي. القول وقتها إنه «ماردّاش»
     * كلام مش صح، وصاحب الجهاز بيفتكر البوت وقع وهو رد.
     */
    fun switchNote(failed: List<Brain>, answered: Brain, empty: Set<Brain>): String {
        if (failed.isEmpty()) return ""
        val who = failed.joinToString(" و") {
            if (empty.contains(it)) it.label + " رجّع رد فاضي" else it.label + " ماردّاش"
        }
        return "(" + who + "، والرد ده من " + answered.label + ")"
    }

    /**
     * الجملة الوحيدة لما مفيش رد خالص والبوت كان منهم رد فاضي.
     *
     * فقاعة فاضية أسوأ من اعتذار: السطر ده صادق (البوت رد فاضي، ومفيش بديل رد) وبيقول الخطوة
     * اللي بعده.
     */
    const val EMPTY_TURN_LINE = "البوت رجّع رد فاضي، ومفيش رد من الباقي. جرّب تسأل تاني."
}

/**
 * تنفيذ الترتيب على مصدرين شبكة (البوت وموديل التطبيق). الموديل اللي على الموبايل بيتنادى برّه
 * لأنه متدفّق وبيرسم على الشاشة، لكن ترتيبه من [ReplyPlan.order].
 *
 * كل مصدر بيرجّع نص أو null؛ والرمي بيتعامل كـnull — مصدر وقع مش سبب لوقف الشات.
 */
class ReplyRoute(
    private val bot: (String) -> String?,
    private val cloud: (String) -> String?
) {

    /** [answered] = مين رد، [failed] = اللي جرب وماردّش بالترتيب. null = الاتنين ماردّوا. */
    data class Answer(val text: String, val answered: ReplyPlan.Brain, val failed: List<ReplyPlan.Brain>)

    fun network(said: String, first: AnswerSource): Answer? {
        val failed = ArrayList<ReplyPlan.Brain>()
        for (brain in ReplyPlan.order(first)) {
            if (brain == ReplyPlan.Brain.DEVICE) break
            val text = try {
                if (brain == ReplyPlan.Brain.BOT) bot(said) else cloud(said)
            } catch (t: Throwable) {
                null
            }
            val ok = if (brain == ReplyPlan.Brain.CLOUD) {
                text != null && !ReplyPlan.cloudFailed(text)
            } else {
                !text.isNullOrBlank()
            }
            if (ok) return Answer(text!!.trim(), brain, ArrayList(failed))
            failed.add(brain)
        }
        return null
    }
}
