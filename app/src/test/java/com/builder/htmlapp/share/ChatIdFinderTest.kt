package com.builder.htmlapp.share

import com.builder.htmlapp.share.core.ChatIdFinder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The chat-id readout, branch by branch. This is the field a person cannot find in Telegram, so
 * every way it can go wrong has to say something true instead of filling the box with a guess.
 */
class ChatIdFinderTest {

    private val oneMessage = """
        {"ok":true,"result":[
          {"update_id":441001,"message":{"message_id":1,"date":1733800000,
            "chat":{"id":87554632,"first_name":"Fa","last_name":"","username":"fathyoman","type":"private"},
            "text":"/start","from":{"id":87554632,"is_bot":false,"first_name":"Fa"}}}
        ]}
    """.trimIndent()

    @Test fun readsTheChatIdFromTheStartMessage() {
        val r = ChatIdFinder.parse(oneMessage)
        assertTrue(r is ChatIdFinder.Result.Found)
        val f = r as ChatIdFinder.Result.Found
        assertEquals("87554632", f.chatId)
        assertEquals("Fa", f.name)
        assertEquals("private", f.kind)
    }

    @Test fun theNewestUpdateWins() {
        val body = """
            {"ok":true,"result":[
              {"update_id":1,"message":{"chat":{"id":111,"first_name":"Old","type":"private"}}},
              {"update_id":9,"message":{"chat":{"id":222,"first_name":"New","type":"private"}}},
              {"update_id":5,"message":{"chat":{"id":333,"first_name":"Middle","type":"private"}}}
            ]}
        """.trimIndent()
        val f = ChatIdFinder.parse(body) as ChatIdFinder.Result.Found
        assertEquals("222", f.chatId)
        assertEquals("New", f.name)
    }

    @Test fun aGroupComesBackWithItsTitle() {
        val body = """
            {"ok":true,"result":[
              {"update_id":7,"message":{"chat":{"id":-1001234567890,"title":"شلة الشغل","type":"supergroup"}}}
            ]}
        """.trimIndent()
        val f = ChatIdFinder.parse(body) as ChatIdFinder.Result.Found
        assertEquals("-1001234567890", f.chatId)
        assertEquals("شلة الشغل", f.name)
        assertEquals("supergroup", f.kind)
    }

    @Test fun anEditedMessageStillCarriesTheChat() {
        val body = """
            {"ok":true,"result":[
              {"update_id":3,"edited_message":{"chat":{"id":42,"username":"someone","type":"private"}}}
            ]}
        """.trimIndent()
        val f = ChatIdFinder.parse(body) as ChatIdFinder.Result.Found
        assertEquals("42", f.chatId)
        assertEquals("@someone", f.name)
    }

    @Test fun noUpdatesMeansNobodyMessagedTheBotYet() {
        assertTrue(ChatIdFinder.parse("""{"ok":true,"result":[]}""") is ChatIdFinder.Result.NoUpdates)
    }

    @Test fun updatesWithoutAChatAreNotAThousandMillisecondsOfSilence() {
        // A callback query has no chat of its own: it must not be read as a chat id.
        val body = """{"ok":true,"result":[{"update_id":4,"callback_query":{"id":"1","from":{"id":5}}}]}"""
        assertTrue(ChatIdFinder.parse(body) is ChatIdFinder.Result.NoUpdates)
    }

    @Test fun aRejectedTokenComesBackAsTelegramWordsIt() {
        val body = """{"ok":false,"error_code":401,"description":"Unauthorized"}"""
        val r = ChatIdFinder.parse(body)
        assertTrue(r is ChatIdFinder.Result.BadToken)
        assertEquals("Unauthorized", (r as ChatIdFinder.Result.BadToken).description)
    }

    @Test fun aMissingBotComesBackAsABadTokenToo() {
        val body = """{"ok":false,"error_code":404,"description":"Not Found"}"""
        assertTrue(ChatIdFinder.parse(body) is ChatIdFinder.Result.BadToken)
    }

    @Test fun aTelegramErrorThatIsNotAboutTheTokenIsUnreadableNotBadToken() {
        val body = """{"ok":false,"error_code":429,"description":"Too Many Requests: retry after 5"}"""
        val r = ChatIdFinder.parse(body)
        assertTrue(r is ChatIdFinder.Result.Unreadable)
        assertTrue((r as ChatIdFinder.Result.Unreadable).reason.contains("Too Many Requests"))
    }

    @Test fun rubbishAndEmptinessAreUnreadable() {
        assertTrue(ChatIdFinder.parse(null) is ChatIdFinder.Result.Unreadable)
        assertTrue(ChatIdFinder.parse("   ") is ChatIdFinder.Result.Unreadable)
        assertTrue(ChatIdFinder.parse("<html>502 Bad Gateway</html>") is ChatIdFinder.Result.Unreadable)
        assertTrue(ChatIdFinder.parse("""{"ok":true}""") is ChatIdFinder.Result.Unreadable)
    }

    @Test fun theUrlCarriesTheTokenAndNothingElse() {
        val url = ChatIdFinder.updatesUrl("  123:ABC  ")
        assertEquals("https://api.telegram.org/bot123:ABC/getUpdates?limit=100&timeout=0&allowed_updates=%5B%22message%22%2C%22edited_message%22%5D", url)
        assertFalse(url.contains(" "))
    }

    @Test fun theResultNeverEchoesTheToken() {
        val body = """
            {"ok":true,"result":[{"update_id":1,"message":{"chat":{"id":5,"first_name":"A","type":"private"}}}]}
        """.trimIndent()
        val f = ChatIdFinder.parse(body) as ChatIdFinder.Result.Found
        assertFalse(f.toString().contains("bot"))
        assertFalse(f.chatId.contains(":"))
    }
}
