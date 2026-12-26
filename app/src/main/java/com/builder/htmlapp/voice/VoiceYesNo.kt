package com.builder.htmlapp.voice

import com.builder.htmlapp.engine.wake.WakePhrase

/**
 * قراءة الجواب المنطوق على سؤال نوفا: «أيوه» ولا «لأ».
 *
 * القاعدة اللي بنتبعها (زي ما مشاريع المساعدين الصوتية بتعمل): كلمة «لأ» بتفوز على «أيوه»
 * لو الاتنين موجودين في نفس الجملة. «أيوه بس بلاش» = لأ. التأكيد بالغلط أغلى بكتير من
 * التأخير: مكالمة اتعملت مش بترجع، إنما سؤال اتعاد مش بيخسر حاجة.
 *
 * المقارنة على الكلام المطبّع (حركات وتطويل وهمزات وألف/يا/هاء) عشان المحدّد السمعي بيكتب
 * نفس الكلمة بأشكال مختلفة.
 */
object VoiceYesNo {

    enum class Answer { YES, NO, UNCLEAR }

    private val YES = normSet(
        "اه", "ايوه", "ايوا", "اكيد", "نعم", "تمام", "ماشي", "صح", "اوكي", "اوك",
        "ok", "okay", "yes", "yeah", "نفذ", "اتنفذ", "كمل", "اكمل", "يلا"
    )

    /*
     * ٢٦ ديسمبر (مراجعة): القايمة كان فيها أفعال أمر («اتصل»، «ابعت»، «افتح»…) وده كان بيخلي أي
     * أمر جديد يتقرا «أيوه» على السؤال المفتوح. الأفعال اتشالت: الجواب كلمة، والأمر جملة.
     */
    /** أطول جواب مقبول. أطول من كده جملة، مش جواب — إلا لو بدأت بكلمة جواب. */
    const val MAX_ANSWER_WORDS = 3

    private val NO = normSet(
        "لا", "لأ", "لاء", "لالا", "بلاش", "الغي", "الغاء", "الغيه", "استنى", "استناني",
        "بطل", "كفايه", "غلط", "مش", "no", "nope", "cancel", "stop", "وقف", "سيبك", "مش دلوقتي"
    )

    private fun normSet(vararg words: String): Set<String> =
        words.map { WakePhrase.normalize(it) }.filter { it.isNotEmpty() }.toSet()

    /** الجواب من جملة كاملة. UNCLEAR معناها «ما قالش آه ولا لأ»، والسؤال يفضل مفتوح. */
    fun read(text: String): Answer {
        val t = WakePhrase.normalize(text)
        if (t.isEmpty()) return Answer.UNCLEAR
        val words = t.split(' ').filter { it.isNotEmpty() }
        if (words.any { it in NO }) return Answer.NO
        if (words.any { it in YES }) return Answer.YES
        return Answer.UNCLEAR
    }

    /**
     * الجواب على سؤال تأكيد مفتوح. الفرق عن [read]: جملة طويلة مش جواب، حتى لو فيها «تمام» —
     * لأن «تمام، اتصل ببابا» أمر جديد، مش تأكيد على اللي نوفا سألت عنه.
     */
    fun readAnswer(text: String): Answer {
        val t = WakePhrase.normalize(text).trim()
        if (t.isEmpty()) return Answer.UNCLEAR
        val words = t.split(' ').filter { it.isNotEmpty() }
        /*
         * جواب قصير، أو جملة بتبدأ بكلمة جواب. «تمام، اتصل ببابا» أمر جديد مش تأكيد، و«لأ،
         * قصدي النور» تصحيح — الاتنين بادئين بكلمة جواب، فبنقراها جواب واللي بعدها بيمشي في
         * مساره.
         */
        if (words.size > MAX_ANSWER_WORDS && !startsWithAnswer(words)) return Answer.UNCLEAR
        return read(text)
    }

    /**
     * الكلمات اللي لو الجملة بدأت بيها تبقى جواب، حتى لو بعدها كلام: «لأ، قصدي النور» رفض،
     * و«أيوه اتصل» تأكيد. «تمام» و«ماشي» مش منهم — دول بيبدؤوا أوامر كتير، و«تمام، اتصل
     * ببابا» أمر جديد مش تأكيد على سؤال مفتوح.
     */
    private val ANSWER_START = normSet("ايوه", "ايوا", "اه", "آه", "نعم", "لا", "لأ", "لاء")

    private fun startsWithAnswer(words: List<String>): Boolean {
        val first = words.firstOrNull() ?: return false
        return first in ANSWER_START
    }

    /** كلمة واحدة بس (بدون سياق): نفس القاعدة، للتست والفحص السريع. */
    fun isYes(text: String): Boolean = read(text) == Answer.YES
}
