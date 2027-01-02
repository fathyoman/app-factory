package com.builder.htmlapp.engine.chat

import com.builder.htmlapp.engine.keys.RawPrefs

/**
 * مين بيرد: البوت ولا الموديل اللي على الموبايل — اختيار فا، مش استنتاج من حالة الشبكة.
 *
 * اللي بيحدده: زرارين في الإعدادات، «الرد من البوت» و«الرد من الموديل». الافتراضي البوت،
 * لأنه اللي هو طالبه. والاختيار بيحكم كل دور:
 *  - البوت: كل دور بيروح /chat. لو فشل، بنقول إنه فشل — **مفيش تبديل صامت** للموديل، لأنه اختار
 *    البوت بقصد. التبديل الصامت معناه إنه يفتكر إنه بيكلم البوت وهو بيكلم حاجة تانية.
 *  - الموديل: كل دور محلي، و/chat مابيتنادىش خالص.
 *  - بحث الكتب في الأول في الحالتين.
 */
enum class AnswerSource(val raw: String) {
    BOT("bot"),
    MODEL("model");

    companion object {
        const val KEY = "answer_source"

        /** أي حاجة مش "model" = البوت. القيمة الغلط أو الغايبة مابتسيبش الشات من غير رد. */
        fun parse(raw: String?): AnswerSource = if (raw?.trim() == MODEL.raw) MODEL else BOT
    }
}

/** الاختيار محفوظ على الجهاز: بيفضل زي ما هو بعد قفل التطبيق. */
class AnswerSourceSetting(private val prefs: RawPrefs) {

    fun value(): AnswerSource = AnswerSource.parse(prefs.get(AnswerSource.KEY))

    fun set(s: AnswerSource) {
        prefs.put(AnswerSource.KEY, s.raw)
    }
}
