package com.builder.htmlapp.localbrain

import java.io.File
import org.json.JSONObject

/**
 * Where the phone's space actually goes, and what is safe to delete.
 *
 * ٢٦ ديسمبر ٢٠٢٦ (فتحي): «التطبيق ٦ جيجا — الستة دول بتوع إيه». الحساب هنا من أحجام الملفات
 * نفسها (`File.length()`)، مش من تقديرات: كل مجلد بيقول كم بايت وكم ملف.
 *
 * والقاعدة الحاكمة في التنضيف: **ممنوع يتمسح حاجة شغالة**. يعني:
 *  - `.part` بتاع موديل بيتنزّل دلوقت مابيتلمسش (التنزيل بيكمّل منه).
 *  - أجزاء المكتبة (`part-N.gz`) مابتتمسحش غير لما `salma.db` تكون موجودة (اتجمّعت).
 *  - الموديل المثبّت، `salma.db`، وموديل التفريغ والأفاتار مابيتلمسوش أبدًا — دول الشغل نفسه.
 *
 * الدوال هنا بتاخد `File` صريح (مش `Context`) عشان تتست من غير تليفون.
 */
object StoragePlan {

    /** اسم مجلد الموديلات جوه مساحة التطبيق الخارجية. */
    const val MODELS = "models"
    const val KNOWLEDGE = "knowledge"
    const val EMBED = "embed"
    const val AVATAR = "avatar"

    /**
     * ما ينفعش يتمسح: لواحق الملفات المؤقتة اللي التنزيل بيسيبها. `.old` هو الملف اللي
     * [com.builder.htmlapp.engine.ModelDownloader] بيزحه قبل ما يحط الجديد مكانه، و`.lock` قفل
     * التنزيل. الاتنين بيبقوا لو التنزيل اتقتل في نصه.
     */
    val TEMP_SUFFIXES = listOf(".part", ".part.tmp", ".old", ".lock")

    private fun dirBytes(dir: File?, excludedTopLevel: Set<String> = emptySet()): Pair<Long, Int> {
        if (dir == null || !dir.isDirectory) { return 0L to 0 }
        var bytes = 0L
        var files = 0
        val stack = ArrayDeque<File>()
        stack.addLast(dir)
        while (stack.isNotEmpty()) {
            val f = stack.removeLast()
            val kids = try { f.listFiles() } catch (_: Throwable) { null } ?: continue
            for (k in kids) {
                if (f == dir && k.name in excludedTopLevel) continue
                if (k.isDirectory) { stack.addLast(k) } else {
                    bytes += try { k.length() } catch (_: Throwable) { 0L }
                    files++
                }
            }
        }
        return bytes to files
    }

    /** حجم مجلد أو ملف واحد، بالبايت وعدد الملفات. */
    fun sizeOf(f: File?): Pair<Long, Int> =
        if (f != null && f.isFile) (try { f.length() } catch (_: Throwable) { 0L }) to 1 else dirBytes(f)

    /** يحسب كل جذور الحزمة مرة واحدة، حتى لو لها تخزين داخلي وخارجي. */
    fun sizeOfRoots(roots: List<File>): Pair<Long, Int> {
        val seen = HashSet<String>()
        var bytes = 0L
        var files = 0
        roots.forEach { root ->
            val key = try { root.canonicalPath } catch (_: Throwable) { root.absolutePath }
            if (seen.add(key)) {
                val size = sizeOf(root)
                bytes += size.first
                files += size.second
            }
        }
        return bytes to files
    }

    /**
     * خريطة «اسم المكان → (بايت، ملفات)» زي ما الشاشة بتعرضها.
     * الترتيب ثابت عشان الشاشة والتست يتفقوا.
     */
    fun sizes(
        models: File?,
        knowledge: File?,
        embed: File?,
        avatar: File?,
        sufi: List<File>?,
        cache: File?,
        apkGate: File?,
        files: File?
    ): LinkedHashMap<String, Pair<Long, Int>> {
        val out = LinkedHashMap<String, Pair<Long, Int>>()
        out["models"] = sizeOf(models)
        out["knowledge"] = sizeOf(knowledge)
        out["embed"] = sizeOf(embed)
        out["avatar"] = sizeOf(avatar)
        out["sufi"] = if (sufi == null) 0L to 0 else sizeOfRoots(sufi)
        // cacheDir contains apk-gate; report that folder separately without counting it twice.
        out["cache"] = dirBytes(cache, setOf("apk-gate"))
        out["apkGate"] = sizeOf(apkGate)
        out["logs"] = logBytes(files)
        // filesDir contains the named folders and the three tracked logs. Count only uncategorized
        // content here so the dashboard's category total equals actual bytes, not overlapping sums.
        out["files"] = dirBytes(files, setOf(KNOWLEDGE, EMBED, AVATAR, "sufi", *LOG_NAMES.toTypedArray()))
        return out
    }

    /** أسماء اللوجات اللي التطبيق بيكتبها في `filesDir` (كيلوبايتات، بس بتتراكم). */
    val LOG_NAMES = listOf("nova-jobs.jsonl", "nova-audit.jsonl", "nova-bridge-audit.jsonl")

    fun logs(files: File?): List<File> {
        if (files == null) { return emptyList() }
        val out = ArrayList<File>()
        for (n in LOG_NAMES) {
            val f = File(files, n)
            if (f.isFile) { out.add(f) }
        }
        return out
    }

    fun logBytes(files: File?): Pair<Long, Int> {
        val ls = logs(files)
        return ls.fold(0L) { a, f -> a + sizeOf(f).first } to ls.size
    }

    /** لوج قديم: أقدم من أسبوع. اللوج الحديث بيتسيب عشان التشخيص يفضل شغال. */
    const val LOG_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000

    /** ملف APK جاهز للتثبيت وعدّى عليه ٦ ساعات = تثبيت ماحصلش، مش محتاجينه. */
    const val STAGED_MAX_AGE_MS = 6L * 60 * 60 * 1000

    /**
     * الملفات المؤقتة اللي ينفع تتمسح دلوقت.
     *
     * @param downloading فيه تنزيل موديل شغال — ساعتها `.part` بتاعه بيتمسك.
     * @param dbAssembled `salma.db` موجودة — ساعتها أجزاء المكتبة بقت زيادة.
     */
    fun temps(
        models: File?,
        knowledge: File?,
        cache: File?,
        files: File?,
        stagedApk: File?,
        downloading: Boolean,
        dbAssembled: Boolean,
        sufiRoots: List<File> = emptyList(),
        sufiReady: Boolean = false,
        sufiInstalling: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): List<File> {
        val out = ArrayList<File>()
        if (!downloading) {
            models?.listFiles()?.forEach { f ->
                if (f.isFile && (TEMP_SUFFIXES.any { f.name.endsWith(it) })) { out.add(f) }
            }
            /* موديل الكتالوج بيتنزّل في `models/cat/<id>/`، والـ.part بتاعه كان بيتسيب هناك للأبد. */
            File(models, "cat").listFiles()?.forEach { id ->
                if (!id.isDirectory) return@forEach
                id.listFiles()?.forEach { f ->
                    if (f.isFile && TEMP_SUFFIXES.any { f.name.endsWith(it) }) { out.add(f) }
                }
            }
        }
        if (dbAssembled) {
            knowledge?.listFiles()?.forEach { f ->
                if (f.isFile && (Regex("^part-[0-9]+\\.gz$").matches(f.name) || f.name == "salma.db.part")) {
                    out.add(f)
                }
            }
        }
        /* كاش المحرك: بيتولّد تاني لوحده، مفيش فيه حاجة مستخدم بتحتاجه بعد الإغلاق. */
        cache?.listFiles()?.forEach { f ->
            if (f.isDirectory && (f.name == "gguf" || f.name == "litertlm")) { out.add(f) }
        }
        /* لوج قديم بس — اللوج الجديد هو اللي التشخيص بيقرا منه. */
        logs(files).forEach { f ->
            if (nowMs - f.lastModified() > LOG_MAX_AGE_MS) { out.add(f) }
        }
        /* نسخة الكتب القديمة/المؤقتة لا تُمس إلا بعد وجود قاعدة سليمة قابلة للفتح. */
        if (sufiReady && !sufiInstalling) {
            sufiRoots.forEach { root ->
                listOf("sufi_corpus.db.old", "sufi_corpus.db.tmp", "sufi_corpus.db.gz.part").forEach { name ->
                    val f = File(root, name)
                    if (f.isFile) out.add(f)
                }
            }
        }
        /* APK جاهز للتثبيت وعدّى عليه وقت طويل: التثبيت اللي كان مستنيه ماحصلش. */
        if (stagedApk != null && stagedApk.isFile && nowMs - stagedApk.lastModified() > STAGED_MAX_AGE_MS) {
            out.add(stagedApk)
        }
        return out
    }

    /** الأجزاء اللي الشاشة بتعرضها بزرار مسح لوحدها (٢٩ ديسمبر، فتحي: «زر مسح لكل واحدة»). */
    val PART_KEYS = listOf("models", "cache", "logs", "apk", "sufi")

    /**
     * الجزء اللي الملف المؤقت بينتمي له. الترتيب مقصود: الـAPK قبل الكاش (لأنه جوه cache)،
     * واللوجات بعد الكاش.
     */
    fun partKey(f: File, models: File?, cache: File?, sufiRoots: List<File>, stagedApk: File?): String {
        fun under(root: File?): Boolean {
            if (root == null) { return false }
            return try { f.canonicalPath.startsWith(root.canonicalPath + File.separator) } catch (_: Throwable) { false }
        }
        if (stagedApk != null && f.name == stagedApk.name && under(stagedApk.parentFile)) { return "apk" }
        if (under(models)) { return "models" }
        if (sufiRoots.any { under(it) }) { return "sufi" }
        if (under(cache)) { return "cache" }
        if (LOG_NAMES.contains(f.name)) { return "logs" }
        return "other"
    }

    /** تجميع المؤقتات بالجزء: كل جزء وملفاته، عشان المسح يبقى «امسح ده» مش «امسح الكل». */
    fun groupParts(
        temps: List<File>,
        models: File?,
        cache: File?,
        sufiRoots: List<File>,
        stagedApk: File?
    ): LinkedHashMap<String, List<File>> {
        val out = LinkedHashMap<String, List<File>>()
        for (k in PART_KEYS) { out[k] = emptyList() }
        for (f in temps) {
            val k = partKey(f, models, cache, sufiRoots, stagedApk)
            if (out.containsKey(k)) { out[k] = (out[k] ?: emptyList()) + f }
        }
        return out
    }

    /** حجم اللي هيطلع لو التنضيف اتنفّذ — بيتقال لفتحي قبل ما يدوس. */
    fun tempBytes(temps: List<File>): Long = temps.fold(0L) { acc, f -> acc + sizeOf(f).first }

    /**
     * ينفّذ التنضيف ويرجّع (اللي اتحرر، اللي فشل).
     * مابيرميش استثناء: ملف مقفول بيتسجّل في `kept` والتاني بيكمّل.
     */
    fun clean(temps: List<File>): Pair<Long, List<String>> {
        var freed = 0L
        val kept = ArrayList<String>()
        for (f in temps) {
            val bytes = sizeOf(f).first
            val ok = try {
                if (f.isDirectory) f.deleteRecursively() else f.delete()
            } catch (_: Throwable) { false }
            if (ok) freed += bytes else kept.add(f.name)
        }
        return freed to kept
    }

    fun json(map: LinkedHashMap<String, Pair<Long, Int>>, extra: JSONObject? = null): JSONObject {
        val o = JSONObject()
        for ((k, v) in map) {
            o.put(k, JSONObject().put("bytes", v.first).put("files", v.second))
        }
        extra?.let { for (key in it.keys()) { o.put(key, it.get(key)) } }
        return o
    }
}
