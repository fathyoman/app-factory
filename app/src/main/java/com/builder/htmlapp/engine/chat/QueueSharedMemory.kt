package com.builder.htmlapp.engine.chat

import com.builder.htmlapp.engine.queue.CommandQueueClient
import org.json.JSONArray
import org.json.JSONObject

/**
 * الذاكرة المشتركة على عميل الطابور: نفس التوكن، نفس البوت.
 *
 * شكل `/app/context` مش متحدد بالحرف في العقد اللي وصلني، فبنتعامل معاه بحرص: بندوّر على مصفوفة
 * من الأدوار تحت أي اسم من الأسماء المحتملة، وكل عنصر بياخد `role` و`text` أو `content`. لو الشكل
 * مش مفهوم، بنقول «مش معروف» (`-1`) — وساعتها [ChatTurn] بيبعت التاريخ، والسيرفر بيفضّل ذاكرته،
 * فمفيش ضرر. الغلط اللي بنمنعه: نفتكر إن الذاكرة فاضية فنبدأ من صفحة بيضا.
 */
class QueueSharedMemory(private val client: CommandQueueClient) : SharedMemory {

    override fun contextCount(): Int = array()?.length() ?: -1

    override fun recent(limit: Int): List<ChatTurnLine> {
        val arr = array() ?: return emptyList()
        val out = ArrayList<ChatTurnLine>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val role = o.optString("role", "").trim().lowercase()
            val text = o.optString("text", "").ifEmpty { o.optString("content", "") }.trim()
            if (text.isEmpty()) continue
            val mapped = when (role) {
                "user", "human" -> "user"
                "assistant", "nova", "bot" -> "assistant"
                else -> continue
            }
            out.add(ChatTurnLine(mapped, text))
        }
        return if (out.size > limit) out.subList(out.size - limit, out.size) else out
    }

    override fun turn(role: String, text: String): Boolean = client.appTurn(role, text)

    private fun array(): JSONArray? {
        val text = client.appContext() ?: return null
        val o = try {
            JSONObject(text)
        } catch (t: Throwable) {
            return null
        }
        for (key in KEYS) {
            o.optJSONArray(key)?.let { return it }
        }
        return null
    }

    private companion object {
        val KEYS = listOf("turns", "context", "messages", "history")
    }
}
