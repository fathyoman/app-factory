package com.builder.htmlapp.localbrain

import android.app.Activity
import android.webkit.JavascriptInterface
import com.builder.htmlapp.access.TrustedCaller
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * The page's door to the memory layer: index, search, status.
 *
 * The page never chooses a backend and never learns a model name by accident: it asks for results
 * and for the status, and the status says which of the three served and why. Swapping the chat
 * model changes nothing here, and nothing here is called by the chat model.
 *
 * Writes go to one background thread because a bridge call blocks the page. Search answers on the
 * calling thread: the page is waiting for the hits, and an answer that arrives later is no answer.
 */
class MemoryBridge(private val activity: Activity, private val trusted: TrustedCaller) {

    private val ctx = activity.applicationContext
    private val store by lazy { SqliteMemoryStore(ctx) }
    private val vecs by lazy { SqliteVecStore(store) }
    private val install by lazy { EmbedInstall(ctx) }
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "nova-mem").apply { isDaemon = true } }

    @Volatile private var embedder: OnnxEmbedder? = null
    @Volatile private var embedderFailed: String = ""
    @Volatile private var progress: Int = 0
    @Volatile private var indexing: Int = 0
    @Volatile private var lastRepair: Long = 0L

    companion object {
        /**
         * الصفوف اللي بتتصلّح في كل دفعة كتابة.
         *
         * الصف بيتكتب من غير فيكتور لما الموديل مايكونش جاهز، والكود كان بيقول إن [reindex]
         * «بيملا الفيكتور لما موديل ينزل» — ومحدش كان بيناديها. النتيجة: الصفوف دي تفضل مش
         * موجودة في البحث بالمعنى، والفرق بين `rows` و`vecs` في `status` بيكبر في الهدوء.
         * دفعة صغيرة مع كل كتابة بتشيل التراكم من غير ما حد ينادي حاجة.
         */
        private const val REINDEX_PER_BATCH = 25
        private const val REINDEX_AFTER_INSTALL = 200
        /**
         * الفاصل بين دفعات التصليح.
         *
         * [NovaMemorySearch.reindex] بيقرا الصفوف كلها (سقف 20000) عشان يلاقي اللي من غير
         * فيكتور، فمش حاجة تتعمل مع كل دفعة كتابة. مرة كل ١٠ دقايق كفاية: العيب تراكم بطيء،
         * مش حاجة بتتصلّح في الثانية.
         */
        private const val REPAIR_EVERY_MS = 10 * 60 * 1000L
    }

    /** The on-device embedder, opened once and kept. Null until both files verify. */
    private fun local(): OnnxEmbedder? {
        embedder?.let { return it }
        synchronized(this) {
            embedder?.let { return it }
            if (embedderFailed.isNotEmpty()) return null
            if (!EmbedInstall.ready(ctx)) return null
            return try {
                val e = OnnxEmbedder(EmbedFiles.model(ctx)) {
                    UnigramTokenizer.parse(EmbedFiles.tokenizer(ctx).readText())
                }
                if (!e.ready()) {
                    embedderFailed = e.why()
                    null
                } else {
                    embedder = e
                    e
                }
            } catch (t: Throwable) {
                embedderFailed = t.javaClass.simpleName + ": " + (t.message ?: "").take(100)
                null
            }
        }
    }

    private fun engine(): NovaMemorySearch = NovaMemorySearch(
        vecs,
        local(),
        null,
        TextSearch { q, n -> try { store.search(q, n) } catch (t: Throwable) { emptyList() } }
    )

    /** index/search/status: the three verbs the whole layer is. */
    @JavascriptInterface fun index(ref: String, text: String): Boolean {
        if (!trusted.ok()) return false
        if (ref.isEmpty() || text.trim().isEmpty()) return false
        indexing++
        io.execute {
            try { engine().index(ref, text) } finally { indexing-- }
        }
        return true
    }

    /** A batch from the page: [{ref, text}]. Rows already there are updated, never duplicated. */
    @JavascriptInterface fun indexBatch(json: String): Int {
        if (!trusted.ok()) return 0
        return try {
            val arr = JSONArray(json)
            val rows = ArrayList<Pair<String, String>>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val ref = o.optString("ref", "")
                val text = o.optString("text", "")
                if (ref.isNotEmpty() && text.isNotEmpty()) rows.add(ref to text)
            }
            if (rows.isEmpty()) return 0
            indexing += rows.size
            io.execute {
                val e = engine()
                for ((ref, text) in rows) {
                    try { e.index(ref, text) } catch (t: Throwable) { }
                    indexing--
                }
                /* اللي اتكتب قبل كده من غير فيكتور بيتصلّح هنا، دفعة صغيرة، وبفاصل زمني
                   عشان المسح مايتكررش مع كل كتابة. */
                val now = System.currentTimeMillis()
                if (now - lastRepair >= REPAIR_EVERY_MS) {
                    lastRepair = now
                    try { e.reindex(REINDEX_PER_BATCH) } catch (t: Throwable) { }
                }
            }
            rows.size
        } catch (t: Throwable) { 0 }
    }

    /**
     * Results for a question, best first: [{ref, text, score, source}]. [source] is local, cloud or
     * fts, so a wrong answer is traceable to the backend that produced it.
     */
    @JavascriptInterface fun search(query: String, k: Int): String {
        if (!trusted.ok()) return "[]"
        return try {
            val arr = JSONArray()
            for (h in engine().search(query, k)) {
                val o = JSONObject()
                o.put("ref", h.ref)
                o.put("text", h.text.take(600))
                o.put("score", Math.round(h.score * 1000.0) / 1000.0)
                o.put("source", h.source)
                arr.put(o)
            }
            arr.toString()
        } catch (t: Throwable) {
            "[]"
        }
    }

    /** Which backend is serving, with the model and the reason. */
    @JavascriptInterface fun status(): String {
        if (!trusted.ok()) return "{}"
        return try {
            val s = engine().status()
            val o = JSONObject()
            o.put("backend", s.backend)
            o.put("model", s.model)
            o.put("ready", s.ready)
            o.put("why", if (s.why.isEmpty()) embedderFailed else s.why)
            o.put("dims", s.dims)
            o.put("rows", s.rows)
            o.put("vecs", vecs.count())
            o.put("indexing", indexing)
            o.put("embed", JSONObject(install.stateJson()))
            o.toString()
        } catch (t: Throwable) {
            "{}"
        }
    }

    /** What the model download is doing, for the page's one line of text. */
    @JavascriptInterface fun embedState(): String = try { install.stateJson() } catch (t: Throwable) { "{}" }

    @JavascriptInterface fun embedProgress(): Int = progress

    /** Starts the download on the io thread. True means started, not finished. */
    @JavascriptInterface fun embedInstall(): Boolean {
        if (!trusted.ok()) return false
        io.execute {
            try {
                install.install { pct -> progress = pct }
            } finally {
                progress = if (EmbedInstall.ready(ctx)) 100 else progress
            }
            /* الموديل نزل: كل صف اتكتب وهو مش موجود بياخد فيكتوره دلوقتي. ده المكان اللي
               التعليق في [NovaMemorySearch.index] كان بيشاور عليه ومحدش وصّله (٣١ ديسمبر).
               `embedderFailed` بيتفضّى الأول: لو محاولة فتح فشلت قبل التنزيل، `local()` بتقفل
               عليه للأبد، والـreindex ده كان بيرجع صفر بصمت — يعني الإصلاح يتعمل في الحالة
               الوحيدة اللي مش محتاجاه. */
            if (EmbedInstall.ready(ctx)) {
                embedderFailed = ""
                try { engine().reindex(REINDEX_AFTER_INSTALL) } catch (t: Throwable) { }
            }
        }
        return true
    }

    /** The self-check: real numbers from this phone, not a promise. */
    /**
     * صورة الذات: ملف واحد بيتولّد من الكود والجهاز وبيتقرا قبل كل دور.
     *
     * الجسر بيرجّع النص جاهز: الصفحة ما بتحسبش أرقام ولا بتخمّن، والمصدر الواحد هو SelfImage.
     * النداء رخيص لما مفيش تغيير (قراءة ملف) وبعيد التوليد لو الواقع اتغير.
     */
    /** الجزء بتاع فتحي من صورة الذات (أول مرة: سطور الهوية). */
    @JavascriptInterface fun selfImageOwner(): String = try {
        if (!trusted.ok()) "" else com.builder.htmlapp.engine.SelfImage.owner(ctx)
    } catch (t: Throwable) {
        ""
    }

    /** حفظ الجزء بتاعه: "ok" أو رسالة واضحة (سقف ٢٠٠٠ حرف، مفيش قص صامت). */
    @JavascriptInterface fun selfImageSave(text: String?): String = try {
        if (!trusted.ok()) "مرفوض: مش نداء موثوق" else com.builder.htmlapp.engine.SelfImage.saveOwner(ctx, text ?: "")
    } catch (t: Throwable) {
        "مقدرتش أحفظ: " + t.javaClass.simpleName
    }

    @JavascriptInterface fun selfImage(): String = try {
        if (!trusted.ok()) "" else com.builder.htmlapp.engine.SelfImage.text(ctx)
    } catch (t: Throwable) {
        ""
    }

    @JavascriptInterface fun selfTest(): String {
        if (!trusted.ok()) return "{}"
        val e = local() ?: return "{\"top1\":-1,\"recall3\":-1,\"n\":0,\"misses\":[\"no-model\"]}"
        return try { MemorySelfTest.run(e).json() } catch (t: Throwable) {
            "{\"top1\":-1,\"recall3\":-1,\"n\":0,\"misses\":[\"error\"]}"
        }
    }

    /**
     * مسح الذاكرة. الأمر الصريح من فتحي بس: بيتنادى من زرار «امسح» ومش من أي مسار تلقائي،
     * وبيمسح الرسايل والفكتورات مع بعض عشان الحالتين مايتناقضوش.
     */
    @JavascriptInterface fun clearBrain(): Boolean {
        if (!trusted.ok()) return false
        return try {
            store.clearAll()
            vecs.clear()
            true
        } catch (t: Throwable) { false }
    }
}
