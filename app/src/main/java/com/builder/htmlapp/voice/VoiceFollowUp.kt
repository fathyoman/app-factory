package com.builder.htmlapp.voice

/**
 * تصحيح الكلام بدل ما تبدأ من الأول.
 *
 * فتحي قال «لأ مش ده» و«قصدي كذا» — يعني بعد ما نوفا تنفّذ حاجة، الكلام اللي بعده ممكن يكون
 * تصحيح ليها مش أمر جديد. القواعد هنا بسيطة ومقاسة، ومفيش أي حاجة فيها بتعتمد على أندرويد،
 * عشان تتختبر على الـJVM ([VoiceFollowUpTest]).
 *
 * اللي بيتعامل معاه:
 *  - «لأ مش ده» / «مش ده» / «غلط» → نوفا تسأل «أومال إيه؟» وتستنى التصحيح، مش تنفّذ حاجة.
 *  - «قصدي …» → الجزء اللي بعد «قصدي» هو الأمر الصح، بيتنفّذ على طول.
 *  - «لأ» لوحدها → إلغاء (مش تصحيح).
 * أي كلام تاني بيرجع [Action.Fresh] ويمشي على مساره العادي.
 */
object VoiceFollowUp {

    sealed class Action {
        /** جملة جديدة، مش تصحيح. */
        data class Fresh(val text: String) : Action()

        /** «لأ مش ده»: مفيش أمر جديد، نوفا تسأل عن الصح. */
        object AskWhat : Action()

        /** «قصدي …»: ده الأمر الصح. */
        data class Corrected(val text: String) : Action()
    }

    private val WRONG = listOf("مش ده", "مش كده", "مش دا", "غلط", "مش صح", "لأ مش", "لا مش")
    private val MEANT = listOf("قصدي", "اقصد", "أقصد")

    fun read(text: String, recentAction: Boolean): Action {
        val t = text.trim()
        if (!recentAction) return Action.Fresh(t)

        val meant = MEANT.firstOrNull { t.startsWith(it) || t.contains(" " + it) }
        if (meant != null) {
            val rest = t.substringAfter(meant).trim().trimStart('،', ',', ':', ' ')
            if (rest.length >= 3) return Action.Corrected(rest)
            return Action.AskWhat
        }
        val wrong = WRONG.any { t.contains(it) }
        if (wrong && t.length <= 24) return Action.AskWhat
        return Action.Fresh(t)
    }

    /** قد إيه الأمر يعتبر «حصل للتو» فيسمح بتصحيح. */
    const val WINDOW_MS = 15_000L

    /** الجملة اللي نوفا بتقولها وهي بتستنى التصحيح. */
    fun askWhat(): String = "أومال إيه؟"

    /** الجملة اللي نوفا بتقولها وهي بتنفّذ التصحيح. */
    fun corrected(reply: String): String = if (reply.isBlank()) "تمام" else reply
}
