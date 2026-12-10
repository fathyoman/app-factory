package com.builder.htmlapp.share.core

import org.json.JSONObject

/**
 * Works out the chat id from a Telegram Bot API `getUpdates` response.
 *
 * Why this exists: the numeric chat id is the one field a person cannot find in the Telegram
 * app. The bot already has it in the update that arrived when they pressed Start, so the phone
 * asks the Bot API and reads it back.
 *
 * Pure logic, so every branch is JVM-tested: found, nothing yet, token rejected, unreadable.
 * The token never appears in a [Result] and the update payload is never kept.
 */
object ChatIdFinder {

    sealed class Result {
        /** [name] is what Telegram calls the chat: a first name, a @username, or a group title. */
        data class Found(val chatId: String, val name: String, val kind: String) : Result()

        /** The bot has no updates: nobody has messaged it yet. */
        object NoUpdates : Result()

        /** Telegram rejected the token; [description] is Telegram's own wording. */
        data class BadToken(val description: String) : Result()

        /** Anything else, including a network body that is not the JSON we expect. */
        data class Unreadable(val reason: String) : Result()
    }

    /** The call to make. Never log or show this string: the token is part of the URL. */
    fun updatesUrl(token: String): String =
        "https://api.telegram.org/bot" + token.trim() + "/getUpdates?limit=100&timeout=0&allowed_updates=%5B%22message%22%2C%22edited_message%22%5D"

    fun parse(body: String?): Result {
        if (body == null || body.isBlank()) return Result.Unreadable("empty response")
        val root = try {
            JSONObject(body)
        } catch (_: Throwable) {
            return Result.Unreadable("not JSON")
        }
        if (!root.optBoolean("ok", false)) {
            val description = root.optString("description", "").trim()
            val code = root.optInt("error_code", 0)
            if (code == 401 || code == 404) {
                return Result.BadToken(if (description.isEmpty()) "token rejected" else description)
            }
            return Result.Unreadable(if (description.isEmpty()) "telegram refused the call" else description)
        }
        val updates = root.optJSONArray("result") ?: return Result.Unreadable("no result list")
        var newestChat: JSONObject? = null
        var newestId = Long.MIN_VALUE
        for (i in 0 until updates.length()) {
            val update = updates.optJSONObject(i) ?: continue
            val chat = chatOf(update) ?: continue
            val id = update.optLong("update_id", 0L)
            if (newestChat == null || id >= newestId) {
                newestChat = chat
                newestId = id
            }
        }
        val chat = newestChat ?: return Result.NoUpdates
        val rawId = chat.opt("id")
        val chatId = when (rawId) {
            is Number -> rawId.toString()
            is String -> if (rawId.isBlank()) return Result.Unreadable("no chat id") else rawId
            else -> return Result.Unreadable("no chat id")
        }
        return Result.Found(chatId, nameOf(chat), chat.optString("type", "private"))
    }

    /** Where the chat sits in an update. Message and edited message are what a person produces. */
    private fun chatOf(update: JSONObject): JSONObject? =
        update.optJSONObject("message")?.optJSONObject("chat")
            ?: update.optJSONObject("edited_message")?.optJSONObject("chat")
            ?: update.optJSONObject("channel_post")?.optJSONObject("chat")
            ?: update.optJSONObject("my_chat_member")?.optJSONObject("chat")

    private fun nameOf(chat: JSONObject): String {
        val title = chat.optString("title", "").trim()
        if (title.isNotEmpty()) return title
        val first = chat.optString("first_name", "").trim()
        val last = chat.optString("last_name", "").trim()
        val full = (first + " " + last).trim()
        if (full.isNotEmpty()) return full
        val username = chat.optString("username", "").trim()
        if (username.isNotEmpty()) return "@" + username
        return "chat"
    }
}
