package com.builder.htmlapp.voice

import com.builder.htmlapp.engine.wake.WakePhrase

/**
 * أمر «شغّلي السماع» و«اقفلي السماع» اللي فتحي بيكتبه في الشات.
 *
 * القاعدة (٢٦ ديسمبر): الأمر لازم يكون **فعل أمر + كلمة السماع**، مش كلمة واحدة من الكلام.
 * «سامعاك» لوحدها كلام، و«المايك بايظ» كلام، و«سماع» لوحدها كلمة ناقصة — التلاتة دول مايصحّش
 * يفتحوا الميك. اللي بيفتحه: «شغّلي السماع»، «افتحي المايك»، «خليكي سامعاني»، «سمعيني».
 *
 * التصنيف هنا مش في الصفحة: الصفحة بتسأل الجسر وتنادي `start()`/`stop()` بس، والتستات بتتاع
 * القواعد دي على الـJVM (`VoiceCommandTest`) زي باقي منطق الصوت.
 *
 * المقارنة على الكلام المطبّع بنفس [WakePhrase.normalize] اللي بوابة «يا نوفا» والتأكيد
 * بيستخدموه، عشان المحدّد السمعي بيكتب نفس الكلمة بأشكال مختلفة: شغّلي / شغلي، ابدأي / ابدئي /
 * ابدي، السماع / السَّماع.
 */
object VoiceCommand {

    enum class Action { START, STOP, NONE }

    /**
     * أطول جملة تتقرا أمر. الأمر جملة قصيرة؛ اللي أطول من كده كلام، وكلمة «شغّلي السماع» جواه
     * مش طلب. الستين سايبة مساحة لـ«يا نوفا» و«من فضلك» و«لو سمحتي».
     */
    const val MAX_COMMAND_CHARS = 60

    /** «شغلي» و«خليكي» و«افتحي»… فعل أمر، وبيتبعه كلمة السماع في الجملة. */
    private val START_VERBS = normSet(
        "شغل", "شغلي", "شغلو", "شغلى",
        "افتح", "افتحي", "افتحى",
        "خليك", "خليكي",
        "سمعني", "سمعيني", "اسمعني", "اسمعيني",
        "عايزك", "عاوزك", "عايزكي", "عاوزكي", "محتاجك", "محتاجكي"
    )

    /** أفعال الإيقاف. «بلاش تسمعي» إيقاف، مش طلب تشغيل. */
    private val STOP_VERBS = normSet(
        "اقفل", "اقفلي", "اقفلى", "قفل", "قفلي",
        "بطل", "بطلي", "بطلى", "بطلوا",
        "وقف", "وقفي",
        "الغي", "الغى", "الغيه",
        "كفايه", "بلاش"
    )

    /**
     * كلمات السماع نفسها. «السماعة» و«السماعات» مش منهم: دول سمّاعات وطِلبات صوت، و«شغلي
     * السماعة» طلب صوت مش طلب سماع.
     */
    private val LISTEN_WORDS = normSet(
        "سماع", "السماع", "سمع", "السمع",
        "تسمع", "تسمعي", "تسمعين", "تسمعني", "تسمعيني",
        "سامع", "سامعه", "سامعاني",
        "مايك", "المايك", "ميك", "الميك"
    )

    /** «سمعيني» لوحدها طلب سماع. معاها مفعول («سمعني أغنية») بقت طلب حاجة تانية. */
    private val BARE_START = normSet("سمعني", "سمعيني", "اسمعني", "اسمعيني")

    /** نفي قبل فعل الأمر بيلغيه: «مش شغلي السماع» مش طلب. */
    private val NEGATION = normSet("مش", "ما", "لا", "مات", "مت", "مفيش")

    private fun normSet(vararg words: String): Set<String> =
        words.map { WakePhrase.normalize(it) }.filter { it.isNotEmpty() }.toSet()

    /** «ابدأي» و«ابدئي» و«ابدا» كلهم بيطلعوا من التطبيع بأشكال مختلفة، فالبادئة هي القاعدة. */
    private fun isStartVerb(word: String): Boolean = word in START_VERBS || word.startsWith("ابد")

    fun read(text: String): Action {
        val raw = text.trim()
        if (raw.isEmpty() || raw.length > MAX_COMMAND_CHARS) return Action.NONE
        val words = WakePhrase.normalize(raw).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return Action.NONE
        /* الإيقاف الأول: «بلاش تسمعي» لازم تقفل، ومينفعش تتقري طلب تشغيل لأن فيها «تسمعي». */
        if (stops(words)) return Action.STOP
        /* نفي في أول الجملة بيقتل التشغيل: «مش عايزة تسمعي» و«لا شغلي السماع» مش أوامر. */
        if (words[0] in NEGATION) return Action.NONE
        if (starts(words)) return Action.START
        return Action.NONE
    }

    private fun stops(words: List<String>): Boolean =
        words.indices.any { i ->
            words[i] in STOP_VERBS && i + 1 < words.size && words[i + 1] in LISTEN_WORDS
        }

    private fun starts(words: List<String>): Boolean {
        for (i in words.indices) {
            if (!isStartVerb(words[i])) continue
            /* نفي قبل الفعل بيلغيه: «مش شغلي السماع». */
            if (i > 0 && words[i - 1] in NEGATION) continue
            val next = if (i + 1 < words.size) words[i + 1] else null
            if (next != null && next in LISTEN_WORDS) return true
        }
        /* «سمعيني» لوحدها (بعد شيل «يا نوفا»): طلب سماع من غير مفعول. */
        val bare = words.filter { it != "يا" && it != "نوفا" }
        return bare.size == 1 && bare[0] in BARE_START
    }
}
