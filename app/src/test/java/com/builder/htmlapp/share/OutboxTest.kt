package com.builder.htmlapp.share

import com.builder.htmlapp.share.core.Outbox
import com.builder.htmlapp.share.core.OutboxItem
import com.builder.htmlapp.share.core.OutboxKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OutboxTest {

    private fun link(id: String, at: Long, url: String) =
        OutboxItem(id = id, createdAt = at, kind = OutboxKind.LINK, url = url, excerpt = "نص", sourcePackage = "com.facebook.katana")

    private fun image(id: String, at: Long, path: String) =
        OutboxItem(id = id, createdAt = at, kind = OutboxKind.IMAGE, imagePath = path, excerpt = "نص", sourcePackage = "com.facebook.katana")

    @Test fun keepsArrivalOrder() {
        var items = emptyList<OutboxItem>()
        items = Outbox.enqueue(items, link("b", 2000, "https://x/2"))
        items = Outbox.enqueue(items, link("a", 1000, "https://x/1"))
        assertEquals(listOf("a", "b"), items.map { it.id })
    }

    @Test fun dropsTheSameTapTwice() {
        var items = emptyList<OutboxItem>()
        items = Outbox.enqueue(items, link("a", 1000, "https://x/1"))
        items = Outbox.enqueue(items, link("b", 1500, "https://x/1"))
        assertEquals(1, items.size)
    }

    @Test fun sameUrlAfterWindowIsNew() {
        var items = emptyList<OutboxItem>()
        items = Outbox.enqueue(items, link("a", 1000, "https://x/1"))
        items = Outbox.enqueue(items, link("b", 1000 + Outbox.DEDUPE_WINDOW_MS + 1, "https://x/1"))
        assertEquals(2, items.size)
    }

    @Test fun imagesDedupeByPath() {
        var items = emptyList<OutboxItem>()
        items = Outbox.enqueue(items, image("a", 1000, "/f/1.jpg"))
        items = Outbox.enqueue(items, image("b", 1100, "/f/1.jpg"))
        assertEquals(1, items.size)
    }

    @Test fun dueOnlyReadyItems() {
        val items = listOf(
            link("a", 1000, "https://x/1").copy(nextAttemptAt = 1000),
            link("b", 2000, "https://x/2").copy(nextAttemptAt = 9000)
        )
        assertEquals(listOf("a"), Outbox.due(items, 5000).map { it.id })
    }

    @Test fun failureBacksOffAndRetries() {
        var items = listOf(link("a", 1000, "https://x/1"))
        items = Outbox.onFailure(items, "a", 2000)
        assertEquals(1, items[0].attempts)
        assertEquals(2000 + 30_000L, items[0].nextAttemptAt)
        assertTrue(Outbox.due(items, 2000).isEmpty())
        assertEquals(listOf("a"), Outbox.due(items, 2000 + 30_000L).map { it.id })
    }

    @Test fun successRemoves() {
        var items = listOf(link("a", 1000, "https://x/1"), link("b", 2000, "https://x/2"))
        items = Outbox.onSuccess(items, "a")
        assertEquals(listOf("b"), items.map { it.id })
    }

    @Test fun givesUpAfterMaxAttempts() {
        var items = listOf(link("a", 1000, "https://x/1"))
        var now = 1000L
        repeat(Outbox.MAX_ATTEMPTS) {
            items = Outbox.onFailure(items, "a", now)
            now += 3_600_000L
        }
        assertEquals(Outbox.MAX_ATTEMPTS, items[0].attempts)
        assertEquals(1, Outbox.deadLetters(items).size)
        assertTrue(Outbox.due(items, now).isEmpty())
    }

    @Test fun nextDelayIsTheSoonest() {
        assertNull(Outbox.nextAttemptDelayMs(emptyList(), 1000))
        val items = listOf(
            link("a", 1000, "https://x/1").copy(nextAttemptAt = 5000),
            link("b", 2000, "https://x/2").copy(nextAttemptAt = 3000)
        )
        assertEquals(2000L, Outbox.nextAttemptDelayMs(items, 1000))
        assertEquals(0L, Outbox.nextAttemptDelayMs(items, 9000))
    }

    @Test fun backoffScheduleIsMonotonic() {
        var last = -1L
        for (a in 1..Outbox.MAX_ATTEMPTS) {
            val b = Outbox.backoffMs(a)
            assertTrue(b >= last)
            last = b
        }
        assertEquals(0L, Outbox.backoffMs(0))
    }

    @Test fun idsSortInTimeOrder() {
        var items = emptyList<OutboxItem>()
        val i1 = Outbox.newId(1_700_000_000_000L, items)
        items = items + link(i1, 1_700_000_000_000L, "https://x/1")
        val i2 = Outbox.newId(1_700_000_000_001L, items)
        assertTrue(i2 > i1)
        assertNotNull(Outbox.newId(1_700_000_000_000L, items))
    }
}
