package com.builder.htmlapp.packs

import java.io.File
import java.security.MessageDigest

/**
 * تثبيت حزمة كوحدة واحدة: تنزيل كل ملفاتها، تحقق من كل واحد، وبعد كده تفعيل مرة واحدة وختم.
 *
 * القاعدة اللي الملف ده كله مبني عليها: **الحزمة المثبتة ما تتلمسش لحد ما كل ملفات الجديدة تتحقق**.
 * الملفات بتنزل في مجلد تجهيز (`.staging`)، كل ملف بيتفحص الحجم والبصمة عليه هو نفسه (مش على كلام
 * اللي نزّل)، وبعد ما كلهم يعدّوا بيتحوّل مجلد التجهيز لمجلد الحزمة في خطوة واحدة. أي فشل في أي
 * ملف بيسيب الحزمة المثبتة وختمها زي ما هما، وبيمسح التجهيز.
 *
 * التنزيل نفسه مش هنا: بيتحقن في [install] كدالة. السبب إن قواعد التنزيل والاستكمال وإعادة
 * المحاولة موجودة بالفعل في ModelDownloader ومكتوب عليها تستات؛ إعادة كتابتها هنا كانت هتخلي
 * نسختين تختلفوا بعد أول تعديل. اللي بيوصّل الاتنين هو `ModelDownloader.download(allowedHost=…)`:
 * نفس القواعد، والمضيف المسموح بييجي من تعريف الحزمة بدل مضيف الموديل.
 */
object PackInstall {

    /** اسم ملف الختم جوه مجلد الحزمة. */
    const val STAMP = "installed.txt"

    /** هامش مساحة فوق حجم الحزمة، لأن الملفات بتنزل في مجلد تجهيز قبل التفعيل. */
    const val SPACE_MARGIN = 16L * 1024L * 1024L

    /** نتيجة تنزيل ملف واحد زي ما التثبيت شايفها. */
    sealed class Fetch {
        object Ok : Fetch()
        data class Refused(val why: String) : Fetch()
        data class Failed(val why: String) : Fetch()
    }

    sealed class Result {
        data class Installed(val id: String, val version: Int, val dir: File) : Result()
        data class AlreadyInstalled(val id: String, val version: Int, val dir: File) : Result()
        data class Refused(val why: String) : Result()
        data class Failed(val why: String) : Result()
    }

    /** ملف واحد مثبت: اسمه وحجمه وبصمته كما اتأكدوا وقت التثبيت. */
    data class StampedFile(val name: String, val sizeBytes: Long, val sha256: String)

    /** اللي مكتوب في ختم آخر تثبيت ناجح. */
    data class Stamp(val id: String, val version: Int, val files: List<StampedFile>)

    /** مجلد الحزمة على الجهاز. الاسم مشتق من المعرّف، فمفيش مسار بيتاخد من بره. */
    fun dir(dir: File, id: String): File = File(dir, id)

    /** الختم، أو null لو مش موجود أو مش مفهوم. ختم تالف = مفيش تثبيت، مش تثبيت مجهول. */
    fun stamp(dir: File): Stamp? {
        val f = File(dir, STAMP)
        if (!f.isFile) return null
        return try {
            var id: String? = null
            var version: Int? = null
            val files = ArrayList<StampedFile>()
            f.readLines().forEach { line ->
                val i = line.indexOf('=')
                if (i <= 0) return@forEach
                val k = line.substring(0, i).trim()
                val v = line.substring(i + 1).trim()
                when (k) {
                    "id" -> id = v
                    "version" -> version = v.toIntOrNull()
                    "file" -> {
                        val parts = v.split('|')
                        if (parts.size == 3) {
                            val size = parts[1].toLongOrNull()
                            if (size != null && Regex("^[0-9a-f]{64}$").matches(parts[2])) {
                                files.add(StampedFile(parts[0], size, parts[2]))
                            }
                        }
                    }
                }
            }
            val idv = id
            val vid = version
            if (idv == null || vid == null || vid < 1 || files.isEmpty()) return null
            Stamp(idv, vid, files)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * التثبيت.
     *
     * @param confirmed دوسة فتحي. من غيرها مفيش أي بايت بينزل.
     * @param freeBytes مساحة فاضية على الجهاز، محقونة عشان الاختبار ما يحتاجش قرص حقيقي.
     * @param fetch اللي بينزّل ملف واحد فعلًا: (url, dest, size, sha256, onProgress) -> [Fetch].
     */
    fun install(
        spec: PackSpec,
        dir: File,
        confirmed: Boolean,
        freeBytes: () -> Long,
        fetch: (url: String, dest: File, size: Long, sha256: String, onProgress: (Long) -> Unit) -> Fetch,
        onProgress: (Long) -> Unit = {},
    ): Result {
        if (!confirmed) return Result.Refused("التثبيت مش هيبدأ غير لما تدوس موافقة")
        PackCatalog.problem(spec)?.let { return Result.Refused(it) }
        val lock = PackLocks.acquire(spec.id)
            ?: return Result.Refused("فيه تثبيت شغال بالفعل. استنى لما يخلص.")
        lock.use {
            val target = dir(dir, spec.id)
            val staging = File(dir, spec.id + ".staging")
            val current = stamp(target)
            if (current != null && current.version == spec.version && sameFiles(current, spec) &&
                contents(target, spec.id) != null
            ) {
                return Result.AlreadyInstalled(spec.id, spec.version, target)
            }
            return try {
                dir.mkdirs()
                if (!dir.isDirectory) return Result.Failed("مقدرتش أجهّز مجلد الحزم")
                val need = spec.files.sumOf { it.sizeBytes } + SPACE_MARGIN
                if (freeBytes() < need) return Result.Refused("مساحة التخزين مش كفاية للحزمة")
                staging.deleteRecursively()
                if (!staging.mkdirs()) return Result.Failed("مقدرتش أجهّز مكان التجهيز")
                for (f in spec.files) {
                    val dest = File(staging, f.name)
                    when (val got = fetch(f.url, dest, f.sizeBytes, f.sha256, onProgress)) {
                        is Fetch.Refused -> { staging.deleteRecursively(); return Result.Refused(got.why) }
                        is Fetch.Failed -> { staging.deleteRecursively(); return Result.Failed(got.why) }
                        Fetch.Ok -> {}
                    }
                    if (!dest.isFile) {
                        staging.deleteRecursively()
                        return Result.Failed("التنزيل رجع تمام ومفيش ملف: " + f.name)
                    }
                    val size = dest.length()
                    if (size != f.sizeBytes) {
                        staging.deleteRecursively()
                        return Result.Failed("الملف «" + f.name + "» وصل " + size + " من " + f.sizeBytes + " بايت")
                    }
                    if (sha256(dest) != f.sha256) {
                        staging.deleteRecursively()
                        return Result.Failed("بصمة الملف «" + f.name + "» مش مطابقة. الحزمة المثبتة زي ما هي.")
                    }
                }
                /* كل الملفات عدّت: التفعيل خطوة واحدة. القديمة بتتشال بعد ما الجديدة تاخد مكانها. */
                val old = File(dir, spec.id + ".old")
                old.deleteRecursively()
                val hadOld = target.exists()
                if (hadOld && !target.renameTo(old)) {
                    staging.deleteRecursively()
                    return Result.Failed("مقدرتش أزح الحزمة القديمة. القديمة زي ما هي.")
                }
                if (!staging.renameTo(target)) {
                    if (hadOld) old.renameTo(target)
                    staging.deleteRecursively()
                    return Result.Failed("مقدرتش أحط الحزمة الجديدة مكانها. القديمة رجعت زي ما كانت.")
                }
                old.deleteRecursively()
                if (!writeStamp(target, spec)) {
                    return Result.Failed("الحزمة اتحطت بس ختمها ماتكتبش، فهتتنزّل تاني في المرة الجاية")
                }
                Result.Installed(spec.id, spec.version, target)
            } catch (e: Exception) {
                staging.deleteRecursively()
                Result.Failed("التثبيت وقف: " + (e.message ?: e.javaClass.simpleName))
            }
        }
    }

    /**
     * قراءة الحزمة من داخل الكود: بترجع محتوى كل ملف بعد التأكد إنه هو اللي اتختم، أو null لو
     * الختم مش موجود أو أي ملف اتغيّر بعد التثبيت. القارئ مش بيثق في الاسم: بيقارن البصمة.
     */
    fun contents(target: File, id: String): Map<String, String>? {
        val st = stamp(target) ?: return null
        if (st.id != id) return null
        val out = LinkedHashMap<String, String>()
        for (f in st.files) {
            val file = File(target, f.name)
            if (!file.isFile || file.length() != f.sizeBytes) return null
            if (sha256(file) != f.sha256) return null
            out[f.name] = file.readText()
        }
        return out
    }

    private fun sameFiles(st: Stamp, spec: PackSpec): Boolean {
        if (st.files.size != spec.files.size) return false
        val byName = st.files.associateBy { it.name }
        for (f in spec.files) {
            val s = byName[f.name] ?: return false
            if (s.sha256 != f.sha256 || s.sizeBytes != f.sizeBytes) return false
        }
        return true
    }

    /** الختم بيتكتب على ملف مؤقت وبعدين بيتحول، عشان ختم نصف-مكتوب ما يبقاش «تثبيت ناجح». */
    private fun writeStamp(target: File, spec: PackSpec): Boolean {
        val tmp = File(target, STAMP + ".tmp")
        val sb = StringBuilder()
        sb.append("id=").append(spec.id).append('\n')
        sb.append("version=").append(spec.version).append('\n')
        for (f in spec.files) {
            sb.append("file=").append(f.name).append('|').append(f.sizeBytes).append('|')
                .append(f.sha256).append('\n')
        }
        return try {
            tmp.writeText(sb.toString())
            val ok = tmp.renameTo(File(target, STAMP))
            if (!ok) tmp.delete()
            ok
        } catch (e: Exception) {
            tmp.delete()
            false
        }
    }

    /** sha256 للملف. البصمة بتتحسب على البايت اللي على الجهاز، مش على اللي المفروض توصله. */
    fun sha256(file: File): String? = try {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        md.digest().joinToString("") { b -> String.format("%02x", b) }
    } catch (e: Exception) {
        null
    }
}
