package com.builder.htmlapp.share

import com.builder.htmlapp.share.core.ChatIdFinder
import java.net.HttpURLConnection
import java.net.URL

/**
 * The one network call behind "اعرف الشات آي دي": ask the Bot API for the bot's updates and let
 * [ChatIdFinder] read the chat id out of the answer.
 *
 * Nothing here logs, stores or returns the token, and the update payload is dropped as soon as
 * the id has been read. Runs on a background thread; the caller posts the result to the UI.
 */
object ChatIdFetch {

    private const val CONNECT_MS = 10_000
    private const val READ_MS = 10_000

    fun fetch(token: String): ChatIdFinder.Result {
        if (token.isBlank()) return ChatIdFinder.Result.BadToken("token is empty")
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(ChatIdFinder.updatesUrl(token)).openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = CONNECT_MS
            conn.readTimeout = READ_MS
            conn.useCaches = false
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            ChatIdFinder.parse(body)
        } catch (e: Exception) {
            ChatIdFinder.Result.Unreadable(e.javaClass.simpleName)
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Exception) {
            }
        }
    }
}
