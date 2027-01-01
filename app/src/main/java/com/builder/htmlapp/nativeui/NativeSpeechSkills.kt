package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.ToolSkill

/**
 * النطق: نوفا تقول حاجة بصوتها.
 *
 * الدليل من النظام مش من نيّتنا: `TextToSpeech.setOnUtteranceProgressListener` بيقول
 * `onStart` (بدأ فعلًا) و`onDone` (خلص) و`onError` (فشل بكود). فالأداة بتقول واحد من:
 * - «النطق بدأ» — وصل onStart.
 * - «النطق بدأ وخلص» — وصل onStart وonDone.
 * - «النطق فشل (كود X)» — وصل onError.
 * - «اتبعت للنطق بس مش متأكد إنه بدأ» — مفيش onStart خلال المهلة. مش «اتكلم».
 */
object NativeSpeechSkills {

    const val ARG_TEXT = "text"

    /** المهلة اللي بنستنى فيها onStart. */
    const val START_TIMEOUT_MS = 3_000L

    /** نتيجة نداء النطق، زي ما النظام قالها. */
    sealed class Said {
        /** بدأ فعلًا (وممكن يكون خلص كمان). */
        data class Started(val finished: Boolean) : Said()

        /** فشل بكود من النظام. */
        data class Failed(val code: Int) : Said()

        /** اتبعت، ومفيش onStart في المهلة. */
        object NotStarted : Said()

        /** مفيش محرك نطق أصلاً. */
        object NoVoice : Said()
    }

    /** اللي الأداة محتاجاه من محرك النطق. */
    interface Voice {
        /** بينطق ويرجّع اللي النظام قاله في حدود المهلة. */
        fun say(text: String): Said
    }

    /** نص الأداة من نتيجة النطق — دالة خالصة عشان تتقاس لوحدها. */
    fun line(said: Said): Pair<Boolean, String> = when (said) {
        is Said.Started ->
            if (said.finished) true to "النطق بدأ وخلص."
            else true to "النطق بدأ."
        is Said.Failed -> false to ("النطق فشل (كود " + said.code + ")، فما اعتبرتوش حصل.")
        Said.NotStarted ->
            false to ("اتبعت للنطق بس مش متأكد إنه بدأ — مفيش رد من النظام في " +
                (START_TIMEOUT_MS / 1000) + " ثواني.")
        Said.NoVoice -> false to "مفيش محرك نطق على الموبايل، فمفيش حاجة اتقالت."
    }

    fun build(enabled: Boolean, voice: Voice?): List<ToolSkill> {
        if (!enabled || voice == null) return emptyList()
        return listOf(object : ToolSkill {
            override val id: String = "speak"

            override val description: String
                get() = "انطق نص بصوت نوفا على الموبايل. الوسيط " + ARG_TEXT + "."

            override fun risk(args: Map<String, String>): Risk = Risk.SAFE

            override fun execute(args: Map<String, String>): Pair<Boolean, String> {
                val text = args[ARG_TEXT]?.trim().orEmpty()
                if (text.isEmpty()) return false to "مفيش نص أنطقه."
                /* النطق مش تغيير على الجهاز ولا رسالة لحد، فمفيش كارت. */
                return line(voice.say(text))
            }
        })
    }

    fun ids(enabled: Boolean, voice: Voice?): List<String> = build(enabled, voice).map { it.id }
}
