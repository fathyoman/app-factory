package com.builder.htmlapp.pkg

import android.content.Context
import com.builder.htmlapp.engine.skills.SkillCatalog
import com.builder.htmlapp.packs.PackInstall
import com.builder.htmlapp.registry.NovaRegistry
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import org.json.JSONObject

/**
 * متجر الحزم: من «الحزمة موجودة في السجل» لـ«اتثبتت على الجهاز» — في مكان واحد.
 *
 * ليه الملف ده موجود: السجل ومدير الحزم كانوا حاجتين الكوتلن بيعرفهم واللي بيستخدم نوفا مش
 * شايفهم. هنا القايمة اللي بتتعرض (من السجل) والتحميل اللي بيحصل (بمدير الحزم) بقوا في دالة
 * واحدة، فأي سطح — شاشة أو كلام — بيقرا من نفس المكان.
 *
 * اللي بيضمنه:
 *  - القايمة من السجل نفسه: كل حزمة في `packs/dist` ظاهرة بحالتها. الحزمة اللي لسه مش منشورة
 *    وموقّعة بتتقري `pending` — مفيش حزمة بتتخترع من الشبكة.
 *  - التحميل بمفتاح واحد: البيان بيتجاب من نفس المصدر (`BASE_URL/<id>/manifest.txt`)، وبعدها
 *    [PkgManager] هو اللي بيقرر — توقيع وتوافق — قبل أي كتابة.
 *  - الموافقة هي الدوسة: الدالة دي بتتنادى بعد ما المستخدم يدوس «نزّل»، فبتروح لـ[PkgManager]
 *    بـ`confirmed = true`. مفيش تثبيت بلا دوسة.
 *  - بعد التثبيت، الملفات بقت على الجهاز، و[com.builder.htmlapp.engine.skills.SkillCatalog]
 *    بيقراها في أول مرة يتبني بعدها — مفيش حالة محفوظة في الرام تخلي الحاجة الجديدة مستخبية.
 *
 * اللي ما بيعملهوش: ما بيلمسش ملف محروس، وما بيختار حزمة بدل المستخدم، وما بيقول «اتنزّلت»
 * قبل ما [PkgManager] يقول إنها نزلت.
 */
object PackStore {

    /** حزمة كما هي في السجل، ومعاها حالتها على الجهاز. */
    data class Item(
        val id: String,
        val type: String,
        val titleAr: String,
        val version: Int,
        val files: Int,
        val signed: Boolean,
        val installed: Boolean,
    ) {
        /** جاهزة للتحميل: منشورة وموقّعة ومش متسطّبة. */
        val ready: Boolean get() = signed && !installed
    }

    /** نتيجة محاولة تحميل: نص واحد بيتقال للمستخدم، ونجحت ولا لأ. */
    data class Outcome(val ok: Boolean, val text: String)

    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "nova-pack-store").apply { isDaemon = true }
    }

    fun packsDir(app: Context): File = File(app.filesDir, NovaRegistry.PACKS_DIR)
    fun skillsRoot(app: Context): File = File(app.filesDir, "skills")
    fun logFile(app: Context): File = File(app.filesDir, "pkg-changes.log")

    /** نص السجل المشحون، أو null لو مش مقروء. */
    fun registryJson(app: Context): String? = try {
        app.assets.open(NovaRegistry.ASSET).bufferedReader().use { it.readText() }
    } catch (e: Exception) {
        null
    }

    /**
     * قايمة الحزم من نص السجل. `installed` هي المعرّفات اللي على الجهاز. أي حزمة بلا معرّف أو
     * بلا نوع بتتخطى — السجل نفسه بيمنعها، ولو حصلت هنا بتفضل مش ظاهرة بدل ما تكسر القايمة.
     */
    fun items(registryJson: String?, installed: Set<String>): List<Item> {
        if (registryJson.isNullOrBlank()) return emptyList()
        val root = try {
            JSONObject(registryJson)
        } catch (e: Exception) {
            return emptyList()
        }
        val arr = root.optJSONArray("packages") ?: return emptyList()
        val out = ArrayList<Item>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").trim()
            val type = o.optString("type").trim()
            if (id.isEmpty() || type.isEmpty()) continue
            out.add(
                Item(
                    id = id,
                    type = type,
                    titleAr = o.optString("title_ar").ifBlank { id },
                    version = o.optInt("version", 0),
                    files = o.optInt("files", 0),
                    signed = o.optBoolean("signed", false),
                    installed = installed.contains(id),
                )
            )
        }
        return out.sortedBy { it.id }
    }

    /**
     * اللي متسطّب فعلًا على الجهاز. بيتقاس بالمعرّفات المعروفة: مجلد الحزمة اسمه
     * [PkgManager.dirName] للمعرّف، فمفيش تخمين عكسي من اسم المجلد.
     *
     * المجلد بيتحسب تثبيت لو فيه أثر تثبيت: سجل مهارات (`skills.json`) أو مؤشر نسخة
     * (`PackInstall.POINTER`). مجلد نص-نص من محاولة فاشلة مش تثبيت، وده اللي يخلي القايمة
     * تقول الحقيقة بعد أي محاولة ما كملتش.
     */
    fun installed(packsDir: File, ids: Collection<String>): Map<String, Int> {
        val out = HashMap<String, Int>()
        for (id in ids) {
            val dir = File(packsDir, PkgManager.dirName(id))
            if (!dir.isDirectory) continue
            val version = versionOf(dir) ?: continue
            out[id] = version
        }
        return out
    }

    private fun versionOf(dir: File): Int? {
        val record = File(dir, SkillsPackApplier.RECORD)
        if (record.isFile) {
            return try {
                JSONObject(record.readText()).optInt("version", 1).coerceAtLeast(1)
            } catch (e: Exception) {
                1
            }
        }
        val pointer = File(dir, PackInstall.POINTER)
        if (pointer.isFile) return pointer.readText().trim().removePrefix("v").toIntOrNull()
        return null
    }

    /** التحميل في الخلفية، والنتيجة بترجع على الخيط اللي نادى. */
    fun install(app: Context, id: String, onDone: (Outcome) -> Unit) {
        val ctx = app.applicationContext
        worker.execute { onDone(installNow(ctx, id)) }
    }

    /**
     * التثبيت نفسه. الترتيب مقصود: بيان من المصدر → [PkgManager] (توقيع · توافق) → المطبِّق
     * حسب النوع. أي خطوة تفشل، السبب بيتقال زي ما هو، ومفيش «تمام» من غير تثبيت حقيقي.
     */
    fun installNow(app: Context, id: String): Outcome {
        val known = items(registryJson(app), emptySet())
        val item = known.firstOrNull { it.id == id }
            ?: return Outcome(false, "مفيش حزمة بالمعرّف ده في السجل: " + id)
        if (!item.signed) {
            return Outcome(false, "«" + item.titleAr + "» لسه مش منشورة وموقّعة، فمفيش حاجة تتحمّل")
        }
        val manifest = fetchText(PackInstallAdapter.BASE_URL.trimEnd('/') + "/" + id + "/manifest.txt")
            ?: return Outcome(false, "مقدرتش أجيب بيان الحزمة — يمكن مفيش نت")
        val installer = installerFor(app, item.type)
            ?: return Outcome(false, "نوع الحزمة ده لسه مش مدعوم للتثبيت: " + item.type)
        val installedNow = installed(packsDir(app), known.map { it.id })
        val step = PkgManager.install(
            manifestText = manifest,
            ctx = compatContext(app, installedNow),
            publicKeyB64 = PkgSign.PINNED_PUBLIC_KEY,
            confirmed = true,
            installer = installer,
            log = changeLog(app),
        )
        return when (step) {
            is PkgManager.Step.Ok -> {
                /* أي كتالوج مهارات في الرام بيعيد القراءة من الرسالة اللي بعدها. */
                try { SkillCatalog.invalidateAll() } catch (e: Throwable) { /* كاش بس */ }
                Outcome(true, "«" + item.titleAr + "» اتنزّلت — شغالة من دلوقتي")
            }
            is PkgManager.Step.Refused -> Outcome(false, step.why)
            is PkgManager.Step.Failed -> Outcome(false, "فشل التثبيت: " + step.why)
        }
    }

    /** المطبِّق حسب نوع الحزمة. النوع اللي مفيش له مطبِّق بيرجع null بدل ما يتحسب ناجح. */
    fun installerFor(app: Context, type: String): PkgManager.Installer? = when (type) {
        "design" -> PackInstallAdapter(packsDir(app), logFile(app))
        "skills" -> SkillsPackApplier(skillsRoot(app), packsDir(app), logFile(app))
        else -> null
    }

    /** سياق التوافق: نسخة التطبيق، وصلاحياته المعلنة، واللي متسطّب. */
    fun compatContext(app: Context, installed: Map<String, Int>): PkgCompat.Context {
        var version = 0
        var perms: List<String> = emptyList()
        try {
            val info = app.packageManager.getPackageInfo(app.packageName, android.content.pm.PackageManager.GET_PERMISSIONS)
            version = if (android.os.Build.VERSION.SDK_INT >= 28) {
                info.longVersionCode.toInt()
            } else {
                @Suppress("DEPRECATION") info.versionCode
            }
            perms = (info.requestedPermissions ?: emptyArray()).toList()
        } catch (e: Exception) {
            /* بلا معلومات الحزمة: التوافق هيرفض بسبب واضح بدل ما يعدّي على العميان. */
        }
        return PkgCompat.Context(platformVersion = version, appPermissions = perms, installed = installed)
    }

    private fun changeLog(app: Context) = object : PkgManager.ChangeLog {
        override fun append(line: String) {
            try {
                val f = logFile(app)
                f.parentFile?.mkdirs()
                java.io.FileOutputStream(f, true).use { it.write((line + "\n").toByteArray(Charsets.UTF_8)) }
            } catch (e: Exception) {
                /* السجل التشخيصي مش أهم من التثبيت. */
            }
        }
    }

    /** بيان الحزمة كنص من المصدر. https بس، وبسقف حجم. */
    private fun fetchText(url: String): String? {
        if (!url.startsWith("https://")) return null
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 20000
                instanceFollowRedirects = true
            }
            if (conn.responseCode != 200) return null
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (text.length > MAX_MANIFEST_CHARS) null else text
        } catch (e: Exception) {
            null
        } finally {
            try { conn?.disconnect() } catch (e: Exception) { /* مفيش حاجة نعملها */ }
        }
    }

    private const val MAX_MANIFEST_CHARS = 64 * 1024
}
