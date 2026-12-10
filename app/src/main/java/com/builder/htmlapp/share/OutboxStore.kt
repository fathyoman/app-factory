package com.builder.htmlapp.share

import android.content.Context
import com.builder.htmlapp.share.core.OutboxItem
import com.builder.htmlapp.share.core.OutboxKind
import org.json.JSONObject
import java.io.File

/**
 * One JSON file per waiting capture, written with a temp file + rename so a phone that
 * dies mid-write never leaves half an item. Files are named by arrival time, so a plain
 * listing is already in order.
 */
class OutboxStore(ctx: Context) {

    /** Where payload files (screenshots, voice notes) and the queue live. */
    val dir = File(ctx.filesDir, "share_outbox").apply { mkdirs() }

    fun load(): List<OutboxItem> {
        val items = ArrayList<OutboxItem>()
        val files = dir.listFiles { f -> f.name.endsWith(".json") } ?: return items
        for (f in files.sortedBy { it.name }) {
            try {
                items.add(read(f))
            } catch (_: Exception) {
                // a broken file must not stop the rest of the queue
            }
        }
        return items.sortedWith(compareBy({ it.createdAt }, { it.id }))
    }

    fun save(item: OutboxItem) {
        val target = File(dir, item.id + ".json")
        val tmp = File(dir, item.id + ".json.tmp")
        tmp.writeText(toJson(item).toString(), Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        }
    }

    fun delete(id: String) {
        File(dir, id + ".json").delete()
    }

    /** Files that were saved next to an item (a screenshot, a voice note). */
    fun payloadFile(name: String): File = File(dir, name)

    fun newItem(
        now: Long,
        kind: OutboxKind,
        url: String,
        excerpt: String,
        imageName: String,
        sourcePackage: String
    ): OutboxItem = OutboxItem(
        id = com.builder.htmlapp.share.core.Outbox.newId(now, load()),
        createdAt = now,
        kind = kind,
        url = url,
        excerpt = excerpt,
        imagePath = imageName,
        sourcePackage = sourcePackage
    )

    private fun toJson(item: OutboxItem): JSONObject = JSONObject()
        .put("id", item.id)
        .put("createdAt", item.createdAt)
        .put("kind", item.kind.name)
        .put("url", item.url)
        .put("excerpt", item.excerpt)
        .put("imagePath", item.imagePath)
        .put("sourcePackage", item.sourcePackage)
        .put("attempts", item.attempts)
        .put("nextAttemptAt", item.nextAttemptAt)

    private fun read(f: File): OutboxItem {
        val o = JSONObject(f.readText())
        return OutboxItem(
            id = o.getString("id"),
            createdAt = o.getLong("createdAt"),
            kind = OutboxKind.valueOf(o.optString("kind", OutboxKind.LINK.name)),
            url = o.optString("url", ""),
            excerpt = o.optString("excerpt", ""),
            imagePath = o.optString("imagePath", ""),
            sourcePackage = o.optString("sourcePackage", ""),
            attempts = o.optInt("attempts", 0),
            nextAttemptAt = o.optLong("nextAttemptAt", 0L)
        )
    }
}
