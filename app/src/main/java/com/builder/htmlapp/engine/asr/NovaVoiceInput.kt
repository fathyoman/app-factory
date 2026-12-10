package com.builder.htmlapp.engine.asr

/**
 * Nova's own voice input, the second caller of [NovaAsr]. It knows nothing about the share
 * button: it takes a recording and answers with what to do with it.
 */
object NovaVoiceInput {

    data class Result(val text: String, val keepAudio: Boolean, val note: String)

    /**
     * Joins the texts of one recording's segments into one utterance, in the order they were
     * spoken. The segments overlap, so the words the overlap repeated are dropped once.
     */
    fun stitch(parts: List<String>): String = AsrChunker.stitch(parts)

    fun dictate(samples: ShortArray, sampleRate: Int = 16_000): Result {
        if (!NovaAsr.ready()) {
            val state = NovaAsr.state()
            return Result("", true, AsrInstaller.logLine(state))
        }
        return when (val plan = NovaAsr.planForSending(NovaAsr.transcribe(samples, sampleRate))) {
            is AsrPlan.TextOnly -> Result(plan.text, false, "")
            is AsrPlan.TextAndAudio -> Result(plan.text, true, "الثقة قليلة، الصوت محفوظ مع النص")
            is AsrPlan.AudioOnly -> Result("", true, plan.reason)
        }
    }
}
