package com.builder.htmlapp.voice

import com.builder.htmlapp.engine.wake.WakePhrase

/**
 * بوابة الكلام اللي بيتسمع من غير كلمة تنبيه: تسمع ولا تتجاهل؟
 *
 * من غير «يا نوفا» الميك مفتوح على طول، فالبوابة هي اللي بتمنع إن أي كلام في الأوضة يتحوّل
 * فعل. خمس قواعد، كلها قابلة للقياس:
 *
 *  1. كلام قصير أوي (أقل من [MIN_CHARS] حرف) = همس أو باب، مش أمر.
 *  2. ثقة المحدّد السمعي أقل من [MIN_CONFIDENCE] = مش متأكد، ما نعملش حاجة.
 *  3. مدة التسجيل أقل من [MIN_MS] = نَفَس، مش جملة.
 *  4. نفس اللي نوفا قالته دلوقتي ([ECHO_WINDOW_MS] و[ECHO_OVERLAP] من الكلمات) = صوتها
 *     راجع في الميك، مش أمر جديد. ده اللي بيمنع حلقة تكلّم نفسها.
 *  5. بعد أي أمر اتنفّذ في [COOLDOWN_MS] = جزء من نفس الجملة اتسمع تاني.
 *
 * ٦. **السكوت عند الشك اتلغى (٢٦ ديسمبر، طلب فتحي).** البوابة ما بتقررش إن الكلام «مش أمر»
 *    وخلاص؛ هي بتفرّق بين تلات حاجات: كلام مفهوم ([Decision.Heard])، كلام حصل ومش متأكدين
 *    منه ([Decision.Ask])، وحاجة مش كلام أصلاً ([Decision.Drop]: همس، نَفَس، صدى صوت نوفا،
 *    أو جزء من جملة اتنفّذت). في الحالة الوسطى نوفا **بتقول اللي سمعته وبتسأل**، ما بتسكتش —
 *    لأن السكوت على أمر حقيقي هو العيب اللي فتحي اشتكى منه، مش الحماية من الإيجابيات الكاذبة.
 */
object VoiceGate {

    const val MIN_CHARS = 6

    /** جواب «أيوه» بأشكاله. */
    val YES_WORDS = setOf("ايوه", "أيوه", "ايوا", "أيوا", "نعم", "تمام", "ماشي", "آه", "اه", "اكيد", "أكيد", "طبعا", "yes", "ok", "okay")

    /** جواب «لا» بأشكاله. */
    val NO_WORDS = setOf("لا", "لأ", "لاء", "بلاش", "مش", "كلا", "الغاء", "إلغاء", "no", "cancel")

    /** الجواب القصير على سؤال معلّق: "yes" / "no" / null. */
    fun answer(text: String): String? {
        val t = WakePhrase.normalize(text).trim()
        if (t.isEmpty()) return null
        val first = t.split(' ').firstOrNull() ?: return null
        if (first in YES_WORDS) return "yes"
        if (first in NO_WORDS) return "no"
        return null
    }

    /** أقل من كده مش كلام: حرفين دول قطع ضوضاء، مش جملة قصيرة. */
    const val MIN_NOISE_CHARS = 3
    const val MIN_CONFIDENCE = 0.45
    const val MIN_MS = 300
    const val COOLDOWN_MS = 2500
    const val ECHO_WINDOW_MS = 5000L
    const val ECHO_OVERLAP = 0.6

    sealed class Decision {
        /** الكلام مفهوم بما يكفي: يتنفّذ بعد ما الموزّع يطابقه. */
        data class Heard(val text: String) : Decision()

        /** كلام حصل بس مش متأكدين منه: نوفا تردّد اللي سمعته وتسأل، ما تسكتش. */
        data class Ask(val text: String, val why: String) : Decision()

        /** مش كلام موجّه لنوفا أصلاً: همس، نَفَس، صدى صوتها، أو جزء من جملة اتنفّذت. */
        data class Drop(val why: String) : Decision()
    }

    /**
     * @param utteranceMs طول اللي اتسجل بالملي ثانية
     * @param lastActionAt آخر أمر اتنفّذ (0 لو مفيش)
     * @param lastSpokenAt آخر مرة نوفا اتكلمت (0 لو مفيش)
     */
    fun decide(
        text: String,
        confidence: Double,
        utteranceMs: Long,
        nowMs: Long,
        lastActionAt: Long,
        lastSpoken: String,
        lastSpokenAt: Long,
        /** فيه سؤال تأكيد معلّق؟ ساعتها «أيوه»/«لا» جواب، مش جملة قصيرة. */
        pendingConfirm: Boolean = false
    ): Decision {
        val t = text.trim()
        /* مش كلام: مفيش نص خالص، أو نص من حرفين (باب، همس، قطع في الميك). */
        if (t.isEmpty()) return Decision.Drop("مفيش كلام")
        /* سؤال معلّق: الجواب القصير بيتعامل كجواب قبل أي قاعدة تانية. قبل كده «أيوه» كانت
           بتاخد Ask فبتولّد سؤال جديد للأبد، و«لا» كانت بتتشال كضجة. */
        if (pendingConfirm && answer(t) != null) return Decision.Heard(t)
        if (t.length < MIN_NOISE_CHARS) return Decision.Drop("حرفين مش كلام")
        if (utteranceMs < MIN_MS) return Decision.Drop("مدة قصيرة")
        /* جزء من نفس الجملة اللي اتنفّذت للتو، وصوت نوفا نفسها راجع في الميك: دول مش كلام
           جديد موجّه ليها، فمفيش رد. أي حالة تانية لازم تاخد رد. */
        if (lastActionAt > 0 && nowMs - lastActionAt < COOLDOWN_MS) return Decision.Drop("تهدئة بعد أمر")
        if (lastSpokenAt > 0 && nowMs - lastSpokenAt < ECHO_WINDOW_MS && isEcho(t, lastSpoken)) {
            return Decision.Drop("صوت نوفا نفسها")
        }
        if (t.length < MIN_CHARS) return Decision.Ask(t, "جملة قصيرة")
        if (confidence < MIN_CONFIDENCE) return Decision.Ask(t, "ثقة ضعيفة " + fmt(confidence))
        return Decision.Heard(t)
    }

    /** نسبة كلمات الجملة اللي موجودة في كلام نوفا الأخير. */
    fun overlap(text: String, spoken: String): Double {
        val a = WakePhrase.normalize(text).split(' ').filter { it.length > 1 }
        val b = WakePhrase.normalize(spoken).split(' ').filter { it.length > 1 }.toSet()
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val hit = a.count { it in b }
        return hit.toDouble() / a.size
    }

    fun isEcho(text: String, spoken: String): Boolean = overlap(text, spoken) >= ECHO_OVERLAP

    private fun fmt(v: Double): String = String.format(java.util.Locale.US, "%.2f", v)
}
