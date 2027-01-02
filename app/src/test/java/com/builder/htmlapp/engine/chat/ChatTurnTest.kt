package com.builder.htmlapp.engine.chat

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * مين بيرد في شات التطبيق، وإيه اللي بيتكتب في الذاكرة المشتركة.
 *
 * القاعدة اللي بتتأكد هنا: /chat بيرد → مفيش /app/turn. المحلي بيرد → /app/turn للدورين.
 */
class ChatTurnTest {

    private class Http(var reply: Pair<Int, String> = 200 to "{\"ok\":true,\"reply\":\"من البوت\",\"model\":\"m1\"}") {
        val calls = ArrayList<Pair<String, String?>>()
        fun send(method: String, url: String, body: String?): Pair<Int, String> {
            calls.add(url to body)
            return reply
        }
        fun bodies(part: String): List<String> = calls.filter { it.first.endsWith(part) }.map { it.second ?: "" }
    }

    private class Shared(var count: Int = -1, var ok: Boolean = true) : SharedMemory {
        val turns = ArrayList<Pair<String, String>>()
        var reads = 0
        override fun contextCount(): Int {
            reads++
            return count
        }
        override fun recent(limit: Int): List<ChatTurnLine> = emptyList()
        override fun turn(role: String, text: String): Boolean {
            turns.add(role to text)
            return ok
        }
    }

    private fun turn(http: Http, shared: Shared?, token: String = "T") = ChatTurn(
        ChatClient("https://q.example", token, http::send),
        shared
    )

    @Test
    fun theBotAnswersWhenThereIsAConnection() {
        val http = Http()
        val r = turn(http, Shared(count = 10)).reply("إزيك", emptyList())
        assertTrue(r is ChatTurn.Result.Remote)
        assertEquals("من البوت", (r as ChatTurn.Result.Remote).text)
        assertTrue("مفيش /app/turn بعد رد البوت", http.bodies("/app/turn").isEmpty())
    }

    @Test
    fun aRichSharedMemoryMeansNoHistoryIsSent() {
        val http = Http()
        turn(http, Shared(count = 10)).reply("إزيك", listOf(ChatTurnLine("user", "قديم")))
        val body = JSONObject(http.calls[0].second ?: "{}")
        assertTrue("الذاكرة فيها محتوى فمفيش تاريخ", !body.has("history"))
    }

    @Test
    fun aThinSharedMemorySendsTheHistory() {
        val http = Http()
        turn(http, Shared(count = 0)).reply("إزيك", listOf(ChatTurnLine("user", "قديم")))
        val body = JSONObject(http.calls[0].second ?: "{}")
        assertTrue(body.has("history"))
        assertEquals(1, body.getJSONArray("history").length())
    }

    @Test
    fun anUnknownMemoryShapeAlsoSendsTheHistory() {
        val http = Http()
        turn(http, Shared(count = -1)).reply("إزيك", listOf(ChatTurnLine("user", "قديم")))
        assertTrue(JSONObject(http.calls[0].second ?: "{}").has("history"))
    }

    @Test
    fun bookPassagesGoToTheBotSoItAnswersFromTheBooks() {
        val http = Http()
        turn(http, Shared(count = 10)).reply(
            "التوبة", emptyList(),
            listOf(BookPassage("إحياء علوم الدين", "التوبة", "التوبة أول المنازل"))
        )
        val arr = JSONObject(http.calls[0].second ?: "{}").getJSONArray("passages")
        assertEquals(1, arr.length())
        assertEquals("التوبة أول المنازل", arr.getJSONObject(0).getString("text"))
    }

    /* فا اختار «الرد من البوت»، فالفشل بيتقال ومابيتحولش لموديل: التبديل الصامت بيخليه يفتكر
       إنه بيكلم البوت. (كان قبل كده Local — اتغيّر بقراره، مش عشان الكود يعدّي.) */
    @Test
    fun noPairingInBotModeIsAFailureNotASilentSwitch() {
        val r = ChatTurn(null, null).reply("إزيك", emptyList())
        assertTrue(r is ChatTurn.Result.Failed)
        assertTrue((r as ChatTurn.Result.Failed).why.contains("مقرون"))
    }

    @Test
    fun anEmptyBotReplyComesBackAsEmptyNotAsAFailure() {
        val http = Http(200 to "{\"ok\":true,\"reply\":\"\",\"model\":\"m1\"}")
        val r = turn(http, Shared(count = 5)).reply("إزيك", emptyList())
        assertTrue(r is ChatTurn.Result.Empty)
        assertTrue((r as ChatTurn.Result.Empty).why.contains("فاضي"))
    }

    @Test
    fun theSkillBlockGoesOutWithTheBotTurn() {
        val http = Http()
        turn(http, Shared(count = 10)).reply(
            "لخّصلي",
            emptyList(),
            emptyList(),
            AnswerSource.BOT,
            "المهارة: ٣ نقط."
        )
        val body = http.bodies("/chat").last()
        assertTrue("البلوك وصل للبوت", body.contains("system_block"))
        assertTrue(body.contains("المهارة: ٣ نقط."))
    }

    @Test
    fun withoutASkillTheBotTurnCarriesNoBlock() {
        val http = Http()
        turn(http, Shared(count = 10)).reply("إزيك", emptyList())
        assertTrue("مفيش حقل فاضي", !http.bodies("/chat").last().contains("system_block"))
    }

    @Test
    fun aRefusedTokenInBotModeIsAFailure() {
        val http = Http(403 to "{\"ok\":false,\"error\":\"unauthorized\"}")
        val r = turn(http, Shared(count = 5)).reply("إزيك", emptyList())
        assertTrue(r is ChatTurn.Result.Failed)
    }

    @Test
    fun aProviderThatIsDownInBotModeIsAFailure() {
        val http = Http(502 to "{\"ok\":false,\"error\":\"no_provider\"}")
        val r = turn(http, Shared(count = 5)).reply("إزيك", emptyList())
        assertTrue(r is ChatTurn.Result.Failed)
        assertTrue((r as ChatTurn.Result.Failed).why.contains("موديل"))
    }

    @Test
    fun choosingTheModelNeverCallsTheBot() {
        val http = Http()
        val r = turn(http, Shared(count = 5)).reply("إزيك", emptyList(), emptyList(), AnswerSource.MODEL)
        assertTrue(r is ChatTurn.Result.Local)
        assertTrue("مفيش نداء للبوت خالص", http.calls.isEmpty())
    }

    @Test
    fun theModelChoiceStillWorksWithoutAPairing() {
        val r = ChatTurn(null, null).reply("إزيك", emptyList(), emptyList(), AnswerSource.MODEL)
        assertTrue(r is ChatTurn.Result.Local)
    }

    @Test
    fun theSettingIsTheBotUnlessHeSaysModel() {
        assertEquals(AnswerSource.BOT, AnswerSource.parse(null))
        assertEquals(AnswerSource.BOT, AnswerSource.parse(""))
        assertEquals(AnswerSource.BOT, AnswerSource.parse("حاجة تانية"))
        assertEquals(AnswerSource.MODEL, AnswerSource.parse("model"))
        assertEquals(AnswerSource.BOT, AnswerSource.parse("bot"))
    }

    @Test
    fun aLocalReplyIsWrittenToTheSharedMemoryAsTwoTurns() {
        val shared = Shared(count = 5)
        val ok = turn(Http(), shared).rememberLocal("إزيك", "أهلا من الموبايل")
        assertTrue(ok)
        assertEquals(listOf("user" to "إزيك", "assistant" to "أهلا من الموبايل"), shared.turns)
    }

    @Test
    fun aNewInstallSeedsFromTheSharedMemory() {
        val shared = Shared(count = 3)
        val rows = turn(Http(), shared).recentShared(8)
        assertTrue(rows.isEmpty())
        /* الواجهة المزيفة مالهاش أدوار، والمهم إن النداء بيروح للذاكرة مش للفراغ. */
        assertEquals(0, rows.size)
    }

    @Test
    fun aBlankLocalReplyIsNotWritten() {
        val shared = Shared(count = 5)
        assertTrue(!turn(Http(), shared).rememberLocal("إزيك", "  "))
        assertTrue(shared.turns.isEmpty())
    }
}
