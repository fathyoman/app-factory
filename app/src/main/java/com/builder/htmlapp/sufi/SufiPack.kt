package com.builder.htmlapp.sufi

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.StatFs
import java.io.File
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPInputStream

/**
 * حزمة كتب التصوف: قاعدة SQLite واحدة فيها الفهرس، بتوصل للجهاز مرة واحدة وبعدين بتتأكد.
 *
 * كل الأرقام (الحجم، البصمة، عدد الكتب، نسخة المخطط) بقت في بيان [SufiManifest]، ومفيش ولا رقم
 * منها في الكود. المثبّت في الكود حاجة واحدة: بصمة ملف البيان اللي اتبنى مع التطبيق.
 *
 * الترتيب اللي الكود بيمشي عليه:
 *   1. البيان: اللي اتحفظ من آخر تثبيت ناجح، وإلا اللي جوّه الـAPK (وبصمته بتتأكد).
 *   2. لو البيان فيه عنوان تنزيل، الكتب بتنزل مرة واحدة لأول تشغيل، وبتكمّل من نص الطريق لو وقفت.
 *   3. لو البيان مفيهوش عنوان، الفهرس نفسه جوّه الـAPK وبيتفك أول مرة.
 *   4. مفيش "جاهز" غير لما الحجم والبصمة يطابقوا البيان، لأن قاعدة نصفها منزّل بتفتح عادي وبتجاوب غلط.
 */
object SufiPack {

    /** اسم ملف الفهرس على الجهاز. ثابت لأن البحث بيفتحه بالاسم ده. */
    const val FILE = SufiManifest.DB_NAME

    /** بيان الحزمة اللي جوّه الـAPK. */
    const val MANIFEST_ASSET = "sufi/manifest.txt"

    /**
     * بصمة ملف البيان اللي اتبنى مع التطبيق (sha256 للنص نفسه).
     * دي الحاجة الوحيدة المثبتة في الكود، وأي تعديل في البيان لازم يتصحبه تعديل هنا.
     */
    const val MANIFEST_SHA256 = "1e6ff63ffd09f365c923c52b447911d80d85c5b048f57d1741960d9346f30d91"

    /**
     * منين بنقرا بيان أحدث، عشان كتب جديدة توصل من غير بناء APK جديد.
     * رابط أصل في آخر إصدار على مستودع التطبيق العام. لو مش موجود، بنكمّل باللي عندنا.
     */
    const val REMOTE_MANIFEST_URL = "https://github.com/fathyoman/app-factory/releases/latest/download/manifest.txt"

    /**
     * قايمة الإصدارات. releases/latest مش بيعتبر الـpre-release إصدار، فكل نسخة من 1287 لـ1292
     * كانت غير مرئية لبيان الكتب. القايمة فيها كل حاجة، والاختيار بيتم منها (ReleaseManifest).
     */
    const val RELEASES_API = "https://api.github.com/repos/fathyoman/app-factory/releases?per_page=40"

    /** الشكلين اللي ممكن يكون بيهم الفهرس جوّه الـAPK. */
    const val GZ_ASSET = "sufi/sufi_corpus.db.gz"
    const val DB_ASSET = "sufi/sufi_corpus.db"

    /**
     * هامش مساحة زيادة قبل التنزيل. في أسوأ لحظة بيكون الملف النازل والقاعدة بعد فك الضغط
     * الاتنين على الجهاز: للكتب الكبيرة (١ جيجا) يعني ٢٤٥ + ١٠٦١ + ١٢٨ ≈ ١.٤ جيجا.
     */
    const val SPACE_MARGIN = 128L * 1024L * 1024L

    /** مفاتيح التخزين المحلي. */
    const val PREFS = "nova_sufi_pack"
    const val KEY_ACTIVE = "active_manifest"

    /** مدة بين كل سؤال للمستودع عن بيان أحدث. */
    const val REMOTE_CHECK_MS = 24L * 60L * 60L * 1000L

    private const val REMOTE_TIMEOUT_MS = 6000

    /**
     * مصدر التنزيل المسموح ومصدر البيان الأحدث. بيتغيّروا في الاختبارات بس (سيرفر محلي)،
     * والتطبيق بيفضل على المستودع دايمًا.
     */
    @Volatile var urlPrefix: String = SufiManifest.URL_PREFIX
    @Volatile var remoteManifestUrl: String = REMOTE_MANIFEST_URL

    /** الرابط اللي اتقرا من القايمة، ووقت ما اتقرا: مش بنسأل GitHub كل مرة. */
    @Volatile private var pickedUrl: String = ""
    @Volatile private var pickedAt: Long = 0L

    @Volatile private var cached: SufiManifest? = null
    @Volatile private var cachedProblem: String = ""

    /** نص البيان اللي جوّه الـAPK. */
    fun manifestText(ctx: Context): String = try {
        ctx.assets.open(MANIFEST_ASSET).use { it.readBytes().toString(Charsets.UTF_8) }
    } catch (t: Throwable) {
        ""
    }

    /** البيان الفعّال: المحفوظ من آخر تثبيت، وإلا اللي في الـAPK. مفيش شبكة هنا. */
    fun manifest(ctx: Context): SufiManifest? = resolve(ctx).manifest

    fun manifestProblem(ctx: Context): String = resolve(ctx).error

    fun resolve(ctx: Context): SufiManifest.Read {
        cached?.let { return SufiManifest.Read(it, "") }
        if (cachedProblem.isNotEmpty()) return SufiManifest.Read(null, cachedProblem)

        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val active = prefs.getString(KEY_ACTIVE, "") ?: ""
        if (active.isNotEmpty()) {
            val saved = SufiManifest.parse(active, urlPrefix)
            if (saved.ok) {
                cached = saved.manifest
                return saved
            }
            // بيان محفوظ بايظ: بنشيله ونرجع لبيان التطبيق بدل ما نقفل الكتب.
            prefs.edit().remove(KEY_ACTIVE).apply()
        }

        val text = manifestText(ctx)
        if (text.isEmpty()) {
            cachedProblem = "بيان الكتب مش موجود في التطبيق"
            return SufiManifest.Read(null, cachedProblem)
        }
        val pinned = SufiPackHash.sha256(text.toByteArray(Charsets.UTF_8))
        if (!pinned.equals(MANIFEST_SHA256, ignoreCase = true)) {
            // البصمة دي بتتأكد وقت البناء كمان (اختبار في SufiManifestTest)، وهنا شبكة أمان على الجهاز.
            cachedProblem = "بيان الكتب اللي في التطبيق مش مطابق لبصمته"
            return SufiManifest.Read(null, cachedProblem)
        }
        val read = SufiManifest.parse(text, urlPrefix)
        if (!read.ok) {
            cachedProblem = read.error
            return read
        }
        cached = read.manifest
        return read
    }

    /** بيثبّت البيان اللي اتنفّذ فعليًا، عشان الحالة تفضل صح بعد ما التطبيق يقفل. */
    fun saveActive(ctx: Context, m: SufiManifest) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_ACTIVE, m.toText())
            .apply()
        cached = m
        cachedProblem = ""
    }

    /**
     * بيان أحدث من المستودع، لو موجود وسليم ومتوافق. كل حاجة فيه بتتفلتر: الصيغة والمخطط
     * والمعالجة لازم يبقوا نفس اللي التطبيق بيعرفه، والعنوان من المستودع، ورقم التسلسل أحدث.
     * أي مشكلة معناها "مفيش جديد" مش "التطبيق وقع".
     */
    /**
     * رابط البيان الأحدث: من القايمة لو قدرنا نقراها، وإلا آخر إصدار (السلوك القديم) كاحتياطي.
     * فشل القايمة مش عطل: بنكمّل باللي عندنا.
     */
    fun currentRemoteUrl(): String {
        /* اختبار أو إعداد صريح بيلغي القراءة من الشبكة. */
        if (remoteManifestUrl != REMOTE_MANIFEST_URL) return remoteManifestUrl
        val now = System.currentTimeMillis()
        if (pickedUrl.isNotEmpty() && now - pickedAt < REMOTE_CHECK_MS) return pickedUrl
        val json = SufiFetch.fetchText(RELEASES_API, 400_000, REMOTE_TIMEOUT_MS)
        val picked = if (json.isNullOrEmpty()) null else ReleaseManifest.pick(json)
        if (!picked.isNullOrEmpty()) {
            pickedUrl = picked
            pickedAt = now
            return picked
        }
        return REMOTE_MANIFEST_URL
    }

    fun newer(ctx: Context, base: SufiManifest): RemoteCheck {
        val at = currentRemoteUrl()
        if (at.isEmpty()) return RemoteCheck(null, false)
        val text = SufiFetch.fetchText(at, 8192, REMOTE_TIMEOUT_MS)
            ?: return RemoteCheck(null, true)
        val m = SufiManifest.parse(text, urlPrefix).manifest
            ?: return RemoteCheck(null, true)
        if (m.seq <= base.seq) return RemoteCheck(null, false)
        if (m.bytes == base.bytes && m.sha256 == base.sha256) return RemoteCheck(null, false)
        if (SufiManifest.compatible(m, versionCode(ctx)).isNotEmpty()) return RemoteCheck(null, false)
        return RemoteCheck(m, false)
    }

    /** نسخة التطبيق الحالية، للمقارنة مع min_native في البيان. */
    fun versionCode(ctx: Context): Long = try {
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    } catch (t: Throwable) {
        0L
    }
}

/**
 * نتيجة السؤال عن بيان أحدث: [manifest] لو فيه أحدث، و[failed] لو السؤال نفسه مامشيش
 * (شبكة أو 404 أو بيان مش مفهوم). الاتنين مش حاجة واحدة: الأول معناه "فيه جديد"،
 * والتاني معناه "مش عارف، وده لازم المستخدم يعرفه مرة واحدة".
 */
data class RemoteCheck(val manifest: SufiManifest?, val failed: Boolean)

/** بصمة SHA-256، في مكان واحد يستخدمه الكود والاختبارات. */
object SufiPackHash {
    fun sha256(bytes: ByteArray): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        md.update(bytes)
        val out = StringBuilder(64)
        for (b in md.digest()) {
            val v = b.toInt() and 0xff
            if (v < 0x10) out.append('0')
            out.append(Integer.toHexString(v))
        }
        return out.toString()
    }
}

enum class SufiPackState { ABSENT, DOWNLOADING, PARTIAL, READY, FAILED }

/**
 * حالة الحزمة زي ما بتتعرض للمستخدم. [phase] بيفرّق بين التنزيل وفك الضغط،
 * و[have]/[total] بالبايت في المرحلة الحالية.
 */
data class SufiPackInstall(
    val state: SufiPackState,
    val finalBytes: Long = 0L,
    val partialBytes: Long = 0L,
    val reason: String = "",
    val phase: String = "",
    val have: Long = 0L,
    val total: Long = 0L,
    val books: Int = 0,
    /** الثواني الباقية في المرحلة الحالية، أو -1 لما مش معروف بعد. */
    val etaSeconds: Long = -1L
) {
    val ready: Boolean get() = state == SufiPackState.READY

    val percent: Int
        get() {
            if (state == SufiPackState.READY) return 100
            if (total <= 0L) return 0
            return ((have * 100L) / total).toInt().coerceIn(0, 100)
        }
}

/**
 * تنزيل الحزمة وتثبيتها.
 *
 * مكان التخزين: مجلد التطبيق على التخزين الخارجي، وبيرجع للتخزين الداخلي لو الخارجي مش متاح.
 * قبل التنزيل بيتأكد من المساحة، وبيحتفظ بالجزء اللي نزل عشان يكمل منه.
 */
class SufiPackInstaller(private val ctx: Context) {

    companion object {
        private const val KEY_ERROR = "error"
        private const val KEY_OK_SHA = "verified_sha"
        private const val KEY_OK_PATH = "verified_path"
        private const val KEY_REMOTE_AT = "remote_checked_at"
        private const val KEY_REMOTE_NOTE = "remote_note"

        /** حالة التنزيل الجاري، بتتقرا من خيط الواجهة عن طريق statusJson. */
        @Volatile private var live: SufiPackInstall? = null

        /** بداية المرحلة الحالية، عشان نقدر نقول للمستخدم فاضل قد إيه. */
        @Volatile private var phaseName: String = ""
        @Volatile private var phaseStartMs: Long = 0L
        @Volatile private var phaseStartHave: Long = 0L

        /** تنزيل أو تثبيت واحد في المرة، مهما كان اللي بدأه. */
        private val inFlight = AtomicBoolean(false)

        /** يمنع مدير المساحة من حذف ملف استكمال تنزيل المكتبة أثناء التثبيت. */
        fun isInstalling(): Boolean = inFlight.get()

        fun externalRoot(ctx: Context): File? = ctx.getExternalFilesDir(null)?.let { File(it, "sufi") }

        fun internalRoot(ctx: Context): File = File(ctx.filesDir, "sufi")

        /** كل الأماكن اللي ممكن يكون فيها الفهرس، الخارجي الأول. */
        fun roots(ctx: Context): List<File> = listOfNotNull(externalRoot(ctx), internalRoot(ctx))

        fun dbIn(root: File): File = File(root, SufiPack.FILE)
        fun partIn(root: File): File = File(root, SufiPack.FILE + ".gz.part")
        fun tmpIn(root: File): File = File(root, SufiPack.FILE + ".tmp")

        /** مكان الفهرس اللي البحث بيقراه: الجاهز لو موجود، وإلا أول مكان محتمل. */
        /* الفهرس الجاهز، وإلا المكان اللي المثبّت بيكتب فيه. النسخة اللي جوّه الـAPK بتتفك في
           الذاكرة الداخلية، فالسقوط على المكان الخارجي كان بيدوّر في مكان فاضي. */
        fun target(ctx: Context): File = readyFile(ctx, false) ?: dbIn(internalRoot(ctx))

        /**
         * الفهرس الجاهز، أو null.
         *
         * [deep] معناها "امسح الملف كله بالبصمة لو العلامة مش موجودة". ده بيتعمل في الخيط اللي
         * في الخلفية بس: قراءة جيجا على خيط الواجهة معناها التطبيق بيتجمّد دقايق.
         */
        fun readyFile(ctx: Context, deep: Boolean = true): File? {
            val m = SufiPack.manifest(ctx) ?: return null
            val prefs = ctx.getSharedPreferences(SufiPack.PREFS, Context.MODE_PRIVATE)
            val okSha = prefs.getString(KEY_OK_SHA, "") ?: ""
            val okPath = prefs.getString(KEY_OK_PATH, "") ?: ""
            for (root in roots(ctx)) {
                val f = dbIn(root)
                if (!f.isFile || f.length() != m.bytes) continue
                if (okPath == f.absolutePath && okSha.equals(m.sha256, ignoreCase = true)) return f
                // ملف في مكانه من غير علامة (بناء أقدم من وجود العلامة): بنتحقق بالكامل مرة واحدة بس،
                // وبنسجّل النتيجة عشان البحث مايدفعش تمن قراءة الملف كله كل مرة.
                if (deep && (okPath.isEmpty() || okPath == f.absolutePath)) {
                    if (SufiFetch.verify(f, m.bytes, m.sha256).isEmpty()) {
                        mark(ctx, f, m)
                        return f
                    }
                }
            }
            return null
        }

        /** فحص سريع من غير قراءة الملف كله: الحجم والبصمة المسجّلة. */
        fun isReady(ctx: Context): Boolean = readyFile(ctx, false) != null

        fun lastError(ctx: Context): String =
            ctx.getSharedPreferences(SufiPack.PREFS, Context.MODE_PRIVATE).getString(KEY_ERROR, "") ?: ""

        /** رسالة واحدة للمستخدم عن حاجة حصلت في الخلفية، بتتعرض مرة واحدة وبتتشال. */
        fun note(ctx: Context): String =
            ctx.getSharedPreferences(SufiPack.PREFS, Context.MODE_PRIVATE).getString(KEY_REMOTE_NOTE, "") ?: ""

        @JvmStatic
        fun clearNote(ctx: Context) {
            ctx.getSharedPreferences(SufiPack.PREFS, Context.MODE_PRIVATE).edit().remove(KEY_REMOTE_NOTE).apply()
        }

        private fun setNote(ctx: Context, message: String) {
            ctx.getSharedPreferences(SufiPack.PREFS, Context.MODE_PRIVATE).edit().putString(KEY_REMOTE_NOTE, message).apply()
        }

        /** هل فيه نسخة من الكتب جوّه الـAPK؟ */
        fun hasBundledAsset(ctx: Context): Boolean = try {
            ctx.assets.open(SufiPack.GZ_ASSET).close()
            true
        } catch (t: Throwable) {
            try { ctx.assets.open(SufiPack.DB_ASSET).close(); true } catch (t2: Throwable) { false }
        }

        /** المحاولة اليدوية: بتشيل مدة الانتظار وبتبدأ من جديد. */
        @JvmStatic
        fun retryNow(ctx: Context) {
            val app = ctx.applicationContext
            app.getSharedPreferences(SufiPack.PREFS, Context.MODE_PRIVATE).edit().remove(KEY_REMOTE_AT).apply()
            ensureInBackground(app)
        }

        /** المساحة الفاضية في المجلد، أو -1 لو مش معروف. */
        fun freeBytes(dir: File): Long = try {
            dir.mkdirs()
            StatFs(dir.absolutePath).availableBytes
        } catch (t: Throwable) {
            -1L
        }

        /** اللي محتاجينه فعليًا: ملف التنزيل + القاعدة بعد فك الضغط + هامش. */
        fun needBytes(m: SufiManifest): Long =
            (if (m.bundled) 0L else m.gzBytes) + m.bytes + SufiPack.SPACE_MARGIN

        /** قرار المساحة، منفصل عشان يتجرّب. -1 معناها "مش عارف" وبنسيب التنزيل يحاول. */
        fun spaceOk(free: Long, need: Long): Boolean = free < 0L || free >= need

        /** رسالة المساحة اللي المستخدم بيشوفها، بكلام عادي وبالأرقام. */
        fun spaceMessage(need: Long, free: Long): String =
            "مساحة الجهاز مش كفاية: محتاجين " + megabytes(need) + " ميجا فاضية، " +
                "والفاضي " + megabytes(free) + " ميجا. فضّي شوية وحاول تاني."

        fun megabytes(bytes: Long): Long = (bytes + (1L shl 19)) shr 20

        /** A gzip starts with 1f 8b; anything else is taken as the database itself. */
        fun isGzip(first: Int, second: Int): Boolean = first == 0x1f && second == 0x8b

        /** Wraps the stream in a GZIPInputStream when its magic says gzip, after putting the bytes back. */
        fun maybeGunzip(input: InputStream): InputStream {
            val buf = java.io.BufferedInputStream(input)
            buf.mark(4)
            val a = buf.read()
            val b = buf.read()
            buf.reset()
            return if (isGzip(a, b)) GZIPInputStream(buf) else buf
        }

        /**
         * Streams [input] into [out], reporting progress. Stops early if the output runs past
         * [expectedBytes]: a wrong or corrupt file must not fill his storage.
         */
        fun copyInto(input: InputStream, out: java.io.OutputStream, expectedBytes: Long, onProgress: (Int) -> Unit): Long {
            val buf = ByteArray(1 shl 20)
            var written = 0L
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
                written += n
                if (written > expectedBytes) break
                if (expectedBytes > 0L) onProgress(((written * 100) / expectedBytes).toInt().coerceIn(0, 100))
            }
            return written
        }

        /**
         * Whether the automatic install should start. Pure, so the rule is testable: only when the
         * pack is not already verified and nothing else is running it.
         */
        fun shouldStart(ready: Boolean, inFlight: Boolean): Boolean = !ready && !inFlight

        /** يبدأ التثبيت في الخلفية ويرجع فورًا. مايرميش أي استثناء. */
        @JvmStatic
        fun ensureInBackground(ctx: Context) {
            val app = ctx.applicationContext
            val startedAt = android.os.SystemClock.elapsedRealtime()
            Thread {
                try {
                    val result = ensureInstalled(app)
                    android.util.Log.i(
                        "NOVA_STARTUP",
                        "sufi_pack_done_ms=" + (android.os.SystemClock.elapsedRealtime() - startedAt) +
                            " state=" + result.state + " phase=" + result.phase +
                            " reason=" + result.reason.take(160)
                    )
                } catch (t: Throwable) {
                    val why = "تعذر تجهيز حزمة الكتب: " + t.javaClass.simpleName +
                        (t.message?.take(160)?.let { ": " + it } ?: "")
                    try { fail(app, why) }
                    catch (persist: Throwable) { android.util.Log.e("NOVA_STARTUP", "could not persist book-pack failure", persist) }
                    android.util.Log.e(
                        "NOVA_STARTUP",
                        "sufi_pack_failed_ms=" + (android.os.SystemClock.elapsedRealtime() - startedAt) + " reason=" + why,
                        t
                    )
                }
            }.apply { isDaemon = true; name = "nova-sufi-pack" }.start()
        }

        /**
         * الحالة الحالية، من غير أي شغل ولا شبكة. [deep] زي readyFile: التحقق الكامل
         * بيتعمل في الخلفية بس.
         */
        fun stateOf(ctx: Context, deep: Boolean = true): SufiPackInstall {
            live?.let { if (it.state == SufiPackState.DOWNLOADING) return it }
            val m = SufiPack.manifest(ctx)
                ?: return SufiPackInstall(SufiPackState.FAILED, reason = SufiPack.manifestProblem(ctx))
            val err = lastError(ctx)
            readyFile(ctx, deep)?.let {
                return SufiPackInstall(SufiPackState.READY, it.length(), 0L, "", "ready", it.length(), it.length(), m.books)
            }
            for (root in roots(ctx)) {
                val part = partIn(root)
                if (part.isFile && part.length() > 0L) {
                    return SufiPackInstall(
                        SufiPackState.PARTIAL, 0L, part.length(), err, "download",
                        part.length(), if (m.bundled) 0L else m.gzBytes, m.books
                    )
                }
                val final = dbIn(root)
                if (final.isFile) {
                    // ملف بالحجم الصح بس من غير علامة: الخيط اللي في الخلفية بيتحقق منه دلوقتي.
                    if (!deep && final.length() == m.bytes) {
                        return SufiPackInstall(SufiPackState.DOWNLOADING, 0L, 0L, "", "verify", 0L, 0L, m.books, -1L)
                    }
                    val why = err.ifEmpty { "الفهرس اللي في مكانه مش مطابق للبيان" }
                    return SufiPackInstall(SufiPackState.FAILED, final.length(), 0L, why, "verify", final.length(), m.bytes, m.books)
                }
            }
            return if (err.isNotEmpty()) SufiPackInstall(SufiPackState.FAILED, reason = err, books = m.books)
            else SufiPackInstall(SufiPackState.ABSENT, books = m.books)
        }

        /** الحالة بصيغة JSON للواجهة. */
        @JvmStatic
        fun statusJson(ctx: Context): String {
            val st = stateOf(ctx, false)
            val sb = StringBuilder(200)
            sb.append('{')
            sb.append("\"state\":\"").append(stateName(st.state)).append("\",")
            sb.append("\"phase\":\"").append(st.phase).append("\",")
            sb.append("\"have\":").append(st.have).append(',')
            sb.append("\"total\":").append(st.total).append(',')
            sb.append("\"pct\":").append(st.percent).append(',')
            sb.append("\"eta\":").append(st.etaSeconds).append(',')
            sb.append("\"books\":").append(st.books).append(',')
            sb.append("\"msg\":").append(SufiStore.jsonString(st.reason)).append(',')
            sb.append("\"note\":").append(SufiStore.jsonString(note(ctx)))
            sb.append('}')
            return sb.toString()
        }

        private fun stateName(s: SufiPackState): String = when (s) {
            SufiPackState.READY -> "ready"
            SufiPackState.DOWNLOADING -> "downloading"
            SufiPackState.PARTIAL -> "partial"
            SufiPackState.FAILED -> "failed"
            SufiPackState.ABSENT -> "absent"
        }

        /**
         * التثبيت نفسه: بيقرا البيان، ويختار الطريق (تنزيل أو فك من الـAPK)، ويتحقق، وبيسجّل النتيجة.
         */
        @JvmStatic
        fun ensureInstalled(ctx: Context): SufiPackInstall = ensureInstalled(ctx, false)

        /**
         * [force] بيتخطى مدة الانتظار بين كل سؤال للمستودع، وبيتستخدم لما المستخدم يدوس بنفسه.
         */
        @JvmStatic
        fun ensureInstalled(ctx: Context, force: Boolean): SufiPackInstall {
            val base = SufiPack.manifest(ctx) ?: return fail(ctx, SufiPack.manifestProblem(ctx))
            val problem = SufiManifest.compatible(base, SufiPack.versionCode(ctx))
            if (problem.isNotEmpty()) return fail(ctx, problem)

            val ready = readyFile(ctx) != null
            var m = base
            if (force || !ready || remoteDue(ctx)) {
                val check = SufiPack.newer(ctx, base)
                stampRemote(ctx)
                // السؤال نفسه لو مامشيش، المستخدم لازم يعرف مرة واحدة، مش يسيب يتساءل.
                if (check.failed) setNote(ctx, "مش قادر أوصل للسيرفر أشوف إذا فيه كتب أحدث. هحاول تاني بعد ٢٤ ساعة.")
                check.manifest?.let { m = it }
            }
            if (ready && m.seq == base.seq) return SufiPackInstall(SufiPackState.READY, books = m.books)
            if (!shouldStart(ready = false, inFlight = inFlight.get())) return stateOf(ctx)
            if (!inFlight.compareAndSet(false, true)) return stateOf(ctx)
            try {
                val result = if (m.bundled) installBundled(ctx, m) else installDownloaded(ctx, m)
                if (result.ready) return result
                // التنزيل مشي وحش وفيه نسخة جوّه التطبيق: منسيبش المستخدم من غير كتب.
                if (!m.bundled && base.bundled && hasBundledAsset(ctx)) {
                    val fallback = installBundled(ctx, base)
                    if (fallback.ready) {
                        setNote(ctx, "النت مش مساعد دلوقتي، ففتحت الكتب اللي في التطبيق. النسخة الأحدث هتنزل لما النت يرجع.")
                        return fallback
                    }
                }
                return result
            } catch (t: Throwable) {
                return fail(ctx, t.message ?: "حصلت مشكلة والتثبيت وقف")
            } finally {
                inFlight.set(false)
                live = null
            }
        }

        private fun remoteDue(ctx: Context): Boolean {
            val last = ctx.getSharedPreferences(SufiPack.PREFS, Context.MODE_PRIVATE).getLong(KEY_REMOTE_AT, 0L)
            return System.currentTimeMillis() - last > SufiPack.REMOTE_CHECK_MS
        }

        private fun stampRemote(ctx: Context) {
            ctx.getSharedPreferences(SufiPack.PREFS, Context.MODE_PRIVATE).edit()
                .putLong(KEY_REMOTE_AT, System.currentTimeMillis()).apply()
        }

        /** الفهرس جوّه الـAPK: بيتفك لملف مؤقت، ويتحقق، وبعدين بيتنقل مكانه. */
        private fun installBundled(ctx: Context, m: SufiManifest): SufiPackInstall {
            val root = internalRoot(ctx).apply { mkdirs() }
            val tmp = tmpIn(root)
            if (tmp.exists()) tmp.delete()
            /* فك الضغط بيكتب ١٢١ ميجا في ذاكرة التطبيق. لو المساحة مش كفاية بنقولها قبل ما نبدأ،
               بدل ما النسخ يقف في النص والاستثناء يتوه. */
            val free = freeBytes(root)
            if (!spaceOk(free, needBytes(m))) return fail(ctx, spaceMessage(needBytes(m), free))
            publish(m, "unpack", 0L, m.bytes)
            val raw = try {
                openPackAsset(ctx)
            } catch (t: Throwable) {
                return fail(ctx, "مفيش نسخة من الكتب جوّه التطبيق، ومقدرتش أنزّل نسخة. اتأكد من النت ودوس هنا.")
            }
            raw.use { opened ->
                val src = maybeGunzip(opened)
                tmp.outputStream().use { out ->
                    copyInto(src, out, m.bytes) { pct ->
                        // ١٠٠٪ بعد التحقق بس، مش بعد آخر بايت مكتوب.
                        val shown = if (pct >= 100) 99 else pct
                        publish(m, "unpack", m.bytes * shown / 100L, m.bytes)
                    }
                }
            }
            val bad = SufiFetch.verify(tmp, m.bytes, m.sha256)
            if (bad.isNotEmpty()) {
                tmp.delete()
                return fail(ctx, "فك الكتب طلع غلط: " + bad)
            }
            return place(ctx, m, root, tmp, verified = true)
        }

        /**
         * الكتب من المستودع: مساحة أولًا، وبعدين تنزيل بيكمل من نص الطريق، وبعدين فك ضغط وتحقق.
         * الجزء النازل بيفضل مكانه لو أي خطوة وقفت.
         */
        private fun installDownloaded(ctx: Context, m: SufiManifest): SufiPackInstall {
            if (com.builder.htmlapp.net.NovaNet.isOffline(ctx)) {
                return fail(ctx, com.builder.htmlapp.net.NovaNet.refuse("تنزيل الكتب"))
            }
            val root = (externalRoot(ctx) ?: internalRoot(ctx)).apply { mkdirs() }
            val url = m.url ?: return fail(ctx, "البيان مفيهوش عنوان تنزيل")
            val part = partIn(root)

            val free = freeBytes(root)
            if (!spaceOk(free, needBytes(m))) return fail(ctx, spaceMessage(needBytes(m), free))

            val before = if (part.isFile) part.length() else 0L
            if (before > 0L) publish(m, "download", before, m.gzBytes)

            val dl = SufiFetch.download(url, part, m.gzBytes, m.gzSha256 ?: "") { have, total ->
                publish(m, "download", have, total)
            }
            if (!dl.ok) return fail(ctx, dl.error, part.length())

            val tmp = tmpIn(root)
            if (tmp.exists()) tmp.delete()
            publish(m, "unpack", 0L, m.bytes)
            val un = SufiFetch.gunzip(part, tmp, m.bytes, m.sha256) { have, total ->
                publish(m, "unpack", have, total)
            }
            if (!un.ok) {
                part.delete()
                return fail(ctx, un.error)
            }
            part.delete()
            return place(ctx, m, root, tmp, verified = true)
        }

        /** ينقل الملف المتحقق منه لمكانه ويسجّل البصمة، ويرجع حالة جاهزة. */
        private fun place(ctx: Context, m: SufiManifest, root: File, tmp: File, verified: Boolean = false): SufiPackInstall {
            root.mkdirs()
            val final = dbIn(root)
            val old = File(root, SufiPack.FILE + ".old")
            if (old.exists()) old.delete()
            if (final.exists() && !final.renameTo(old)) final.delete()
            if (!tmp.renameTo(final)) {
                // نقل بين نظامين ملفات مختلفين: بننسخ ونمسح.
                try {
                    tmp.inputStream().use { input -> final.outputStream().use { out -> input.copyTo(out, 1 shl 20) } }
                    tmp.delete()
                } catch (t: Throwable) {
                    tmp.delete()
                    if (old.exists()) old.renameTo(final)
                    return fail(ctx, "مش قادر أحط الفهرس في مكانه")
                }
            }
            // الملف اتفك ضغطه وهو بيتكتب بالبصمة، أو اتحقق منه قبل النقل، فمش لازم نقري جيجا تاني.
            val bad = if (verified && final.length() == m.bytes) "" else SufiFetch.verify(final, m.bytes, m.sha256)
            if (bad.isNotEmpty()) {
                final.delete()
                if (old.exists()) old.renameTo(final)
                return fail(ctx, "الفهرس اللي اتحط مش مطابق للبيان: " + bad)
            }
            old.delete()
            // الفهرس اللي في مكانه بقى نسخة جديدة: أي اتصال مفتوح لسه قارئ القديم.
            SufiStore.closeIdle()
            mark(ctx, final, m)
            SufiPack.saveActive(ctx, m)
            return SufiPackInstall(SufiPackState.READY, final.length(), 0L, "", "ready", final.length(), final.length(), m.books)
        }

        private fun mark(ctx: Context, file: File, m: SufiManifest) {
            ctx.getSharedPreferences(SufiPack.PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_OK_SHA, m.sha256)
                .putString(KEY_OK_PATH, file.absolutePath)
                .remove(KEY_ERROR)
                .apply()
        }

        /**
         * الوقت الباقي في المرحلة: من سرعة اللي اتعمل من أول المرحلة.
         * بيرجع -1 لو لسه بدري (أول ٣ ثواني) عشان مايقولش رقم غلط في الأول.
         */
        fun etaSeconds(elapsedMs: Long, done: Long, have: Long, total: Long): Long {
            if (elapsedMs < 3000L || done <= 0L || total <= have) return -1L
            val perByte = elapsedMs.toDouble() / done.toDouble()
            val left = ((total - have) * perByte) / 1000.0
            if (left <= 0.0) return 0L
            return if (left > 86400.0) 86400L else left.toLong()
        }

        private fun publish(m: SufiManifest, phase: String, have: Long, total: Long) {
            val now = System.currentTimeMillis()
            if (phase != phaseName) {
                phaseName = phase
                phaseStartMs = now
                phaseStartHave = have
            }
            val eta = etaSeconds(now - phaseStartMs, have - phaseStartHave, have, total)
            live = SufiPackInstall(SufiPackState.DOWNLOADING, 0L, have, "", phase, have, total, m.books, eta)
        }

        private fun fail(ctx: Context, message: String, partial: Long = 0L): SufiPackInstall {
            ctx.getSharedPreferences(SufiPack.PREFS, Context.MODE_PRIVATE).edit().putString(KEY_ERROR, message).apply()
            live = null
            return SufiPackInstall(
                if (partial > 0L) SufiPackState.PARTIAL else SufiPackState.FAILED,
                0L, partial, message, "", partial, 0L, SufiPack.manifest(ctx)?.books ?: 0
            )
        }

        /**
         * The bundled pack, whichever form the packager stored: the .gz as shipped, or the database
         * itself when AAPT2 has already unpacked the asset.
         */
        private fun openPackAsset(ctx: Context): InputStream =
            try { ctx.assets.open(SufiPack.GZ_ASSET) } catch (missing: java.io.IOException) { ctx.assets.open(SufiPack.DB_ASSET) }
    }

    fun state(): SufiPackInstall = stateOf(ctx)

    /** المستخدم اختار ملف بنفسه: بننسخه ونتحقق منه بنفس البيان. */
    fun importFrom(uri: Uri, onProgress: (Int) -> Unit, onDone: (SufiPackInstall) -> Unit) {
        val m = SufiPack.manifest(ctx)
        if (m == null) {
            return onDone(SufiPackInstall(SufiPackState.FAILED, reason = SufiPack.manifestProblem(ctx)))
        }
        val root = (externalRoot(ctx) ?: internalRoot(ctx)).apply { mkdirs() }
        val part = partIn(root)
        try {
            if (part.exists()) part.delete()
            val raw: InputStream = ctx.contentResolver.openInputStream(uri)
                ?: return onDone(SufiPackInstall(SufiPackState.FAILED, reason = "مش قادر أفتح الملف"))
            raw.use { opened ->
                val src = maybeGunzip(opened)
                part.outputStream().use { out -> copyInto(src, out, m.bytes, onProgress) }
            }
            val bad = SufiFetch.verify(part, m.bytes, m.sha256)
            if (bad.isNotEmpty()) {
                part.delete()
                return onDone(SufiPackInstall(SufiPackState.FAILED, reason = "الملف مش هو اللي البيان بيقوله: " + bad))
            }
            onDone(place(ctx, m, root, part, verified = true))
        } catch (t: Throwable) {
            onDone(SufiPackInstall(SufiPackState.FAILED, reason = t.message ?: "فشل النسخ"))
        }
    }
}
