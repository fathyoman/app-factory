package com.builder.htmlapp.engine.chat

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** عقد /chat: الطلب زي ما البوت بيقراه، وكل رد بيتحوّل لحالة مختلفة. */
class ChatClientTest {

    private class Http(var reply: Pair<Int, String> = 200 to "{\"ok\":true,\"reply\":\"أهلا\",\"model\":\"m1\"}") {
        val calls = ArrayList<Triple<String, String, String?>>()
        fun send(method: String, url: String, body: String?): Pair<Int, String> {
            calls.add(Triple(method, url, body))
            return reply
        }
        fun body(): JSONObject = JSONObject(calls[0].third ?: "{}")
    }

    private fun client(http: Http, token: String = "T") = ChatClient("https://q.example/", token, http::send)

    @Test
    fun theRequestGoesToChatWithTheTokenAndTheText() {
        val http = Http()
        client(http).chat("  إزيك  ")
        assertEquals("POST", http.calls[0].first)
        assertEquals("https://q.example/chat", http.calls[0].second)
        assertEquals("T", http.body().optString("token"))
        assertEquals("إزيك", http.body().optString("text"))
        assertTrue("مفيش history فاضي", !http.body().has("history"))
        assertTrue("مفيش passages فاضي", !http.body().has("passages"))
    }

    @Test
    fun aReplyComesBackWithItsModel() {
        val r = client(Http()).chat("إزيك")
        assertTrue(r is ChatClient.Reply.Ok)
        assertEquals("أهلا", (r as ChatClient.Reply.Ok).text)
        assertEquals("m1", r.model)
    }

    @Test
    fun historyIsSentWhenItIsGivenAndCapped() {
        val http = Http()
        val many = (1..20).map { ChatTurnLine("user", "سؤال " + it) }
        client(http).chat("آخر سؤال", many)
        val arr = http.body().getJSONArray("history")
        assertEquals(ChatClient.MAX_HISTORY, arr.length())
        assertTrue("الأحدث هو اللي بيفضل", arr.getJSONObject(arr.length() - 1).getString("content").contains("20"))
    }

    @Test
    fun aRoleThatIsNotUserOrAssistantIsDropped() {
        val http = Http()
        client(http).chat("س", listOf(ChatTurnLine("system", "أنت نوفا"), ChatTurnLine("user", "إزيك")))
        val arr = http.body().getJSONArray("history")
        assertEquals(1, arr.length())
        assertEquals("user", arr.getJSONObject(0).getString("role"))
    }

    @Test
    fun passagesGoWithBookHeadingAndText() {
        val http = Http()
        client(http).chat("التوبة", passages = listOf(BookPassage("إحياء علوم الدين", "التوبة", "التوبة أول المنازل")))
        val arr = http.body().getJSONArray("passages")
        assertEquals(1, arr.length())
        assertEquals("إحياء علوم الدين", arr.getJSONObject(0).getString("book"))
        assertEquals("التوبة", arr.getJSONObject(0).getString("heading"))
        assertEquals("التوبة أول المنازل", arr.getJSONObject(0).getString("text"))
    }

    @Test
    fun aRefusedTokenIsItsOwnState() {
        val http = Http(403 to "{\"ok\":false,\"error\":\"unauthorized\"}")
        assertTrue(client(http).chat("إزيك") is ChatClient.Reply.Unauthorized)
    }

    @Test
    fun noProviderIsItsOwnState() {
        val http = Http(502 to "{\"ok\":false,\"error\":\"no_provider\"}")
        val r = client(http).chat("إزيك")
        assertTrue(r is ChatClient.Reply.NoProvider)
        assertEquals("no_provider", (r as ChatClient.Reply.NoProvider).error)
    }

    @Test
    fun anEmptyTextIsRefusedBeforeTheNetwork() {
        val http = Http()
        val r = client(http).chat("   ")
        assertTrue(r is ChatClient.Reply.Failed)
        assertEquals(0, http.calls.size)
    }

    @Test
    fun anEmptyReplyIsItsOwnStateNotAFailure() {
        val http = Http(200 to "{\"ok\":true,\"reply\":\"  \",\"model\":\"m1\"}")
        val r = client(http).chat("إزيك")
        /* البوت رد، والرد فاضي. «ماردّاش» كلام غلط هنا، والكلام اللي بيتقال للفا بيفرق. */
        assertTrue(r is ChatClient.Reply.Empty)
        assertTrue((r as ChatClient.Reply.Empty).why.contains("فاضي"))
    }

    @Test
    fun noSkillMeansNoSystemBlockField() {
        val http = Http()
        client(http).chat("إزيك", systemBlock = "   ")
        assertTrue("مفيش حقل خالص", !http.body().has("system_block"))
    }

    @Test
    fun theChosenSkillGoesOutAsSystemBlock() {
        val http = Http()
        client(http).chat("لخّصلي", systemBlock = "  المهارة: ٣ نقط.  ")
        assertEquals("المهارة: ٣ نقط.", http.body().getString("system_block"))
    }

    @Test
    fun theSystemBlockIsCappedBeforeItGoesOut() {
        val http = Http()
        client(http).chat("لخّصلي", systemBlock = "ا".repeat(BotPrompt.MAX_BLOCK + 200))
        assertEquals(BotPrompt.MAX_BLOCK, http.body().getString("system_block").length)
    }

    @Test
    fun theResponseSaysWhichPromptTheBotUsed() {
        val http = Http(200 to "{\"ok\":true,\"reply\":\"أهلا\",\"model\":\"m1\",\"prompt_source\":\"client_system_block\"}")
        val r = client(http).chat("إزيك", systemBlock = "المهارة")
        assertEquals(BotPrompt.CLIENT_BLOCK, (r as ChatClient.Reply.Ok).promptSource)
    }

    @Test
    fun anOldBotWithoutTheFieldStillWorks() {
        val r = client(Http()).chat("إزيك")
        assertEquals("", (r as ChatClient.Reply.Ok).promptSource)
    }

    @Test
    fun aNetworkFailureIsAFailureWithAReason() {
        val http = Http(0 to "")
        val r = client(http).chat("إزيك")
        assertTrue(r is ChatClient.Reply.Failed)
        assertTrue((r as ChatClient.Reply.Failed).reason.contains("اتصال"))
    }

    @Test
    fun aBlankTokenNeverGoesOut() {
        val http = Http()
        val r = client(http, token = "").chat("إزيك")
        assertTrue(r is ChatClient.Reply.Unauthorized)
        assertEquals(0, http.calls.size)
    }
}
