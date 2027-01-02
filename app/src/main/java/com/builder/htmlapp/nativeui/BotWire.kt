package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.chat.ChatClient
import com.builder.htmlapp.engine.chat.ChatTurnLine
import org.json.JSONObject

/**
 * شكل الطلب والرد بين الصفحة والجسر — من غير أندرويد.
 *
 * الصفحة بتبعت `{text, history:[{role,content}]}`، والجسر بيرد `{ok:true,text,model,prompt_source}`
 * أو `{ok:false,why}`. الرد الفاضي بيتقال بالحرف زي الشات الأصلي: «البوت رجّع رد فاضي».
 */
object BotWire {

    const val EMPTY_NOTE = "البوت رجّع رد فاضي"

    data class Ask(val text: String, val history: List<ChatTurnLine>)

    fun parse(payload: String): Ask? {
        val o = try { JSONObject(payload.ifBlank { "{}" }) } catch (_: Throwable) { return null }
        val text = o.optString("text", "").trim()
        if (text.isEmpty()) return null
        val history = ArrayList<ChatTurnLine>()
        val arr = o.optJSONArray("history")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val line = arr.optJSONObject(i) ?: continue
                val role = line.optString("role", "")
                val content = line.optString("content", "").trim()
                if (content.isEmpty()) continue
                if (role != "user" && role != "assistant") continue
                history.add(ChatTurnLine(role, content))
            }
        }
        return Ask(text, history)
    }

    fun encode(r: ChatClient.Reply): String = when (r) {
        is ChatClient.Reply.Ok -> JSONObject()
            .put("ok", true)
            .put("text", r.text)
            .put("model", r.model)
            .put("prompt_source", r.promptSource)
            .toString()
        is ChatClient.Reply.Empty -> JSONObject()
            .put("ok", false)
            .put("why", "empty")
            .put("note", EMPTY_NOTE)
            .toString()
        is ChatClient.Reply.Unauthorized -> failure("unauthorized")
        is ChatClient.Reply.NoProvider -> failure("no_provider")
        is ChatClient.Reply.Failed -> failure(r.reason)
    }

    fun failure(why: String): String = JSONObject().put("ok", false).put("why", why).toString()
}
