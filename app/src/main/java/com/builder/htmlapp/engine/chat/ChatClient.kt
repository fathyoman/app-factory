package com.builder.htmlapp.engine.chat

import org.json.JSONArray
import org.json.JSONObject

/** دور في المحادثة زي ما البوت بيقراه. */
data class ChatTurnLine(val role: String, val content: String)

/** مقطع من الكتب، بالشكل اللي الفهرس بيرجّعه: كتاب، عنوان، نص. */
data class BookPassage(val book: String, val heading: String, val text: String)

/**
 * POST /chat — الرد بييجي من نفس البوت اللي في تليجرام: نفس الشخصية، نفس الذاكرة، نفس سلسلة
 * الموديلات. يعني نفس السرعة ونفس الأجوبة في المكانين.
 *
 * اللي هنا العقد بس (الطلب، الرد، والأخطاء)، فبيتختبر على الـJVM من غير شبكة. الاتصال في
 * [com.builder.htmlapp.engine.queue.QueueHttp].
 *
 * حاجات مقصودة:
 *  - `history` بيتبعت بس لما حد يبعته. الذاكرة المشتركة عند البوت هي المصدر، والتاريخ ده بديل
 *    لجهاز جديد لسه مفيش عنده ذاكرة. اللي بيقرر ده [ChatTurn].
 *  - `passages` بيتبعت لما الموبايل يلاقي مقاطع في الكتب، عشان الرد يتبني على الكتب مش على معرفة
 *    الموديل. لو السيرفر مابيقراهوش، الطلب بيفضل سليم (حقل زيادة) والرد بييجي من الموديل.
 *  - الرد الفاضي فشل مش نجاح: شات بيبيّن فقاعة فاضية أسوأ من رسالة بتقول إن مفيش رد. وده
 *    ليه حالته لوحده ([Reply.Empty]): البوت رد، والرد فاضي — أشهر سبب إن الموديل طلب بحث
 *    والبحث فشل عنده. «ماردّاش» كلام تاني، ومينفعش يتقال وهو رد.
 *  - `system_block` بيتبعت بس لما التطبيق يكون مختار مهارة ([BotPrompt.payload]): غياب الحقل
 *    معناه «البوت يختار بنفسه»، والفاضي مش بيتبعت خالص.
 */
class ChatClient(
    private val baseUrl: String,
    private val token: String,
    private val http: (method: String, url: String, body: String?) -> Pair<Int, String>
) {

    sealed class Reply {
        data class Ok(val text: String, val model: String, val promptSource: String = "") : Reply()
        data class Unauthorized(val error: String) : Reply()
        data class NoProvider(val error: String) : Reply()

        /** البوت رد ٢٠٠ و`ok`، والرد نفسه فاضي. ده مش فشل اتصال — ده رد موجود وفاضي. */
        data class Empty(val why: String) : Reply()
        data class Failed(val reason: String) : Reply()
    }

    fun chat(
        text: String,
        history: List<ChatTurnLine> = emptyList(),
        passages: List<BookPassage> = emptyList(),
        systemBlock: String = ""
    ): Reply {
        val said = text.trim()
        if (said.isEmpty()) return Reply.Failed("مفيش نص أبعته")
        if (token.isBlank()) return Reply.Unauthorized("مفيش توكن")

        val body = JSONObject().put("token", token).put("text", said.take(MAX_TEXT))
        val h = JSONArray()
        for (line in history.takeLast(MAX_HISTORY)) {
            if (line.content.isBlank()) continue
            if (line.role != "user" && line.role != "assistant") continue
            h.put(JSONObject().put("role", line.role).put("content", line.content.take(MAX_LINE)))
        }
        if (h.length() > 0) body.put("history", h)
        val p = JSONArray()
        for (one in passages.take(MAX_PASSAGES)) {
            if (one.text.isBlank()) continue
            p.put(
                JSONObject()
                    .put("book", one.book)
                    .put("heading", one.heading)
                    .put("text", one.text.take(MAX_PASSAGE))
            )
        }
        if (p.length() > 0) body.put("passages", p)
        /* المهارة اللي التطبيق اختارها. البوت بيحطها على برومبته وبيبطّل اختياره هو، فالحقل ده
           هو الفرق بين مفتاح المهارات إنه يشتغل أو يبقى شكله بس. */
        BotPrompt.payload(systemBlock)?.let { body.put("system_block", it) }

        val (code, raw) = http("POST", baseUrl.trimEnd('/') + "/chat", body.toString())
        val o = parse(raw)
        val err = o?.optString("error", "").orEmpty()
        return when (code) {
            200 -> {
                if (o == null || !o.optBoolean("ok", false)) return Reply.Failed("رد /chat مش مفهوم")
                val reply = o.optString("reply", "").trim()
                if (reply.isEmpty()) return Reply.Empty("البوت رجّع رد فاضي")
                Reply.Ok(reply, o.optString("model", ""), o.optString("prompt_source", ""))
            }
            400 -> Reply.Failed(if (err.isEmpty()) "نص فاضي" else err)
            403 -> Reply.Unauthorized(if (err.isEmpty()) "unauthorized" else err)
            502 -> Reply.NoProvider(if (err.isEmpty()) "no_provider" else err)
            0 -> Reply.Failed("مفيش اتصال")
            else -> Reply.Failed("chat " + code + (if (err.isEmpty()) "" else ": " + err))
        }
    }

    private fun parse(text: String): JSONObject? = try {
        JSONObject(text)
    } catch (t: Throwable) {
        null
    }

    companion object {
        /** الذاكرة المشتركة هي المصدر؛ ده سقف البديل لما تبقى رقيقة. */
        const val MAX_HISTORY = 8
        const val MAX_LINE = 1500

        /** نفس سقوف الطابور: مقاطع قليلة كاملة أحسن من عشرين مقطوعة. */
        const val MAX_PASSAGES = 6
        const val MAX_PASSAGE = 800

        const val MAX_TEXT = 4000
    }
}
