package com.fathyoman.appfactory

import com.builder.htmlapp.share.core.Outbox
import com.builder.htmlapp.share.core.OutboxItem
import com.builder.htmlapp.share.core.OutboxKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A capture whose file is gone must not be reported as sent, and must not vanish from the queue.
 * The old code returned "sent" for a missing payload, so the item was deleted and the person was
 * never told their photo never went anywhere.
 */
class OutboxMissingPayloadTest {

    private fun img(id: String, at: Long = 1_000L) =
        OutboxItem(id = id, createdAt = at, kind = OutboxKind.IMAGE, imagePath = "/tmp/gone-$id.ogg")

    @Test
    fun a_missing_payload_is_recorded_and_kept() {
        val items = listOf(img("a"))
        val marked = Outbox.markMissing(items, "a", 5_000L)
        assertEquals(1, marked.size)
        assertEquals(5_000L, marked[0].missingSince)
        assertEquals(1, Outbox.missingPayload(marked).size)
        assertEquals(0, Outbox.deadLetters(marked).size)
    }

    @Test
    fun a_missing_payload_is_not_due_again() {
        val marked = Outbox.markMissing(listOf(img("a")), "a", 5_000L)
        assertTrue("it must not be retried as if it could work", Outbox.due(marked, 10_000_000L).isEmpty())
    }

    @Test
    fun marking_twice_keeps_the_first_time() {
        val once = Outbox.markMissing(listOf(img("a")), "a", 5_000L)
        val twice = Outbox.markMissing(once, "a", 9_000L)
        assertEquals(5_000L, twice[0].missingSince)
    }

    @Test
    fun a_healthy_item_is_untouched() {
        val items = listOf(img("a"), img("b"))
        val marked = Outbox.markMissing(items, "a", 5_000L)
        assertEquals(0L, marked.first { it.id == "b" }.missingSince)
        assertEquals(1, Outbox.due(marked, 10_000L).size)
    }
}
