package com.builder.htmlapp.voice

/**
 * الحوار اللي بيأكد قبل التنفيذ: نوفا تسأل، فتحي يقول أيوه، والنوفا تنفّذ.
 *
 * الحالة الوحيدة اللي بتفرق هي «بستنى جواب». وهي مربوطة بسؤال واحد برقمه ([Ask.confirmId])،
 * وليها وقت انتهاء: جواب جاي بعد [TIMEOUT_MS] مش جواب على السؤال ده، فبيتجاهل. ده نفس السبب
 * اللي خلّى الموزّع بيرفض تأكيد من غير رقم السؤال: «آه» اللي اتقالت لحاجة تانية ما تنفّذش أمر.
 *
 * المنطق هنا نقي (من غير أندرويد ولا مايك ولا صوت) عشان يتختبر على الـJVM: VoiceDialogTest.
 */
class VoiceDialog(private val clock: () -> Long = { System.currentTimeMillis() }) {

    companion object {
        /** قد إيه السؤال بيفضل مفتوح. أطول من كده يبقى فتحي مش بيرد، مش بيأكد. */
        const val TIMEOUT_MS = 7000L
    }

    data class Ask(val question: String, val confirmId: String, val deadline: Long)

    enum class Phase { IDLE, ASKING }

    sealed class Act {
        /** مفيش حاجة تتنفّذ: كلام مش مفهوم، أو جواب مش واضح على سؤال مفتوح. */
        object Ignore : Act()

        /** جملة جديدة (أمر). اللي برّه هو اللي يسأل الموزّع إذا كانت أمر معروف. */
        data class Handle(val text: String) : Act()

        /** جواب على السؤال المفتوح. [yes] = أيوه. */
        data class Answer(val yes: Boolean, val confirmId: String) : Act()
    }

    @Volatile private var ask: Ask? = null

    fun phase(): Phase = if (ask == null) Phase.IDLE else Phase.ASKING

    fun currentAsk(): Ask? = ask

    /** نوفا سألت سؤال تأكيد. */
    fun asked(question: String, confirmId: String, nowMs: Long = clock(), timeoutMs: Long = TIMEOUT_MS) {
        ask = Ask(question, confirmId, nowMs + timeoutMs)
    }

    /**
     * جملة اتسمعت وعدّت البوابة. لو فيه سؤال مفتوح بنقراها كجواب، وإلا بنرجعها أمر.
     */
    fun consider(text: String, heardByGate: Boolean, nowMs: Long = clock()): Act {
        val open = ask
        if (open != null) {
            if (nowMs > open.deadline) {
                /* السؤال انتهى: ما نعتبرش الكلام ده جواب عليه، ونعامله أمر جديد لو عدّى البوابة. */
                ask = null
            } else {
                return when (VoiceYesNo.readAnswer(text)) {
                    VoiceYesNo.Answer.YES -> { ask = null; Act.Answer(true, open.confirmId) }
                    VoiceYesNo.Answer.NO -> { ask = null; Act.Answer(false, open.confirmId) }
                    VoiceYesNo.Answer.UNCLEAR -> {
                        ask = null
                        if (heardByGate) Act.Handle(text.trim()) else Act.Ignore
                    }
                }
            }
        }
        return if (heardByGate) Act.Handle(text.trim()) else Act.Ignore
    }

    /** السؤال خلص بأي طريقة (اتنفّذ، اتلغى، أو نوفا سكتت). */
    fun clear() { ask = null }

    /** تست: نبدأ من غير أي سؤال مفتوح. */
    fun reset() { ask = null }
}
