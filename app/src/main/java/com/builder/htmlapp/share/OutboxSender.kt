package com.builder.htmlapp.share

import android.content.Context
import com.builder.htmlapp.NovaTelegram
import com.builder.htmlapp.share.core.CaptureMessage
import com.builder.htmlapp.share.core.Outbox
import com.builder.htmlapp.share.core.OutboxItem
import com.builder.htmlapp.share.core.OutboxKind
import org.json.JSONObject
import java.io.File

/**
 * Drains the outbox through the Telegram client Nova already has (NovaTelegram).
 * Nothing is deleted until Telegram answers ok:true.
 */
class OutboxSender(ctx: Context) {

    private val app = ctx.applicationContext
    private val store = OutboxStore(app)
    private val tg = NovaTelegram.get(app)

    /** Sends everything that is due. Returns how many landed. */
    fun drain(now: Long = System.currentTimeMillis()): Int {
        var sent = 0
        var items = store.load()
        for (item in Outbox.due(items, now)) {
            /* المرفق الضايع مش بيتحسب مرسل ومابيتحذفش: بيتسجل بحالته ويفضل ظاهر. */
            if (!hasPayload(item)) {
                items = Outbox.markMissing(items, item.id, now)
                store.save(items.first { it.id == item.id })
                continue
            }
            val ok = trySend(item)
            if (ok) {
                store.delete(item.id)
                deletePayload(item)
                sent++
            } else {
                items = Outbox.onFailure(items, item.id, now)
                store.save(items.first { it.id == item.id })
            }
        }
        return sent
    }

    /** One item, one attempt. Used by the live session, which sends as it goes. */
    fun sendNow(item: OutboxItem): Boolean {
        if (!hasPayload(item)) {
            store.save(Outbox.markMissing(listOf(item), item.id, System.currentTimeMillis()).first())
            return false
        }
        val ok = trySend(item)
        if (ok) {
            store.delete(item.id)
            deletePayload(item)
        } else {
            store.save(Outbox.onFailure(listOf(item), item.id, System.currentTimeMillis()).first())
        }
        return ok
    }

    private fun trySend(item: OutboxItem): Boolean {
        val result = when (item.kind) {
            OutboxKind.LINK -> tg.send(CaptureMessage.forLink(item.url, item.excerpt, item.sourcePackage))
            OutboxKind.IMAGE -> {
                val f = store.payloadFile(item.imagePath)
                /* لو الملف مش موجود، محاولة الإرسال نفسها مش بتتعمل — والقرار فوق في drain/sendNow. */
                if (!f.isFile) return false
                if (item.imagePath.endsWith(".ogg")) {
                    tg.sendVoice(f, CaptureMessage.forImage(item.excerpt, item.sourcePackage))
                } else {
                    tg.sendPhoto(f, CaptureMessage.forImage(item.excerpt, item.sourcePackage))
                }
            }
        }
        return try {
            JSONObject(result.toString()).optBoolean("ok", false)
        } catch (_: Exception) {
            false
        }
    }

    private fun deletePayload(item: OutboxItem) {
        if (item.imagePath.isNotEmpty()) store.payloadFile(item.imagePath).delete()
    }

    /** Plain text, used for a transcript that does not need the audio behind it. */
    fun sendText(text: String): Boolean = ok(tg.send(text))

    /** A voice note with a caption (the transcript when confidence was low). */
    fun sendVoice(file: File, caption: String): Boolean = ok(tg.sendVoice(file, caption))

    private fun ok(raw: String): Boolean = try {
        JSONObject(raw.toString()).optBoolean("ok", false)
    } catch (_: Exception) {
        false
    }

    fun pending(): Int = store.load().size

    /** المرفقات الضايعة: بتتعرض للمستخدم، ومش بتتحسب ضمن اللي مستني يتبعت. */
    fun missingCount(): Int = Outbox.missingPayload(store.load()).size

    fun hasPayload(item: OutboxItem): Boolean =
        item.imagePath.isEmpty() || File(store.payloadFile(item.imagePath).absolutePath).isFile
}
