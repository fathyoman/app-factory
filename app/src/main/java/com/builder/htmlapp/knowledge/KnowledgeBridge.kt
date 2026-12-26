package com.builder.htmlapp.knowledge

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.webkit.JavascriptInterface
import com.builder.htmlapp.access.TrustedCaller
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * جسر الصفحة لقاعدة سلمى: حالة، تنزيل، بحث.
 *
 * القاعدة مش جوه الـAPK: ٢.٤ جيجا. بتتنزّل مرة على الجهاز (مع استكمال لو النت
 * قطع) وبتتحقق بالحجم والبصمة قبل ما تتفتح، وبتقعد في filesDir/knowledge/.
 * التنزيل ما يبدأش لوحده: الصفحة بتطلب، والطلب بيرجع حالة فورًا.
 *
 * كل ميثود بتسأل TrustedCaller الأول — نفس بوابة باقي الجسور.
 */
/* @JvmOverloads: MainActivity (جافا) بينادي بـ(context, trusted) بس. من غيرها الكومبايلر
   الكوتلن مش بيولّد الصيغة الناقصة، والجافا بتقع: constructor cannot be applied to given types
   (CI run 51035900189، MainActivity.java:567). */
class KnowledgeBridge @JvmOverloads constructor(
    private val context: Context,
    private val trusted: TrustedCaller,
    private val manifestUrl: String = DEFAULT_MANIFEST,
    private val partsManifestUrl: String = DEFAULT_PARTS_MANIFEST
) {
    companion object {
        /**
         * مفيش رابط افتراضي. كان `example.invalid` — دومين مش موجود — فالزرار كان بيفشل دايمًا
         * وبيوهم المستخدم إنه بيحاول. مانيفست المكتبة الكبيرة بقى **مشحون جوه الـAPK**
         * ([SHIPPED_PARTS])، والرابط بقى للحالة الوحيدة اللي المستخدم بيديه بنفسه.
         */
        const val DEFAULT_MANIFEST = ""
        const val DEFAULT_PARTS_MANIFEST = ""

        /** مانيفست الأجزاء المشحون مع التطبيق: ٨٨ جزء، ترتيبهم ٠..٨٧، وبصمة كل جزء. */
        const val SHIPPED_PARTS = "knowledge/parts.json"
        const val DB_NAME = "salma.db"

        /**
         * نتيجة فحص FTS5 على القاعدة الشغالة (٢٦ ديسمبر). `null` = لسه ما اتقاسش.
         * السبب إنه مش بوابة: جهاز من غير FTS5 بيقبل القاعدة، والبحث بيمشي بالمسح، والحالة
         * بتقول كده بدل ما تسكت. الرقم بيتخزن في الرام والقرص الاتنين عشان يفضل مقروء بعد إعادة فتح.
         */
        @Volatile private var fts5: Boolean? = null
        @Volatile private var indexWhy: String = ""

        fun fts5Available(): Boolean? = fts5
        fun indexDiagnosis(): String = indexWhy

        /** probe حقيقي: نحاول نعمل جدول fts5 مؤقت. لو الموديول غايب بيرمي، وده الجواب. */
        fun probeFts5(d: android.database.sqlite.SQLiteDatabase): Pair<Boolean, String> {
            return try {
                d.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS temp.fts_probe USING fts5(x)")
                try { d.execSQL("DROP TABLE IF EXISTS temp.fts_probe") } catch (_: Throwable) {}
                true to ""
            } catch (t: Throwable) {
                val why = (t.message ?: t.javaClass.simpleName).take(120)
                /* اتصال للقراءة بس: الخطأ مش دليل إن الموديول غايب، فبنقول "مش عارف" مش "غايب". */
                if (why.contains("readonly", true) || why.contains("read-only", true)) true to ""
                else false to why
            }
        }
    }

    private val dir = File(context.filesDir, "knowledge").apply { mkdirs() }
    private val dbFile = File(dir, DB_NAME)
    private val partFile = File(dir, "$DB_NAME.part")
    private val metaFile = File(dir, "manifest.json")
    /* علامة الاستيراد: القاعدة جت من ملف المستخدم، مش من تنزيل. */
    private val importedFile = File(dir, "imported.json")
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "nova-knowledge").apply { isDaemon = true } }
    private val running = AtomicBoolean(false)
    private val store = KnowledgeStore(dbFile.absolutePath)

    @Volatile private var lastError: String = ""

    /* المكتبة الكبيرة: مانيفست الأجزاء، وحالة التشغيل، وسبب الوقوف. */
    private val partsMeta = File(dir, "parts-manifest.json")
    private val partsRunning = AtomicBoolean(false)
    @Volatile private var partsWhy: String = ""
    /* نوع محتوى آخر نقل. درايف بيرجّع 200 وصفحة HTML لو الملف مش مشارَك، فالفحص محتاج يشوفه. */
    @Volatile private var lastCt: String? = null

    @JavascriptInterface fun status(): String {
        if (!trusted.ok()) return "{\"ready\":false,\"state\":\"denied\"}"
        val s = store.status()
        s.put("bytesOnDisk", dbFile.length())
        if (importedFile.isFile) { s.put("imported", true) }
        s.put("partial", partFile.length())
        s.put("allowMobile", allowMobile())
        s.put("downloading", running.get())
        /* الفهرس: الحقيقة من آخر فحص، مش افتراض. null = لسه ما اتقاسش. */
        fts5?.let { s.put("fts5", it) }
        if (indexWhy.isNotEmpty()) s.put("indexWhy", indexWhy)
        if (lastError.isNotEmpty()) s.put("lastError", lastError)
        /* المكتبة الكبيرة: الحالة بتتحسب من الملفات اللي على القرص، مش من عدّاد في الرام —
           لو التطبيق اتقفل في النص، الحالة بتفضل صادقة بعد ما يفتح. */
        s.put("parts", partsStatusJson())
        return s.toString()
    }

    /**
     * بنك الردود الجاهزة. الصفحة بتناديها **قبل** أي بحث أو موديل: لو رجع
     * `canned` الرد بيتعرض زي ما هو، ولو `personal` المسار بيكمل عادي.
     */
    @JavascriptInterface fun canned(question: String): String {
        if (!trusted.ok()) return "{\"state\":\"denied\"}"
        return try { CannedBank(store).match(question).toString() } catch (t: Throwable) {
            JSONObject().put("state", "none").toString()
        }
    }

    @JavascriptInterface fun search(request: String): String {
        if (!trusted.ok()) return "{\"ok\":false,\"error\":\"denied\"}"
        val o = try { JSONObject(request) } catch (t: Throwable) { return "{\"ok\":false,\"error\":\"bad_request\"}" }
        return try { store.search(o).toString() } catch (t: Throwable) {
            JSONObject().put("ok", false).put("error", t.message ?: t.javaClass.simpleName).toString()
        }
    }

    /** تنزيل القاعدة. بيرجع فورًا؛ التقدم من status(). */
    @JavascriptInterface fun download(): Boolean {
        if (!trusted.ok()) return false
        if (running.getAndSet(true)) return false
        io.execute {
            try { runDownload() } catch (t: Throwable) { lastError = (t.message ?: t.javaClass.simpleName).take(200) }
            finally { running.set(false) }
        }
        return true
    }

    @JavascriptInterface fun cancel(): Boolean {
        if (!trusted.ok()) return false
        running.set(false)
        return true
    }

    /** بيمسح القاعدة من الجهاز (المستخدم طلب). البيلد اللي بعدها بينزّلها تاني. */
    @JavascriptInterface fun remove(): Boolean {
        if (!trusted.ok()) return false
        store.close()
        return dbFile.delete() || !dbFile.exists()
    }

    private fun runDownload() {
        val manifest = fetchManifest()
        val url = manifest.optString("url", "")
        val wantBytes = manifest.optLong("bytes", 0)
        val wantSha = manifest.optString("sha256", "")
        if (url.isEmpty()) { lastError = "manifest بلا رابط"; return }
        if (wantBytes > 0) {
            val free = dir.usableSpace
            if (free < wantBytes * 1.2) { lastError = "مفيش مساحة كفاية"; return }
        }
        var have = if (partFile.exists()) partFile.length() else 0L
        if (wantBytes > 0 && have == wantBytes) { finishDownload(wantSha); return }
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 30000
            setRequestProperty("Range", "bytes=$have-")
        }
        if (conn.responseCode == HttpURLConnection.HTTP_OK) { have = 0; partFile.delete() }
        val input: InputStream = conn.inputStream
        FileOutputStream(partFile, have > 0).use { out ->
            val buf = ByteArray(256 * 1024)
            while (running.get()) {
                val n = input.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
                have += n
            }
            out.flush()
        }
        try { input.close() } catch (t: Throwable) { }
        try { conn.disconnect() } catch (t: Throwable) { }
        if (!running.get()) { lastError = "اتلغى"; return }
        if (wantBytes > 0 && partFile.length() != wantBytes) { lastError = "الحجم مش مطابق"; return }
        finishDownload(wantSha)
    }

    private fun finishDownload(wantSha: String) {
        if (wantSha.isNotEmpty()) {
            val got = sha256(partFile)
            if (!got.equals(wantSha, ignoreCase = true)) { lastError = "البصمة مش مطابقة"; partFile.delete(); return }
        }
        store.close()
        if (dbFile.exists()) dbFile.delete()
        if (!partFile.renameTo(dbFile)) { lastError = "مش قادر أحط الملف"; return }
        lastError = ""
    }

    /* ===== المكتبة الكبيرة: أجزاء ===== */

    /** حالة الأجزاء: كام جزء من كام، كام بايت، وواقف ليه. بتتقرا من القرص كل مرة. */
    private fun partsStatusJson(): JSONObject {
        val o = JSONObject()
        /* المشحون مع التطبيق بيعدّ «متسجل» من أول لحظة: المستخدم مش مطالب يختار ملف قبل ما الزرار
           يشتغل. الحالة بتقول مصدره بصراحة. */
        val shipped = if (partsMeta.isFile) null else shippedManifest()
        val raw = if (partsMeta.isFile) try { partsMeta.readText() } catch (t: Throwable) { "" } else (shipped ?: "")
        o.put("source", if (partsMeta.isFile) "file" else if (shipped != null) "shipped" else "none")
        val m = PartsManifest.parse(raw)
        o.put("running", partsRunning.get())
        if (partsWhy.isNotEmpty()) o.put("why", partsWhy)
        if (m == null) { o.put("known", false); return o }
        val have = HashMap<Int, Long>()
        for (p in m.parts) {
            val f = File(dir, "part-${p.n}.gz")
            have[p.n] = if (f.isFile) f.length() else 0L
        }
        o.put("known", true)
        o.put("total", m.parts.size)
        o.put("done", KnowledgeParts.doneParts(m, have))
        o.put("bytes", KnowledgeParts.doneBytes(m, have))
        o.put("allBytes", m.totalBytes)
        o.put("unpacked", m.unpackedBytes)
        o.put("line", KnowledgeParts.describe(m, have, partsRunning.get(), partsWhy))
        o.put("installed", dbFile.isFile && dbFile.length() > 0L && !partsRunning.get())
        if (!partsMeta.isFile && shipped != null) {
            /* مفيش سطر «مفيش مانيفست» هنا: المانيفست جوه النسخة، والزرار هيقراه ويبدأ. */
            o.put("note", "مانيفست المكتبة جوه النسخة — مفيش خطوة يدوية، والزرار بيبدأ التنزيل على طول.")
        }
        return o
    }

    /** يبدأ تنزيل المكتبة الكبيرة. بيرجع فورًا؛ التقدم من status().parts. */
    @JavascriptInterface fun downloadParts(): Boolean {
        if (!trusted.ok()) return false
        if (!partsRunning.compareAndSet(false, true)) return false
        partsWhy = ""
        io.execute {
            try { runParts() } catch (t: Throwable) { partsWhy = (t.message ?: t.javaClass.simpleName).take(200) }
            finally { partsRunning.set(false) }
        }
        return true
    }

    /** إلغاء: بيوقف الحلقة. ملفات الأجزاء الكاملة بتفضل للاستكمال، والناقص بيتشال. */
    @JavascriptInterface fun cancelParts(): Boolean {
        if (!trusted.ok()) return false
        partsRunning.set(false)
        partsWhy = "اتلغى"
        return true
    }

    /** المانيفست المشحون جوه الـAPK. مش بيحتاج نت ولا خطوة يدوية. */
    private fun shippedManifest(): String? = try {
        context.assets.open(SHIPPED_PARTS).use { it.readBytes().toString(Charsets.UTF_8) }
    } catch (t: Throwable) { null }

    /** هوية الأرشيف: بصمة الملف المجمّع. أجزاء أرشيفين مختلفين مايتخلطوش. */
    private fun archiveId(raw: String): String = try {
        JSONObject(raw).optJSONObject("archive")?.optString("sha256", "").orEmpty()
    } catch (t: Throwable) { "" }

    /**
     * يتبنّى المانيفست المشحون، ويضمن إن الأجزاء اللي على الجهاز من نفس الأرشيف.
     *
     * لو بصمة الأرشيف اتغيّرت (نسخة جديدة من التطبيق ومعاها مكتبة تانية)، الأجزاء القديمة بتتشال
     * قبل ما التنزيل يبدأ: من غير كده أجزاء من أرشيفين تتجمع في ملف واحد، والبصمة النهائية تفشل
     * بعد ٢.٢ جيجا تحميل.
     */
    private fun adoptShipped(raw: String) {
        val id = archiveId(raw)
        val stamp = File(dir, "parts-archive.txt")
        val old = try { if (stamp.isFile) stamp.readText().trim() else "" } catch (t: Throwable) { "" }
        if (id.isNotEmpty() && old.isNotEmpty() && old != id) {
            try {
                dir.listFiles()?.forEach { f ->
                    if (f.name.startsWith(DB_NAME + ".part") || Regex("^part-[0-9]+\\.gz$").matches(f.name)) f.delete()
                }
                partsWhy = "المكتبة اتغيّرت في النسخة دي، فالأجزاء القديمة اتشالت والتنزيل هيبدأ من الأول."
            } catch (t: Throwable) { }
        }
        try { if (id.isNotEmpty()) stamp.writeText(id) } catch (t: Throwable) { }
        try { partsMeta.writeText(raw) } catch (t: Throwable) { }
    }

    /**
     * مصدر مانيفست الأجزاء: ملف على الجهاز لو موجود، وإلا اللي جاي من الإعداد.
     * المانيفست ومعرّفات درايف مش في الريبو ولا في الحزمة (الريبو عام) — بيتقرأوا وقت التشغيل.
     */
    private fun partsSourceUrl(): String = try {
        val f = File(dir, "parts-source.txt")
        if (f.isFile) f.readText().trim().ifEmpty { partsManifestUrl } else partsManifestUrl
    } catch (t: Throwable) { partsManifestUrl }

    /**
     * مانيفست أجزاء من ملف على الجهاز: بيتحقق بالقارئ نفسه (PartsManifest.parse) وبعدها بيتحفظ
     * في parts-manifest.json، والتنزيل بيقراه من هناك قبل أي شبكة. بيرجّع JSON بالنتيجة للصفحة.
     */
    @JavascriptInterface fun setPartsManifest(json: String): String = acceptManifest(json, false)

    /**
     * نفس القبول بس بعد ما فتحي يأكد إنه عايز يستبدل مكتبة بمكتبة تانية.
     * الصفحة بتسأله الأول («ده مانيفست لمكتبة تانية، أستبدل؟») وبتنادي دي لو قال أه.
     */
    @JavascriptInterface fun setPartsManifestForced(json: String): String = acceptManifest(json, true)

    /** آخر مكتبة اتركبت: {library, version, parts}. */
    private fun storedLib(): JSONObject = try {
        val f = File(dir, "parts-lib.json")
        if (f.isFile) JSONObject(f.readText()) else JSONObject()
    } catch (t: Throwable) { JSONObject() }

    private fun acceptManifest(json: String, force: Boolean): String {
        if (!trusted.ok()) return "{\"ok\":false,\"why\":\"مش مسموح\"}"
        val text = json.trim()
        val verdict = PartsManifest.describe(text)
        val ok = try { JSONObject(verdict).optBoolean("ok", false) } catch (t: Throwable) { false }
        if (!ok) return verdict
        val m = PartsManifest.parse(text) ?: return verdict
        /* القرار في KnowledgeParts.accept (نقي وبيتست على الـJVM). */
        val lib = storedLib()
        when (val verdict2 = KnowledgeParts.accept(
            m,
            lib.optString("library", ""),
            lib.optInt("version", 0),
            lib.optString("sha", ""),
            force
        )) {
            is KnowledgeParts.Accept.Other -> return JSONObject().put("ok", false).put("other", true)
                .put("library", m.libraryId).put("current", lib.optString("library", ""))
                .put("why", verdict2.why).toString()
            is KnowledgeParts.Accept.Older -> return JSONObject().put("ok", false).put("older", true)
                .put("why", verdict2.why).toString()
            /* نفس الأرشيف المركّب: مفيش تنزيل ولا سؤال. */
            KnowledgeParts.Accept.Same -> {
                try { partsMeta.writeText(text) } catch (t: Throwable) { }
                return JSONObject(verdict).put("same", true)
                    .put("note", "دي نفس المكتبة اللي عندك").toString()
            }
            KnowledgeParts.Accept.Ok -> { }
        }
        return try {
            partsMeta.writeText(text)
            verdict
        } catch (t: Throwable) {
            "{\"ok\":false,\"why\":\"مقدرتش أحفظ المانيفست على الجهاز\"}"
        }
    }

    /** تغيير مصدر المانيفست من غير بناء ولا نسخة جديدة. https بس. */
    @JavascriptInterface fun setPartsSource(url: String): Boolean {
        if (!trusted.ok()) return false
        val u = url.trim()
        if (!u.startsWith("https://") || u.length > 500) return false
        return try { File(dir, "parts-source.txt").writeText(u); true } catch (t: Throwable) { false }
    }

    private fun runParts() {
        partsWhy = ""
        /* المانيفست المختار من الجهاز الأول: مفيش داعي نت ولا لينك. لو مفيش، بيتنزّل من المصدر. */
        val raw = if (partsMeta.isFile) {
            try { partsMeta.readText() } catch (t: Throwable) { "" }
        } else shippedManifest()?.also { adoptShipped(it) } ?: try {
            /* مفيش رابط مظبوط = رفض بالسبب، مش محاولة على دومين وهمي. */
            val src = partsSourceUrl()
            if (!src.startsWith("https://")) {
                partsWhy = "مفيش مانيفست متسجل ولا مصدر متظبط — والمكتبة المشحونة مش موجودة في النسخة دي."
                return
            }
            val conn = (URL(src).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000; readTimeout = 20000
            }
            conn.inputStream.bufferedReader().use { it.readText() }.also { partsMeta.writeText(it) }
        } catch (t: Throwable) {
            partsWhy = "المانيفست مش وصل: " + (t.message ?: t.javaClass.simpleName).take(120)
            return
        }
        if (raw.isBlank()) {
            partsWhy = "مفيش مانيفست أجزاء متسجل — اختار ملف المانيفست الأول"
            return
        }
        val m = PartsManifest.parse(raw)
        if (m == null) { partsWhy = "المانيفست مش سليم — مش هبدأ"; return }
        /* نفس قرار القبول اللي في الصفحة، بس هنا في الجسر كمان: الحماية مش في الواجهة بس. */
        val libNow = storedLib()
        when (val gate = KnowledgeParts.accept(
            m, libNow.optString("library", ""), libNow.optInt("version", 0),
            libNow.optString("sha", ""), false
        )) {
            is KnowledgeParts.Accept.Same -> { partsWhy = "دي نفس المكتبة اللي عندك — مش محتاجة تنزيل"; return }
            is KnowledgeParts.Accept.Other -> { partsWhy = gate.why; return }
            is KnowledgeParts.Accept.Older -> { partsWhy = gate.why; return }
            KnowledgeParts.Accept.Ok -> { }
        }
        val d = KnowledgeDownloader(
            dir = dir,
            freeBytes = { dir.usableSpace },
            onWifi = { canDownload() },
            netWhy = { netWhy() },
            fetchPart = { url, from, target -> fetchPartTo(url, from, target) },
            lastContentType = { lastCt },
            fetchWhy = { partsWhy },
            verifyDb = { f ->
                val head = ByteArray(16)
                val read = try { java.io.FileInputStream(f).use { it.read(head) } } catch (t: Throwable) { 0 }
                val isSqlite = read == 16 && KnowledgeImport.looksLikeSqlite(head)
                KnowledgeParts.unpackedVerdict(m, f.length(), isSqlite, verifySchema(f))
            },
            gunzip = { a, b -> KnowledgeDownloader.gunzipTo(a, b) },
            log = { }
        )
        store.close()
        val r = d.run(m, dbFile)
        partsWhy = if (r.ok) "" else r.why
        if (r.ok) {
            /* القاعدة بقت من التنزيل مش من استيراد: العلامة القديمة بتتشال عشان الحالة ما تكدبش. */
            try { importedFile.delete() } catch (t: Throwable) { }
            try {
                File(dir, "parts-lib.json").writeText(org.json.JSONObject()
                    .put("library", m.libraryId).put("version", m.version)
                    .put("parts", m.parts.size).put("sha", m.sha256).toString())
            } catch (t: Throwable) { }
        }
        if (!r.ok) {
            /* فشل = رفض كامل: الناقص بيتشال، والكامل بيفضل للاستكمال، والقاعدة القديمة زي ما هي. */
            for (p in m.parts) {
                val f = File(dir, "part-${p.n}.gz")
                if (f.isFile && f.length() > p.bytes) f.delete()
            }
        }
    }

    /** واي فاي بس افتراضيًا: لو الشبكة مش واي فاي، التنزيل بيقف. البيانات تحتاج إذن صريح. */
    private fun onWifi(): Boolean = netKind() == NetKind.WIFI

    private enum class NetKind { NONE, WIFI, CELLULAR }

    private fun netKind(): NetKind {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val n = cm.activeNetwork ?: return NetKind.NONE
            val caps = cm.getNetworkCapabilities(n) ?: return NetKind.NONE
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return NetKind.NONE
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetKind.WIFI
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetKind.CELLULAR
                else -> NetKind.NONE
            }
        } catch (t: Throwable) { NetKind.NONE }
    }

    /** هل الشبكة الحالية تسمح بالتنزيل؟ الواي فاي دايمًا، والبيانات بس لو فتحي فتح الخيار. */
    private fun canDownload(): Boolean = when (netKind()) {
        NetKind.WIFI -> true
        NetKind.CELLULAR -> allowMobile()
        NetKind.NONE -> false
    }

    /** سبب الوقوف بالنص اللي بيتعرض لفتحي، أو فاضي لو الشبكة تسمح. */
    private fun netWhy(): String = when (netKind()) {
        NetKind.WIFI -> ""
        NetKind.CELLULAR -> if (allowMobile()) "" else "واقف: مستني واي فاي — تقدر تكمّل على بيانات الموبايل من الزرار"
        NetKind.NONE -> "واقف: مفيش شبكة"
    }

    /** خيار «اسمح بالتنزيل على بيانات الموبايل» — مقفول افتراضيًا وبيتحفظ. */
    @JavascriptInterface fun allowMobile(): Boolean =
        context.getSharedPreferences("nova_parts", Context.MODE_PRIVATE).getBoolean("allowMobile", false)

    @JavascriptInterface fun setAllowMobile(on: Boolean): Boolean {
        if (!trusted.ok()) return false
        return try {
            context.getSharedPreferences("nova_parts", Context.MODE_PRIVATE).edit()
                .putBoolean("allowMobile", on).commit()
        } catch (t: Throwable) { false }
    }

    /**
     * جزء واحد: استكمال من from بـRange، وإضافة على الملف. بيرجّع false لو النقل قطع.
     *
     * درايف مش بيدي الملف على طول: بيرجّع صفحة تأكيد HTML فيها فورم، والفورم ده هو اللي
     * بيرجّع البايتات. فالمسار: طلب → لو HTML اقرا الفورم وابعت طلب تاني **مرة واحدة** →
     * بعدها لازم تيجي بايتات gzip. أي حاجة تالتة = رفض بالسبب الحقيقي في [partsWhy].
     */
    private fun fetchPartTo(url: String, from: Long, target: File): Boolean {
        var confirms = 0
        var current = url
        var wantFrom = from
        while (true) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(current).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20000; readTimeout = 30000
                    if (wantFrom > 0L) setRequestProperty("Range", "bytes=$wantFrom-")
                }
                if (conn.responseCode >= 400) {
                    lastCt = conn.contentType
                    partsWhy = "درايف رجّع ${conn.responseCode}"
                    return false
                }
                lastCt = conn.contentType
                val ct = (conn.contentType ?: "").lowercase()
                if (ct.contains("text/html") || ct.contains("application/json")) {
                    val body = try { conn.inputStream.bufferedReader().use { it.readText() } } catch (t: Throwable) { "" }
                    val ctNow = conn.contentType
                    try { conn.disconnect() } catch (t: Throwable) { }
                    when (val d = DriveConfirm.decide(ctNow, null, body, confirms)) {
                        is DriveConfirm.Decision.Confirm -> {
                            /* خطوة تأكيد واحدة بس: الطلب التاني بياخد الملف من أوله. */
                            current = d.url
                            confirms += 1
                            wantFrom = 0L
                            try { target.delete() } catch (t: Throwable) { }
                            continue
                        }
                        is DriveConfirm.Decision.Reject -> {
                            partsWhy = d.why
                            try { target.delete() } catch (t: Throwable) { }
                            return false
                        }
                        DriveConfirm.Decision.Download -> {
                            partsWhy = "رد غير متوقع من درايف"
                            return false
                        }
                    }
                }
                var start = wantFrom
                if (wantFrom > 0L && conn.responseCode == HttpURLConnection.HTTP_OK) {
                    /* السيرفر مابيدعمش Range: بنبدأ من الأول بدل ما نلزق جزء في جزء غلط. */
                    start = 0L
                    target.delete()
                }
                /* ٢٥ ديسمبر: درايف بيرجّع صفحة HTML و`content-type` بيقول octet-stream. القياس على
                   أول بايتين قبل أي كتابة: `<` أو `{` = صفحة، مش جزء — تروح لمسار التأكيد ومش تتخزن. */
                var pageBody: String? = null
                val input = java.io.BufferedInputStream(conn.inputStream, 64 * 1024)
                if (start == 0L) {
                    input.mark(4)
                    val b0 = input.read()
                    val b1 = input.read()
                    input.reset()
                    if (b0 == '<'.code || b0 == '{'.code) {
                        pageBody = try { input.bufferedReader().use { it.readText() } } catch (t: Throwable) { "" }
                    }
                }
                if (pageBody != null) {
                    val ctNow = conn.contentType
                    try { input.close() } catch (t: Throwable) { }
                    try { conn.disconnect() } catch (t: Throwable) { }
                    when (val d = DriveConfirm.decide(ctNow, null, pageBody, confirms)) {
                        is DriveConfirm.Decision.Confirm -> {
                            current = d.url
                            confirms += 1
                            wantFrom = 0L
                            try { target.delete() } catch (t: Throwable) { }
                            continue
                        }
                        is DriveConfirm.Decision.Reject -> {
                            partsWhy = d.why
                            try { target.delete() } catch (t: Throwable) { }
                            return false
                        }
                        DriveConfirm.Decision.Download -> {
                            partsWhy = "درايف رجّع صفحة بدل بايتات الجزء"
                            return false
                        }
                    }
                }
                input.use { ins ->
                    FileOutputStream(target, start > 0L).use { out ->
                        val buf = ByteArray(256 * 1024)
                        while (partsRunning.get()) {
                            val n = ins.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                        }
                        out.flush()
                    }
                }
                try { conn.disconnect() } catch (t: Throwable) { }
                return partsRunning.get()
            } catch (t: Throwable) {
                partsWhy = "النقل قطع: " + (t.message ?: t.javaClass.simpleName).take(120)
                return false
            }
        }
    }

    private fun fetchManifest(): JSONObject {
        if (metaFile.isFile) {
            try { return JSONObject(metaFile.readText()) } catch (t: Throwable) { }
        }
        val conn = (URL(manifestUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 15000
        }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        metaFile.writeText(body)
        return JSONObject(body)
    }

    /**
     * استيراد القاعدة اللي المستخدم نزّلها بنفسه واختارها من التخزين.
     *
     * مفيش شبكة هنا خالص: النسخ بالبلوكات إلى salma.db.part (فالملف ٢٫٤ جيجا مابيدخلش الرام)،
     * وبعدها فحص الشكل (أول ١٦ بايت لازم يكونوا «SQLite format 3\0»)، وبعدها إغلاق القاعدة
     * واستبدالها. أي فشل بيمسح الـ.part وبيرجّع السبب بالحرف — مفيش نجاح من غير ملف صالح.
     *
     * بيتنادى من MainActivity بعد ما المستخدم يختار الملف، على خيط خلفي.
     */
    fun importFrom(input: InputStream, name: String): JSONObject {
        val out = JSONObject()
        if (!trusted.ok()) { return out.put("ok", false).put("why", "المتصل مش موثوق") }
        if (!running.getAndSet(true)) {
            try {
                partFile.delete()
                var total = 0L
                FileOutputStream(partFile).use { fout ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        fout.write(buf, 0, n)
                        total += n
                    }
                    fout.flush()
                }
                val head = ByteArray(16)
                val read = FileInputStream(partFile).use { it.read(head) }
                if (read < 16 || !KnowledgeImport.looksLikeSqlite(head)) {
                    partFile.delete()
                    return out.put("ok", false).put("why", "الملف ده مش قاعدة SQLite (أول ١٦ بايت مش متطابقة)")
                }
                if (total < 4096) {
                    partFile.delete()
                    return out.put("ok", false).put("why", "الملف صغير أوي (" + total + " بايت) — مش قاعدة كاملة")
                }
                /* ٢٤ ديسمبر: فحص المخطط قبل أي استبدال. قبل كده كان بيتحقق من ١٦ بايت وحجم
                   بس، فملف فيه الهيدر وباقيه أي كلام كان بيمسح القاعدة الشغالة وياخد مكانها. */
                val schemaWhy = verifySchema(partFile)
                if (schemaWhy != null) {
                    partFile.delete()
                    lastError = schemaWhy
                    return out.put("ok", false).put("why", schemaWhy).put("schema", false)
                }
                /* الاستبدال ذرّي: القديمة بتتحوّل .bak الأول، ولو أي خطوة فشلت بترجع مكانها. */
                store.close()
                val bak = File(dir, "$DB_NAME.bak")
                if (bak.exists()) bak.delete()
                if (dbFile.exists() && !dbFile.renameTo(bak)) {
                    partFile.delete()
                    return out.put("ok", false).put("why", "مش قادر أستبدل القاعدة القديمة")
                }
                if (!partFile.renameTo(dbFile)) {
                    /* رجوع: القاعدة القديمة بترجع زي ما كانت، والملف الجديد بيتشال. */
                    if (bak.exists()) bak.renameTo(dbFile)
                    partFile.delete()
                    lastError = "الملف الجديد ماتحطش مكان القديم، والقديمة رجعت زي ما كانت"
                    return out.put("ok", false).put("why", lastError)
                }
                if (bak.exists()) bak.delete()
                /* علامة محلية: القاعدة دي جت من استيراد، فمفيش تنزيل بعدها. ملف منفصل عن
                   manifest.json عشان مسار التنزيل ما يتلخبطش. */
                importedFile.writeText(JSONObject()
                    .put("imported", true).put("bytes", total)
                    .put("name", name ?: "").put("at", System.currentTimeMillis()).toString())
                lastError = ""
                return out.put("ok", true).put("bytes", total)
            } catch (t: Throwable) {
                lastError = (t.message ?: t.javaClass.simpleName).take(200)
                partFile.delete()
                return out.put("ok", false).put("why", lastError)
            } finally {
                try { input.close() } catch (t: Throwable) { }
                running.set(false)
            }
        }
        return out.put("ok", false).put("why", "فيه عملية على القاعدة شغالة دلوقتي، استنى لما تخلص")
    }

    /**
     * شكل القاعدة الشغالة: جداول وأعمدة وعدد صفوف. (٢٤ ديسمبر)
     *
     * ليه: قاعدة سلمى ممكن يكون اسمها ومخططها مختلف عن اللي الكود بيفترضه. بدل التخمين،
     * الصفحة بتطلب الشكل ده مرة واحدة، وبيبان بالحرف إيه الموجود — وبعدها التحويل يبقى
     * على حقائق مش على افتراض. مقفول على أول ٤٠ جدول عشان الرد يفضل صغير.
     */
    @JavascriptInterface fun schema(): String {
        if (!trusted.ok()) return "{}"
        if (!dbFile.isFile) return JSONObject().put("present", false).toString()
        return try {
            android.database.sqlite.SQLiteDatabase.openDatabase(
                dbFile.absolutePath, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY
            ).use { d ->
                val arr = org.json.JSONArray()
                d.rawQuery("select name from sqlite_master where type='table' order by name", null).use { c ->
                    var n = 0
                    while (c.moveToNext() && n < 40) {
                        val name = c.getString(0) ?: continue
                        if (name.startsWith("sqlite_") || name.startsWith("passages_fts_")) continue
                        n++
                        val cols = org.json.JSONArray()
                        d.rawQuery("pragma table_info('" + name.replace("'", "") + "')", null).use { tc ->
                            while (tc.moveToNext()) cols.put(tc.getString(1) ?: "")
                        }
                        var rows = -1L
                        try {
                            d.rawQuery("select count(*) from \"" + name.replace("\"", "") + "\"", null).use { rc ->
                                if (rc.moveToFirst()) rows = rc.getLong(0)
                            }
                        } catch (t: Throwable) { }
                        arr.put(JSONObject().put("t", name).put("cols", cols).put("rows", rows))
                    }
                }
                JSONObject().put("present", true).put("bytes", dbFile.length()).put("tables", arr).toString()
            }
        } catch (t: Throwable) {
            JSONObject().put("present", true).put("error", (t.message ?: t.javaClass.simpleName).take(120)).toString()
        }
    }

    /**
     * بيقرا شكل القاعدة المرشّحة قبل ما تاخد مكان الشغالة.
     * بيرجّع null لو سليمة، أو سبب بالعربي.
     *
     * اللي بيتقاس: الجداول اللي الكود بيستعلم منها، مفاتيح meta اللي بيقراها، وجدول بحث
     * لكل علم بعدد صفوف مطابق. `meta.schema` مش مطلوب — مش الكود اللي بيقراه.
     */
    private fun verifySchema(f: File): String? = try {
        android.database.sqlite.SQLiteDatabase.openDatabase(
            f.absolutePath, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY
        ).use { d ->
            val tables = ArrayList<String>()
            d.rawQuery("select name from sqlite_master where type='table'", null).use { c ->
                while (c.moveToNext()) { tables.add(c.getString(0) ?: "") }
            }
            val meta = HashMap<String, String>()
            try {
                d.rawQuery("select k,v from meta", null).use { c ->
                    while (c.moveToNext()) { meta[c.getString(0) ?: ""] = c.getString(1) ?: "" }
                }
            } catch (t: Throwable) {
                /* مفيش جدول meta خالص: القرار هيقول كده من قايمة الجداول. */
            }
            val slugs = ArrayList<String>()
            if (tables.any { it.equals("disciplines", true) }) {
                try {
                    d.rawQuery("select slug from disciplines", null).use { c ->
                        while (c.moveToNext()) { slugs.add(c.getString(0) ?: "") }
                    }
                } catch (t: Throwable) { }
            }
            val have = tables.map { it.lowercase() }.toSet()
            val missingFts = ArrayList<String>()
            val mismatch = ArrayList<String>()
            for (slug in slugs) {
                if (slug.isBlank()) continue
                val fts = "passages_fts_" + slug
                if (!have.contains(fts.lowercase())) { missingFts.add(slug); continue }
                try {
                    /* التطابق بالـrowid: نفس الوصلة اللي KnowledgeStore:148 بيستخدمها،
                       فمفيش أعمدة مخترعة هنا. لو الـjoin رجّع أقل من عدد صفوف الجدول،
                       يبقى الـrowid مش متطابق. */
                    var ftsRows = -1L
                    d.rawQuery("select count(*) from $fts", null).use { c -> if (c.moveToFirst()) ftsRows = c.getLong(0) }
                    var joined = -1L
                    d.rawQuery("select count(*) from $fts f join passages p on p.id=f.rowid", null).use { c ->
                        if (c.moveToFirst()) joined = c.getLong(0)
                    }
                    if (ftsRows >= 0 && joined >= 0 && ftsRows != joined) mismatch.add(slug)
                } catch (t: Throwable) { mismatch.add(slug) }
            }
            /* الفهرس تشخيص مش بوابة (٢٦ ديسمبر): بنقيس FTS5 بprobe حقيقي، وبنسجل السبب.
               القاعدة بتتقبل لو الجداول والميتا سليمة، والبصمة مطابقة للمانيفست. */
            val (probeOk, probeWhy) = probeFts5(d)
            fts5 = probeOk
            indexWhy = if (probeOk) KnowledgeSchema.diagnosis(missingFts, mismatch, true)
            else (if (probeWhy.isNotEmpty()) "FTS5 مش متاح: $probeWhy" else "FTS5 مش متاح") +
                (if (missingFts.isNotEmpty() || mismatch.isNotEmpty())
                    " · " + KnowledgeSchema.diagnosis(missingFts, mismatch, false) else "")
            if (indexWhy.isNotEmpty()) android.util.Log.i("NovaKnowledge", "index: " + indexWhy)
            KnowledgeSchema.verdict(tables, meta, missingFts, mismatch)
        }
    } catch (t: Throwable) {
        "الملف مش قاعدة SQLite سليمة (" + (t.message ?: t.javaClass.simpleName).take(80) + ")"
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s ->
            val buf = ByteArray(256 * 1024)
            while (true) { val n = s.read(buf); if (n <= 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
