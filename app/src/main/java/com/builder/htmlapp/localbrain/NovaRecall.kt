package com.builder.htmlapp.localbrain

import android.app.Activity
import android.webkit.JavascriptInterface
import com.builder.htmlapp.access.TrustedCaller
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * The page's door to the local memory database.
 *
 * The page already keeps every message in IndexedDB; this writes the same messages into SQLite
 * beside it, so a search can run over them later. Nothing here reads IndexedDB and nothing here
 * deletes it: the page stays the source of truth, and a failure in this class only means the copy
 * is missing, never that the conversation is.
 *
 * Every call answers immediately. The write itself happens on one background thread, because a
 * JavaScript bridge call blocks the page until the Java method returns, and a disk write on the
 * page's thread would show up as a stutter while someone is typing.
 */
class NovaRecall(private val activity: Activity, private val trusted: TrustedCaller) {

    private val store by lazy { SqliteMemoryStore(activity.applicationContext) }
    private val io = Executors.newSingleThreadExecutor { r ->
        Thread(r, "nova-recall").apply { isDaemon = true }
    }

    @Volatile private var written = 0
    @Volatile private var failed = 0
    @Volatile private var lastError: String = ""

    private fun hashOf(conv: String, role: String, text: String, ts: Long): String =
        (conv + "\u0001" + role + "\u0001" + ts + "\u0001" + text).hashCode().toString(16) + "-" + text.length

    /** One message, written beside IndexedDB. Answers at once; the write lands on the io thread. */
    @JavascriptInterface fun add(conv: String, role: String, text: String, ts: Long): Boolean {
        if (!trusted.ok()) { return false }
        if (text.isEmpty()) { return false }
        val c = if (conv.isEmpty()) "c0" else conv
        io.execute {
            try {
                store.insert(c, null, hashOf(c, role, text, ts), role, text, ts)
                written++
            } catch (t: Throwable) {
                failed++
                lastError = (t.message ?: t.javaClass.simpleName).take(160)
            }
        }
        return true
    }

    /**
     * A batch from the one-time move of the old IndexedDB history. Rows already there are ignored by
     * the unique hash, so a half-finished move can simply be run again. Returns how many rows the
     * batch carried, not how many were new: the page counts what it sent.
     */
    @JavascriptInterface fun addBatch(json: String): Int {
        if (!trusted.ok()) return -2; synchronized(batchLock) {
            if (batchPending) return -1
            if (batchPayload == json && batchResult >= 0) return batchResult
            if (batchPayload == json && batchResult == -2 && !batchFailureReported) { batchFailureReported = true; return -2 }
            batchPayload = json; batchPending = true; batchResult = -1; batchFailureReported = false
            try { io.execute {
                var count = 0; try {
                    val arr = JSONArray(json)
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val conv = o.optString("c", "c0").ifEmpty { "c0" }; val role = o.optString("r", "user")
                        val text = o.optString("t", ""); val ts = o.optLong("ts", 0L)
                        if (text.isEmpty()) continue
                        store.insert(conv, null, hashOf(conv, role, text, ts), role, text, ts); count++
                    }
                    written += count; synchronized(batchLock) { batchResult = count; batchPending = false }
                } catch (t: Throwable) { failed++; lastError = (t.message ?: t.javaClass.simpleName).take(160); synchronized(batchLock) { batchResult = -2; batchPending = false } }
            } } catch (t: Throwable) { failed++; lastError = (t.message ?: t.javaClass.simpleName).take(160); batchResult = -2; batchPending = false }
            return -1
        }
    }

    @JavascriptInterface fun count(): Int = try { store.countAll() } catch (t: Throwable) { -1 }

    /** ملخص اليوم. بيتكتب بعد الملخص المتدرّج، وملخص نفس اليوم بيستبدل نفسه. */
    @JavascriptInterface fun day(day: String, summary: String): Boolean {
        if (!trusted.ok()) { return false }
        if (day.isEmpty() || summary.isEmpty()) { return false }
        return try {
            store.putDay(day, summary, System.currentTimeMillis())
        } catch (t: Throwable) {
            failed++
            lastError = (t.message ?: t.javaClass.simpleName).take(160)
            false
        }
    }

    @JavascriptInterface fun daysCount(): Int = try { store.daysCount() } catch (t: Throwable) { -1 }

    /** بحث في الرسايل: بيرجع JSON بمقطع لكل نتيجة (الدور، النص، الوقت) وبـFTS5 موجود ولا لأ. */
    @JavascriptInterface fun search(query: String, limit: Int): String {
        if (!trusted.ok()) { return "[]" }
        return try {
            val arr = JSONArray()
            val found = store.search(query, limit)
            /* السطر بيتكتب قبل الرد: لو الرد طلع غلط بعد كده، السؤال والنتايج بيفضلوا موجودين. */
            try { store.logRecall(query, found, null, if (store.ftsReady) "fts" else "like", false) } catch (t: Throwable) { }
            for (m in found) {
                val o = JSONObject()
                o.put("r", m.role)
                o.put("t", m.content.take(600))
                o.put("ts", m.ts)
                arr.put(o)
            }
            arr.toString()
        } catch (t: Throwable) {
            failed++
            lastError = (t.message ?: t.javaClass.simpleName).take(160)
            "[]"
        }
    }

    /** هل الجهاز ده فيه FTS5؟ التشخيص بيقوله بدل ما البحث يبان دلالي وهو LIKE. */
    @JavascriptInterface fun fts(): Boolean = try { store.ftsReady } catch (t: Throwable) { false }

    /**
     * حقيقة قالها فتحي بنفسه. مش للاستنتاج: النموذج بينده هنا لما فتحي يقول تفضيل أو قاعدة،
     * والقاعدة القديمة اللي بنفس المفتاح بتتعلّم superseded بدل ما تتمسح.
     * بيرجّع "ok:<عدد اللي اتعلّم superseded>" أو "err:<السبب>".
     */
    @JavascriptInterface fun factAdd(json: String): String {
        if (!trusted.ok()) { return "err:not-trusted" }
        return try {
            val o = JSONObject(json)
            val kind = o.optString("kind", "pref")
            val f = Facts.of(kind, o.optString("key", ""), o.optString("value", ""), o.optInt("importance", 5), System.currentTimeMillis())
                ?: return "err:empty"
            val n = store.putFact(f)
            if (n < 0) { "err:db" } else { "ok:" + n }
        } catch (t: Throwable) {
            failed++
            lastError = (t.message ?: t.javaClass.simpleName).take(160)
            "err:" + lastError
        }
    }

    /** الحقائق الشغالة: اللي قالها فتحي ولسه صح. اللي اتعلّم superseded مابيرجعش. */
    @JavascriptInterface fun factActive(limit: Int): String {
        if (!trusted.ok()) { return "[]" }
        return try {
            val arr = JSONArray()
            for (f in store.activeFacts(limit)) {
                val o = JSONObject()
                o.put("k", f.key)
                o.put("v", f.value)
                o.put("i", f.importance)
                o.put("ts", f.lastSeen)
                arr.put(o)
            }
            arr.toString()
        } catch (t: Throwable) { "[]" }
    }

    /** كام حقيقة شغالة وكام وصلة: أرقام من القاعدة، والتشخيص بيعرضهم. */
    private fun factCount(): Int = try { store.activeFacts(200).size } catch (t: Throwable) { -1 }
    private fun linkCount(): Int = try { store.linkCount() } catch (t: Throwable) { -1 }

    /** كام استعلام اتسجل في سجل الاسترجاع: الرقم من القاعدة، مش عدّاد في الذاكرة. */
    private fun recallCount(): Int = try { store.recallCount() } catch (t: Throwable) { -1 }

    /** What the page shows in the diagnostic: how many writes landed, and why the rest did not. */
    @JavascriptInterface fun stats(): String =
        "{\"written\":" + written + ",\"failed\":" + failed + ",\"recalls\":" + recallCount() +
            ",\"facts\":" + factCount() + ",\"links\":" + linkCount() + ",\"last\":\"" +
            lastError.replace("\\", "\\\\").replace("\"", "'") + "\"}"
    /* One asynchronous, idempotent batch at a time. -1 = pending, -2 = failed, >=0 = completed rows. */
    private val batchLock = Any()
    @Volatile private var batchPending = false
    @Volatile private var batchPayload = ""
    @Volatile private var batchResult = 0
    @Volatile private var batchFailureReported = false

}
