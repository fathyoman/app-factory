package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.ToolSkill

/**
 * رسالة صوتية: النص بيتحوّل لملف صوتي في التنزيلات، وبيرجع مساره.
 *
 * ليه ملف مش رسالة في الشات: مسار عرض الصوت في الشات (bubble صوتية) لسه مش موجود في الشل
 * الكوتلن. فبنعمل الحاجة اللي بتشتغل فعلًا: ملف `.wav` في التنزيلات، ويتقرا تاني بعد الكتابة.
 *
 * مفيش «الصوت جاهز» من غير قراءة راجعة: لو الملف مش موجود أو فاضي، النتيجة فشل.
 */
object NativeVoiceNoteSkills {

    const val ARG_TEXT = "text"

    /** أقصى طول للنص: زي الصفحة، حوالي ٦٠ ثانية كلام. */
    const val MAX_CHARS = 600

    sealed class Made {
        data class Saved(val name: String, val location: String, val bytes: Int, val cut: Boolean) : Made()
        object NoVoice : Made()
        data class Failed(val why: String) : Made()
    }

    /** اللي الأداة محتاجاه من محرك النطق والتنزيلات. */
    interface Notes {
        fun make(text: String): Made
    }

    fun build(enabled: Boolean, notes: Notes?): List<ToolSkill> {
        if (!enabled || notes == null) return emptyList()
        return listOf(object : ToolSkill {
            override val id: String = "voice_note"

            override val description: String
                get() = "حوّل نص لملف صوتي في التنزيلات. الوسيط " + ARG_TEXT + " (النص، لحد " +
                    MAX_CHARS + " حرف)."

            override fun risk(args: Map<String, String>): Risk = Risk.SAFE

            override fun execute(args: Map<String, String>): Pair<Boolean, String> {
                val raw = args[ARG_TEXT]?.trim().orEmpty()
                if (raw.isEmpty()) return false to "مفيش نص أحوّله لصوت."
                val cut = raw.length > MAX_CHARS
                val text = if (cut) raw.substring(0, MAX_CHARS) else raw
                /* تسجيل صوتي لطلب فا نفسه: مفيش تغيير على الجهاز غير ملف في التنزيلات، فمفيش كارت. */
                return when (val m = notes.make(text)) {
                    is Made.Saved -> true to ("الرسالة الصوتية جاهزة: " + m.name + " في " + m.location +
                        " (" + m.bytes + " بايت)" + (if (m.cut || cut) " — النص اتقص عند " + MAX_CHARS + " حرف." else "") +
                        ". اتقرا تاني بعد الكتابة.")
                    Made.NoVoice -> false to "مفيش محرك نطق على الموبايل، فما عملتش ملف صوتي."
                    is Made.Failed -> false to m.why
                }
            }
        })
    }

    fun ids(enabled: Boolean, notes: Notes?): List<String> = build(enabled, notes).map { it.id }
}
