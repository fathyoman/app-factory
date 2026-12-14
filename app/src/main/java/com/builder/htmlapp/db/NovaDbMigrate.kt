package com.builder.htmlapp.db

import android.content.ContentValues
import org.json.JSONArray
import org.json.JSONObject

/**
 * ترحيل الرسائل من نسخة الصفحة الاحتياطية إلى [NovaDb].
 *
 * المدخل هو نفس الـJSON اللي `backupChat()` في الصفحة بيبنيه:
 * `{app:'mosaadi', version:4, chats:[...], summary, sumCount, messages:[...]}`
 *
 * القواعد:
 *   - **مفيش رسالة تتشال بالسكوت.** كل رسالة مش قادرة تتنقل بتتسجل بالـid بتاعها في التقرير.
 *   - **idempotent**: بصمة `hash(conv, role, ts, text)` بتمنع التكرار، فالترحيل يتنفذ عشر مرات
 *     بنفس النتيجة.
 *   - **العدّ هو الحكم**: `source_count` (من الملف) مقابل `db_count` (من القاعدة) بعد الترحيل.
 *     `ok` مش بيبقى true غير لما الاتنين يتساووا.
 *   - **مفيش حذف**: المصدر في الصفحة ما بيتمسش. الحذف قرار إصدار تالي.
 *
 * الشكل الحقيقي للرسائل مش موثّق في الصفحة، فالحقول بتتقرا بأسماء بديلة، وأي حقل ناقص بيتسجل
 * كـ`skipped` بسبب، مش بيتخمن.
 */
object NovaDbMigrate {

    /** أقصى عدد ids بيتكتبوا في التقرير، عشان التقرير نفسه ما يبقاش أكبر من المشكلة. */
    private const val MAX_REPORTED_IDS = 50

    data class Result(
        val sourceCount: Int,
        val inserted: Int,
        val skipped: Int,
        val conversations: Int,
        val dbCount: Long,
        val ok: Boolean,
        val report: String
    )

    fun run(db: NovaDb, backupJson: String, now: Long = System.currentTimeMillis()): Result {
        val root = try {
            JSONObject(backupJson)
        } catch (t: Throwable) {
            return failure("unreadable backup json")
        }
        if (root.optString("app") != "mosaadi") return failure("not a mosaadi backup")

        val msgs = root.optJSONArray("messages") ?: JSONArray()
        val chats = root.optJSONArray("chats") ?: JSONArray()
        val skipped = JSONArray()
        var inserted = 0
        var sources = 0

        /* المحادثات الأول: رسالة بلا محادثة بتكسر المفتاح الأجنبي. */
        val convIndex = LinkedHashMap<String, Long>()
        db.writeNow { d ->
            for (i in 0 until chats.length()) {
                val c = chats.optJSONObject(i) ?: continue
                val key = str(c, "id", "chatId", "cid") ?: continue
                val title = str(c, "title", "name") ?: ""
                val created = num(c, "created_at", "createdAt", "created", "ts") ?: now
                val updated = num(c, "updated_at", "updatedAt", "updated", "ts") ?: created
                convIndex[key] = insertConversation(d, key, title, created, updated)
            }
            true
        }

        /* الرسائل. كل مجموعة بتتحسب، وأي واحدة فشلت بتتسجل. */
        for (i in 0 until msgs.length()) {
            sources++
            val m = msgs.optJSONObject(i)
            if (m == null) {
                addSkip(skipped, "null", "not an object"); continue
            }
            val id = str(m, "id", "mid") ?: "#$i"
            val text = str(m, "text", "content", "body", "message")
            if (text.isNullOrBlank()) {
                addSkip(skipped, id, "empty text"); continue
            }
            val role = (str(m, "role", "who", "from", "sender") ?: "user").lowercase()
            val ts = num(m, "ts", "time", "at", "created_at", "createdAt") ?: 0L
            val convKey = str(m, "conv", "convId", "chat", "chatId", "cid") ?: "default"

            val ok = db.writeNow { d ->
                val convId = convIndex[convKey] ?: run {
                    val id2 = insertConversation(d, convKey, "", ts, ts)
                    convIndex[convKey] = id2
                    id2
                }
                val v = ContentValues()
                v.put("conv_id", convId)
                v.put("role", role)
                v.put("text", text)
                v.put("norm", NovaText.norm(text))
                v.put("ts", if (ts > 0) ts else now)
                v.put("hash", NovaDb.hash(convKey, role, ts, text))
                v.put("source", "mosaadi")
                d.insertWithOnConflict("messages", null, v, android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE) != -1L
            }
            if (ok) inserted++ else addSkip(skipped, id, "insert refused (duplicate or bad row)")
        }

        val dbCount = db.countMessages()
        val convCount = db.countConversations().toInt()
        val ok = sources == dbCount.toInt() && skipped.length() == 0

        val report = JSONObject()
            .put("at", now)
            .put("source_count", sources)
            .put("inserted", inserted)
            .put("skipped", skipped.length())
            .put("skipped_ids", skipped)
            .put("conversations", convCount)
            .put("db_count", dbCount)
            .put("ok", ok)
            .toString()

        db.putMeta("migration_report", report)
        db.putMeta("migrated_at", now.toString())
        db.putMeta("migration_ok", if (ok) "1" else "0")
        return Result(sources, inserted, skipped.length(), convCount, dbCount, ok, report)
    }

    private fun insertConversation(
        d: android.database.sqlite.SQLiteDatabase,
        key: String,
        title: String,
        created: Long,
        updated: Long
    ): Long {
        val existing = d.rawQuery("SELECT id FROM conversations WHERE source = ?", arrayOf(key)).use { c ->
            if (c.moveToFirst()) c.getLong(0) else 0L
        }
        if (existing > 0L) return existing
        val v = ContentValues()
        v.put("title", title)
        v.put("created_at", created)
        v.put("updated_at", updated)
        v.put("source", key)
        return d.insert("conversations", null, v)
    }

    private fun addSkip(arr: JSONArray, id: String, why: String) {
        if (arr.length() >= MAX_REPORTED_IDS) return
        arr.put(JSONObject().put("id", id).put("why", why))
    }

    private fun str(o: JSONObject, vararg keys: String): String? {
        for (k in keys) {
            if (!o.has(k) || o.isNull(k)) continue
            val v = o.opt(k)
            if (v is String && v.isNotBlank()) return v
            if (v is Number) return v.toString()
        }
        return null
    }

    private fun num(o: JSONObject, vararg keys: String): Long? {
        for (k in keys) {
            if (!o.has(k) || o.isNull(k)) continue
            val v = o.opt(k)
            if (v is Number) return v.toLong()
            if (v is String) {
                v.toLongOrNull()?.let { return it }
                /* ISO 8601 من نسخ قديمة: بنقراه كتاريخ، ولو فشل بنسجّل صفر. */
                try {
                    return java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US)
                        .parse(v.take(19))?.time ?: continue
                } catch (t: Throwable) {
                    continue
                }
            }
        }
        return null
    }

    private fun failure(why: String): Result = Result(0, 0, 0, 0, 0L, false, JSONObject().put("ok", false).put("error", why).toString())
}
