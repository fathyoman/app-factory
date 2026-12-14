package com.builder.htmlapp.db

import android.content.Context
import android.webkit.JavascriptInterface
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.BooleanSupplier

/**
 * جسر `window.NovaDb` للصفحة.
 *
 * نفس قواعد باقي الجسور: كل نداء بيتأكد من [trusted]، وأي استثناء بيرجع `{}` أو `[]` بدل ما
 * يوقّع الصفحة.
 *
 * الترحيل **مش** بيتنفذ على خيط الصفحة: عشرين ألف رسالة ممكن تاخد ثواني، والصفحة مش هتستنى.
 * `importBackup` بيبدأ شغل واحد بس (single flight) ويرجع `{"status":"started"}`، والصفحة بتسأل
 * `status()` لحد ما تلاقي `{"done":true,...}`.
 *
 *   importBackup(json)          → {"status":"started"|"already"|"running"}
 *   status()                    → {"done":bool, "report":{...}?}
 *   conversations(limit)        → [{id,title,updated_at,count}]
 *   messages(convId,limit,beforeTs) → [{id,role,text,ts}]
 *   search(query,limit)         → [{id,conv_id,role,text,ts}]
 *   meta()                      → {key:value}
 *   count()                     → عدد الرسائل
 */
class NovaDbBridge(
    context: Context,
    private val trusted: BooleanSupplier
) {

    private val app = context.applicationContext
    private val db by lazy { NovaDb(app) }
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "nova-db-migrate").apply { isDaemon = true } }

    @Volatile private var running = false
    @Volatile private var done = false

    private val started = AtomicBoolean(false)

    @JavascriptInterface
    fun importBackup(json: String): String {
        if (!trusted.asBoolean) return "{}"
        if (done) return JSONObject().put("status", "already").toString()
        if (running) return JSONObject().put("status", "running").toString()
        if (json.length > MAX_BACKUP) return JSONObject().put("status", "too-big").toString()
        running = true
        worker.execute {
            try {
                NovaDbMigrate.run(db, json)
            } catch (t: Throwable) {
                try {
                    db.putMeta("migration_report", JSONObject().put("ok", false).put("error", t.javaClass.simpleName).toString())
                } catch (ignored: Throwable) {
                }
            } finally {
                running = false
                done = true
            }
        }
        return JSONObject().put("status", "started").toString()
    }

    @JavascriptInterface
    fun status(): String {
        if (!trusted.asBoolean) return "{}"
        val o = JSONObject().put("done", done).put("running", running)
        val report = try {
            db.metaValue("migration_report")
        } catch (t: Throwable) {
            null
        }
        if (report != null) {
            try {
                o.put("report", JSONObject(report))
            } catch (t: Throwable) {
            }
        }
        return o.toString()
    }

    @JavascriptInterface
    fun conversations(limit: Int): String = guard("[]") { db.conversations(limit.coerceIn(1, 500)) }

    @JavascriptInterface
    fun messages(convId: Long, limit: Int, beforeTs: Long): String =
        guard("[]") { db.messages(convId, limit.coerceIn(1, 1000), if (beforeTs <= 0) Long.MAX_VALUE else beforeTs) }

    @JavascriptInterface
    fun messagesFor(source: String, limit: Int): String =
        guard("[]") { db.messagesBySource(source.take(64), limit.coerceIn(1, 2000)) }

    @JavascriptInterface
    fun search(query: String, limit: Int): String = guard("[]") { db.search(query.take(120), limit.coerceIn(1, 200)) }

    @JavascriptInterface
    fun meta(): String = guard("{}") { db.meta() }

    @JavascriptInterface
    fun count(): Long = try {
        if (trusted.asBoolean) db.countMessages() else 0L
    } catch (t: Throwable) {
        0L
    }

    private inline fun guard(fallback: String, block: () -> String): String =
        if (!trusted.asBoolean) fallback else try {
            block()
        } catch (t: Throwable) {
            fallback
        }

    private companion object {
        /** سقف النسخة الاحتياطية اللي بنقبلها في الذاكرة: ٦٤ ميجا. أكبر من كده يتعمل على مراحل. */
        const val MAX_BACKUP = 64 * 1024 * 1024
    }
}
