package com.builder.htmlapp.voice

import com.builder.htmlapp.engine.wake.WakePhrase

/**
 * أمر الواتساب من الكلام: «افتح واتساب ماما»، «ابعت واتساب لماما وقول لها أنا في الطريق».
 *
 * الموزّع (ArabicParser) فيه مكالمة ورسالة SMS ومنبه، ومفيهوش واتساب، وده اللي فتحي طلبه صريح:
 * الأولوية للمكالمة والواتساب. المطابقة هنا نقيّة (من غير أندرويد) عشان تتختبر، والتنفيذ في
 * [VoiceActions]، والنتيجة **مش إرسال**: شاشة الواتساب بتفتح والنص جاهز، وفتحي هو اللي يدوس
 * إرسال — نفس قاعدة «ما تبعتش بدالي» اللي باقي التطبيق ماشي عليها.
 */
object VoiceWhatsApp {

    /** [target] زي ما اتقال، و[alt] من غير لام الجر، و[body] اللي بعد «وقول». */
    data class Match(val target: String, val alt: String, val body: String)

    private val WA = setOf("واتس", "واتساب", "واتساب", "وتساب", "whatsapp", "whats", "واتسأب")
    private val VERBS = setOf("ابعت", "ابعتلي", "كلم", "كلمي", "كلملي", "رن", "رنلي", "افتح", "شغل", "روح", "وديني", "قول")
    private val NOISE = setOf("رساله", "رسالة", "مسج", "ميسدج", "على", "في", "فى", "ع", "عن", "ل", "و", "من", "مع")
    private val PRONOUNS = setOf("له", "لها", "لهم", "لي", "لينا", "لك", "لكم", "لهم", "لو", "له", "ليه")
    private val BODY_MARK = setOf("وقول", "وقوله", "وقولها", "وقولهم", "وقولي", "وقولى", "بقول", "وقله", "وقلها", "تقول", "يقول")

    fun match(text: String): Match? {
        val words = WakePhrase.normalize(text).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return null
        if (words.none { it in WA }) return null

        var body = ""
        val cut = words.indexOfFirst { it in BODY_MARK }
        val head = if (cut >= 0) words.subList(0, cut) else words
        if (cut >= 0) {
            /* «وقول لها»: الضمير جزء من القول، مش أول كلمة في الرسالة. */
            body = words.subList(cut + 1, words.size)
                .dropWhile { it in PRONOUNS }
                .joinToString(" ").trim()
        }

        val rest = head.filter { it !in WA && it !in VERBS && it !in NOISE }
        if (rest.isEmpty()) return null
        /* «لماما» = لام جر + الاسم. بنجرب الاتنين عند البحث في جهات الاتصال. */
        val first = rest[0]
        val stripped = if (first.length > 3 && first.startsWith("ل")) first.substring(1) else ""
        val target = rest.take(2).joinToString(" ")
        val alt = if (stripped.isEmpty()) "" else (listOf(stripped) + rest.drop(1)).take(2).joinToString(" ")
        return Match(target = target, alt = alt, body = body)
    }
}
