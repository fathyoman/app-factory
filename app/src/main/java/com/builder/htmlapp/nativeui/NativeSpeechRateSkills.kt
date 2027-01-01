package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.ToolSkill

/**
 * سرعة الكلام: [set_speech_rate].
 *
 * الدليل: `TextToSpeech.setSpeechRate()` بيرجّع SUCCESS/ERROR، والقيمة بتتخزن وتتقرا من
 * التخزين بعد كده. الرد بيقول «المحرك قبل» + السرعة المحفوظة — ومابيدّعيش قراءة من المحرك
 * لأن الـSDK مابيديش قارئ عام للسرعة.
 *
 * الدرجات: أبطأ 0.7 · عادي 1.0 · أسرع 1.3، وخمس درجات بينهم (0.7 · 0.85 · 1.0 · 1.15 · 1.3)
 * عشان «شوية» تبقى مفهومة.
 */
object NativeSpeechRateSkills {

    const val ARG_LEVEL = "level"

    /** خمس درجات، من الأبطأ للأسرع. */
    val STEPS = listOf(0.7f, 0.85f, 1.0f, 1.15f, 1.3f)

    const val SLOW = 0.7f
    const val NORMAL = 1.0f
    const val FAST = 1.3f

    /** اللي الأداة محتاجاه من محرك النطق. */
    interface Rate {
        /** بيحاول يظبط السرعة ويرجّع اللي المحرك قبله (SUCCESS)، أو null لو رفض/مش قادر. */
        fun set(rate: Float): Float?

        /** السرعة الحالية من المحرك (أو المخزّنة لو المحرك مش جاهز). */
        fun current(): Float?
    }

    fun build(enabled: Boolean, rate: Rate?): List<ToolSkill> {
        if (!enabled || rate == null) return emptyList()
        return listOf(object : ToolSkill {
            override val id: String = "set_speech_rate"

            override val description: String
                get() = "غيّر سرعة كلام نوفا. الوسيط " + ARG_LEVEL + ": «أبطأ» أو «عادي» أو «أسرع» " +
                    "أو «شوية» أو رقم من " + STEPS.first() + " لـ" + STEPS.last() + "."

            override fun risk(args: Map<String, String>): Risk = Risk.SAFE

            override fun execute(args: Map<String, String>): Pair<Boolean, String> {
                val raw = args[ARG_LEVEL]?.trim().orEmpty()
                if (raw.isEmpty()) return false to "محتاج السرعة: أبطأ أو عادي أو أسرع أو رقم."
                val target = resolve(raw) ?: return false to ("السرعة «" + raw + "» مش مفهومة. " +
                    "المتاح: أبطأ · عادي · أسرع · شوية · أو رقم من " + STEPS.first() + " لـ" + STEPS.last() + ".")
                /* السرعة إعداد بيفضل — مفيش كارت: مش تغيير على حاجة موجودة في الجهاز. */
                val back = rate.set(target)
                    ?: return false to "المحرك مارفضش ولا قرا السرعة الجديدة، فما اعتبرتهاش اتظبطت."
                val label = if (kotlin.math.abs(back - NORMAL) < 0.01f) "عادية"
                else if (back < NORMAL) "أبطأ" else "أسرع"
                return true to ("السرعة بقت " + back + "× (" + label + ") — المحرك قبل التغيير، " +
                    "والقيمة محفوظة. الكلام اللي جاي هيطلع بالسرعة دي.")
            }
        })
    }

    fun ids(enabled: Boolean, rate: Rate?): List<String> = build(enabled, rate).map { it.id }

    /**
     * بيحوّل الكلام لرقم: «أبطأ» = درجة تحت الحالية، «أسرع» = درجة فوقها، «شوية» = درجة واحدة
     * في اتجاه الكلام (لو الحالي أعلى من العادي يبقى تنزيل)، ورقم = أقرب درجة ليه.
     */
    fun resolve(raw: String, current: Float = NORMAL): Float? {
        val t = NativeIntent.norm(raw)
        val cur = nearest(current)
        return when {
            t.isEmpty() -> null
            /* «أبطأ» و«أسرع» هما الطرفين المسمّين. «شوية» خطوة واحدة في اتجاه الكلام. */
            t.contains("ابسط") || t.contains("بطء") || t.contains("ابطا") || t.contains("بطيء") ||
                t.contains("بطي") || t.contains("بطلي") || t.contains("بطء") || t.contains("slow") -> SLOW
            t.contains("اسرع") || t.contains("سرع") || t.contains("fast") -> FAST
            t.contains("عادي") || t.contains("طبيعي") || t.contains("normal") -> NORMAL
            t.contains("شويه") || t.contains("شوية") || t.contains("حبه") ->
                if (cur > NORMAL) stepFrom(cur, -1) else stepFrom(cur, +1)
            else -> raw.trim().replace('،', '.').toFloatOrNull()?.let { nearest(it) }
        }
    }

    private fun stepFrom(cur: Float, dir: Int): Float {
        val i = STEPS.indexOf(cur).let { if (it < 0) STEPS.indexOf(NORMAL) else it }
        val j = (i + dir).coerceIn(0, STEPS.size - 1)
        return STEPS[j]
    }

    /** أقرب درجة مسموحة. */
    fun nearest(v: Float): Float = STEPS.minByOrNull { kotlin.math.abs(it - v) } ?: NORMAL
}
