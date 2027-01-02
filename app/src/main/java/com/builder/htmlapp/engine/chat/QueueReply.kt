package com.builder.htmlapp.engine.chat

/**
 * رد `/chat` في الطابور: الأمر حقّق حاجة تتبعت ولا لأ، والنص اللي البوت بيبلغه.
 *
 * الفرق اللي الملف ده بيحفظه: **رد فاضي مش «البوت ماردّاش»**. البوت رد، والرد فاضي (أشهر سبب إن
 * الموديل طلب بحث والبحث فشل عنده)، والأمر ماتحقّقش لأن مفيش حاجة تتبعت. الاتنين بيتقالوا مع بعض
 * بدل ما يتخلطوا في «ماردّش»، و`ok=false` معناها «مفيش حاجة اتبعتت» مش «البوت وقع».
 */
object QueueReply {

    /** [ok] = الأمر حقّق حاجة تتبعت؟ [text] = بلاغ الطابور اللي البوت بيوصّله لصاحبه. */
    data class Answer(val ok: Boolean, val text: String)

    /** الرد الفاضي: بيتقال بالحرف، ومفيش ادّعاء إن حاجة اتبعتت. */
    const val EMPTY = "البوت رجّع رد فاضي — مفيش حاجة أبعتها."

    fun of(r: ChatClient.Reply): Answer = when (r) {
        is ChatClient.Reply.Ok -> Answer(true, r.text)
        is ChatClient.Reply.Empty -> Answer(false, EMPTY)
        is ChatClient.Reply.Unauthorized -> Answer(false, "التوكن مرفوض — اقترن تاني من الإعدادات.")
        is ChatClient.Reply.NoProvider -> Answer(false, "البوت مالقاش موديل يرد بيه (" + r.error + ").")
        is ChatClient.Reply.Failed -> Answer(false, "البوت ماردّش: " + r.reason)
    }
}
