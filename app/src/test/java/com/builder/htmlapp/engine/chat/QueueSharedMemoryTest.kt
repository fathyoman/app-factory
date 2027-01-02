package com.builder.htmlapp.engine.chat

import com.builder.htmlapp.engine.queue.CommandQueueClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** قراءة /app/context: بنفهم الشكل اللي بيدينا، وبنقول «مش معروف» لو مش مفهوم. */
class QueueSharedMemoryTest {

    private class Http(var context: Pair<Int, String> = 200 to "{\"ok\":true,\"turns\":[]}") {
        val calls = ArrayList<Pair<String, String?>>()
        fun send(method: String, url: String, body: String?): Pair<Int, String> {
            calls.add(url to body)
            return if (url.contains("/app/context")) context else 200 to "{\"ok\":true}"
        }
    }

    private fun memory(http: Http) =
        QueueSharedMemory(CommandQueueClient("https://q.example", "T", http::send))

    @Test
    fun theTurnsArrayIsCounted() {
        val http = Http(200 to "{\"ok\":true,\"turns\":[{\"role\":\"user\",\"text\":\"أ\"},{\"role\":\"assistant\",\"text\":\"ب\"}]}")
        assertEquals(2, memory(http).contextCount())
    }

    @Test
    fun aShapeWeDoNotKnowIsNotZero() {
        val http = Http(200 to "{\"ok\":true,\"something_else\":true}")
        assertEquals(-1, memory(http).contextCount())
    }

    @Test
    fun aRefusedContextIsNotZeroEither() {
        assertEquals(-1, memory(Http(403 to "{\"ok\":false}")).contextCount())
    }

    @Test
    fun theRecentTurnsComeBackInOrderWithRolesMapped() {
        val http = Http(
            200 to "{\"ok\":true,\"turns\":[" +
                "{\"role\":\"user\",\"text\":\"إزيك\"}," +
                "{\"role\":\"nova\",\"content\":\"أهلا\"}," +
                "{\"role\":\"system\",\"text\":\"اتشال\"}]}"
        )
        val rows = memory(http).recent(10)
        assertEquals(2, rows.size)
        assertEquals(ChatTurnLine("user", "إزيك"), rows[0])
        assertEquals(ChatTurnLine("assistant", "أهلا"), rows[1])
    }

    @Test
    fun theLimitKeepsTheNewest() {
        val http = Http(
            200 to "{\"ok\":true,\"turns\":[" +
                "{\"role\":\"user\",\"text\":\"1\"},{\"role\":\"user\",\"text\":\"2\"},{\"role\":\"user\",\"text\":\"3\"}]}"
        )
        val rows = memory(http).recent(2)
        assertEquals(listOf("2", "3"), rows.map { it.content })
    }

    @Test
    fun writingATurnGoesToAppTurn() {
        val http = Http()
        assertTrue(memory(http).turn("user", "إزيك"))
        assertTrue(http.calls.last().first.endsWith("/app/turn"))
        assertTrue((http.calls.last().second ?: "").contains("\"role\":\"user\""))
    }
}
