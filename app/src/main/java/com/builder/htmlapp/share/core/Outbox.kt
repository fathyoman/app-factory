package com.builder.htmlapp.share.core

/**
 * A capture waiting to reach Telegram. Written to disk before the first send attempt,
 * removed only after Telegram said ok.
 */
enum class OutboxKind { LINK, IMAGE }

data class OutboxItem(
    val id: String,
    val createdAt: Long,
    val kind: OutboxKind,
    val url: String = "",
    val excerpt: String = "",
    val imagePath: String = "",
    val sourcePackage: String = "",
    val attempts: Int = 0,
    val nextAttemptAt: Long = 0L,
    /**
     * الملف اللي المفروض يتبعت مش موجود. بتتسجل وتفضل في الطابور ظاهرة للمستخدم،
     * وما بتتحذفش وما بتتحسبش نجاح.
     */
    val missingSince: Long = 0L
)

/**
 * Ordering, de-duplication and retry schedule for the outbox. Lists in, lists out:
 * the caller owns storage and the network, this owns the rules. No clock of its own.
 */
object Outbox {
    const val MAX_ATTEMPTS = 8
    const val DEDUPE_WINDOW_MS = 60_000L

    private val BACKOFF_MS = longArrayOf(30_000L, 120_000L, 600_000L, 1_800_000L, 3_600_000L, 7_200_000L)

    /** 0 before the first attempt, then 30s, 2m, 10m, 30m, 1h, 2h, 2h... */
    fun backoffMs(attempts: Int): Long =
        if (attempts <= 0) 0L else BACKOFF_MS[(attempts - 1).coerceAtMost(BACKOFF_MS.size - 1)]

    /** Sortable id: zero-padded millis then a counter, so file order is arrival order. */
    fun newId(now: Long, existing: List<OutboxItem>): String {
        val prefix = "%013d".format(now)
        val used = existing.count { it.id.startsWith(prefix) }
        return prefix + "-" + "%04d".format(used + 1)
    }

    fun dedupeKey(kind: OutboxKind, url: String, imagePath: String): String =
        if (kind == OutboxKind.LINK) "L:" + url.trim().lowercase() else "I:" + imagePath

    /** Adds [item] unless the same capture is already queued within the window. */
    fun enqueue(items: List<OutboxItem>, item: OutboxItem, windowMs: Long = DEDUPE_WINDOW_MS): List<OutboxItem> {
        val key = dedupeKey(item.kind, item.url, item.imagePath)
        val duplicate = items.any {
            it.createdAt >= item.createdAt - windowMs && dedupeKey(it.kind, it.url, it.imagePath) == key
        }
        if (duplicate) return items
        return (items + item).sortedWith(compareBy({ it.createdAt }, { it.id }))
    }

    /** Oldest first, ready to send, and not yet out of attempts. */
    fun due(items: List<OutboxItem>, now: Long): List<OutboxItem> =
        items.filter { it.attempts < MAX_ATTEMPTS && it.nextAttemptAt <= now && it.missingSince == 0L }
            .sortedWith(compareBy({ it.createdAt }, { it.id }))

    fun onSuccess(items: List<OutboxItem>, id: String): List<OutboxItem> = items.filterNot { it.id == id }

    fun onFailure(items: List<OutboxItem>, id: String, now: Long): List<OutboxItem> = items.map {
        if (it.id != id) it else {
            val attempts = it.attempts + 1
            it.copy(attempts = attempts, nextAttemptAt = now + backoffMs(attempts))
        }
    }

    /** Gave up after MAX_ATTEMPTS. Kept on disk so the user can see what never landed. */
    fun deadLetters(items: List<OutboxItem>): List<OutboxItem> = items.filter { it.attempts >= MAX_ATTEMPTS }

    /** المرفق مش موجود على القرص: بتتسجل بحالة ظاهرة ومابتتحذفش. */
    fun markMissing(items: List<OutboxItem>, id: String, now: Long): List<OutboxItem> = items.map {
        if (it.id != id || it.missingSince > 0L) it else it.copy(missingSince = now)
    }

    /** اللي مستني مرفق ضايع: بيتعرض للمستخدم. */
    fun missingPayload(items: List<OutboxItem>): List<OutboxItem> = items.filter { it.missingSince > 0L }

    /** How long until the next item is due; null when nothing is waiting. */
    fun nextAttemptDelayMs(items: List<OutboxItem>, now: Long): Long? {
        val live = items.filter { it.attempts < MAX_ATTEMPTS }
        if (live.isEmpty()) return null
        return (live.minOf { it.nextAttemptAt } - now).coerceAtLeast(0L)
    }
}
