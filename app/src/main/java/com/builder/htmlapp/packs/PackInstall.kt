package com.builder.htmlapp.packs

import java.io.File
import java.security.MessageDigest

/**
 * تثبيت حزمة كوحدة واحدة: تنزيل كل ملفاتها في مكان تجهيز معزول، تحقق من كل ملف، ختم **داخل التجهيز**،
 * وبعد كده تفعيل بنقلة واحدة على **مؤشر**.
 *
 * الشكل على الجهاز:
 * ```
 * packs/<id>/current        ملف المؤشر: اسم النسخة النشطة (v2 مثلاً)
 * packs/<id>/v1/            نسخة كاملة: ملفاتها + installed.txt
 * packs/<id>/v2/
 * packs/.staging/<id>/v2/   التجهيز — بيتحول لمجلد النسخة بعد التحقق
 * ```
 *
 * ليه مؤشر ومجلدات مرقّمة: `rename` لمجلد فوق مجلد غير فاضي بيفشل على POSIX، فالترقية بـrename
 * واحد على المجلد مستحيلة. التفعيل هنا = **نقلة واحدة** على ملف المؤشر (كتابة `current.tmp` ثم
 * `rename` فوق `current`، وده استبدال ذرّي). مجلد النسخة بيتحط في مكانه قبل كده وهو مش مسار حي.
 *
 * القواعد:
 *  - التجهيز في [PackTrusted.stagingDir] — نفس مكان تجهيز PackTrusted، مش مجلد تاني.
 *  - الختم بيتكتب **جوه التجهيز قبل التفعيل**؛ مفيش كتابة جوه مجلد الحزمة بعد التفعيل.
 *  - مفيش نقل مزدوج ولا رجوع على المسار الحي: لو أي خطوة فشلت قبل المؤشر، المسار الحي زي ما هو.
 *  - التنضيف (النسخ القديمة) بيحصل **قبل** التفعيل، مش بعده.
 */
object PackInstall {

    /** اسم ملف الختم جوه مجلد النسخة. */
    const val STAMP = "installed.txt"

    /** اسم ملف المؤشر اللي بيقول أي نسخة نشطة. */
    const val POINTER = "current"

    /** هامش مساحة فوق حجم الحزمة. */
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

    /** اللي مكتوب في ختم نسخة. */
    data class Stamp(val id: String, val version: Int, val files: List<StampedFile>)

    /** مجلد الحزمة (فيه المؤشر والنسخ). */
    fun dir(dir: File, id: String): File = File(dir, id)

    /** اسم مجلد النسخة. */
    fun versionName(version: Int): String = "v" + version

    /** النسخة النشطة حسب المؤشر، أو null لو مفيش مؤشر مفهوم. */
    fun activeVersion(target: File, io: PackTrusted.Io = PackTrusted.RealIo): String? {
        val raw = io.readText(File(target, POINTER))?.trim() ?: return null
        if (!Regex("^v[1-9][0-9]{0,8}$").matches(raw)) return null
        return raw
    }

    /** مجلد النسخة النشطة، أو null. */
    fun activeDir(target: File, io: PackTrusted.Io = PackTrusted.RealIo): File? {
        val v = activeVersion(target, io) ?: return null
        return File(target, v)
    }

    /** ختم النسخة النشطة، أو null لو مش موجود أو مش مفهوم. */
    fun stamp(target: File, io: PackTrusted.Io = PackTrusted.RealIo): Stamp? {
        val d = activeDir(target, io) ?: return null
        return stampOf(d, io)
    }

    /** ختم مجلد نسخة معيّن (يستخدمه الاختبار والقراءة). */
    fun stampOf(versionDir: File, io: PackTrusted.Io = PackTrusted.RealIo): Stamp? {
        val text = io.readText(File(versionDir, STAMP)) ?: return null
        return try {
            var id: String? = null
            var version: Int? = null
            val files = ArrayList<StampedFile>()
            text.lines().forEach { line ->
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
     * @param io كل عمليات القرص، عشان الاختبار يعدّها.
     */
    fun install(
        spec: PackSpec,
        dir: File,
        confirmed: Boolean,
        freeBytes: () -> Long,
        fetch: (url: String, dest: File, size: Long, sha256: String, onProgress: (Long) -> Unit) -> Fetch,
        onProgress: (Long) -> Unit = {},
        io: PackTrusted.Io = PackTrusted.RealIo,
    ): Result {
        if (!confirmed) return Result.Refused("التثبيت مش هيبدأ غير لما تدوس موافقة")
        PackCatalog.problem(spec)?.let { return Result.Refused(it) }
        val lock = PackLocks.acquire(spec.id)
            ?: return Result.Refused("فيه تثبيت شغال بالفعل. استنى لما يخلص.")
        lock.use {
            val packDir = dir(dir, spec.id)
            val version = versionName(spec.version)
            val versionDir = File(packDir, version)
            val pointer = File(packDir, POINTER)
            val active = activeVersion(packDir, io)
            val stagedDir = PackTrusted.stagingDir(versionDir)

            return try {
                /* نفس النسخة نشطة وسليمة: مفيش تنزيل ومفيش كتابة. */
                if (active == version && verifyDir(versionDir, spec, io)) {
                    return Result.AlreadyInstalled(spec.id, spec.version, packDir)
                }
                /* النسخة موجودة وسليمة بس مش نشطة: نقلة واحدة على المؤشر. */
                if (io.isDir(versionDir) && verifyDir(versionDir, spec, io)) {
                    return if (writePointer(packDir, pointer, version, io)) {
                        Result.Installed(spec.id, spec.version, packDir)
                    } else {
                        Result.Failed("النسخة موجودة بس المؤشر ماتغيّرش")
                    }
                }
                /* النسخة موجودة وتالفة: لو هي النشطة مش هتمسح من تحت فتحي. */
                if (io.isDir(versionDir)) {
                    if (active == version) {
                        return Result.Refused("النسخة النشطة تالفة. محتاج تدخل قبل ما تتستبدل.")
                    }
                    deleteTree(versionDir, io)
                }
                if (freeBytes() < spec.files.sumOf { it.sizeBytes } + SPACE_MARGIN) {
                    return Result.Refused("مساحة التخزين مش كفاية للحزمة")
                }

                /* تجهيز معزول — نفس مكان تجهيز PackTrusted. */
                deleteTree(stagedDir, io)
                if (!io.mkdirs(stagedDir)) return Result.Failed("مقدرتش أجهّز مكان التجهيز")
                for (f in spec.files) {
                    val dest = File(stagedDir, f.name)
                    when (val got = fetch(f.url, dest, f.sizeBytes, f.sha256, onProgress)) {
                        is Fetch.Refused -> { deleteTree(stagedDir, io); return Result.Refused(got.why) }
                        is Fetch.Failed -> { deleteTree(stagedDir, io); return Result.Failed(got.why) }
                        Fetch.Ok -> {}
                    }
                    if (!io.isFile(dest)) {
                        deleteTree(stagedDir, io)
                        return Result.Failed("التنزيل رجع تمام ومفيش ملف: " + f.name)
                    }
                    val m = io.measure(dest)
                    if (m == null || m.size != f.sizeBytes) {
                        deleteTree(stagedDir, io)
                        return Result.Failed("الملف «" + f.name + "» مش بالحجم المطلوب")
                    }
                    if (m.sha256 != f.sha256) {
                        deleteTree(stagedDir, io)
                        return Result.Failed("بصمة الملف «" + f.name + "» مش مطابقة. الحزمة المثبتة زي ما هي.")
                    }
                }
                /* الختم جوه التجهيز، قبل أي تفعيل. */
                if (!writeStamp(stagedDir, spec, io)) {
                    deleteTree(stagedDir, io)
                    return Result.Failed("مقدرتش أكتب ختم الحزمة في التجهيز")
                }
                if (!verifyDir(stagedDir, spec, io)) {
                    deleteTree(stagedDir, io)
                    return Result.Failed("التجهيز نفسه مش مطابق للتعريف بعد الختم")
                }

                /* التنضيف قبل التفعيل: النسخ القديمة اللي مش نشطة. */
                pruneOldVersions(packDir, keep = active, io)

                /* تحضير: مجلد النسخة بيحط في مكانه (مش مسار حي — المؤشر لسه على القديم). */
                if (!io.isDir(packDir) && !io.mkdirs(packDir)) {
                    deleteTree(stagedDir, io)
                    return Result.Failed("مقدرتش أجهّز مجلد الحزمة")
                }
                if (!io.rename(stagedDir, versionDir)) {
                    deleteTree(stagedDir, io)
                    return Result.Failed("مقدرتش أنقل النسخة الجديدة مكانها. النسخة النشطة زي ما هي.")
                }
                /* التفعيل: نقلة واحدة على المؤشر، وهي آخر كتابة. */
                if (!writePointer(packDir, pointer, version, io)) {
                    return Result.Failed("النسخة اتحطت بس المؤشر ماتغيّرش، فالنسخة القديمة لسه نشطة")
                }
                Result.Installed(spec.id, spec.version, packDir)
            } catch (e: Exception) {
                try { deleteTree(stagedDir, io) } catch (e2: Exception) {}
                Result.Failed("التثبيت وقف: " + (e.message ?: e.javaClass.simpleName))
            }
        }
    }

    /**
     * قراءة الحزمة من داخل الكود: محتوى ملفات **النسخة النشطة** بعد التأكد إنها هي اللي اتختمت.
     * بترجع null لو المؤشر مش موجود أو أي ملف اتغيّر بعد التثبيت.
     */
    fun contents(target: File, id: String, io: PackTrusted.Io = PackTrusted.RealIo): Map<String, String>? {
        val d = activeDir(target, io) ?: return null
        val st = stampOf(d, io) ?: return null
        if (st.id != id) return null
        val out = LinkedHashMap<String, String>()
        for (f in st.files) {
            val file = File(d, f.name)
            if (!io.isFile(file)) return null
            val m = io.measure(file) ?: return null
            if (m.size != f.sizeBytes || m.sha256 != f.sha256) return null
            out[f.name] = io.readText(file) ?: return null
        }
        return out
    }

    /** كل ملفات النسخة مطابقة للتعريف وختمها مطابق؟ */
    private fun verifyDir(versionDir: File, spec: PackSpec, io: PackTrusted.Io): Boolean {
        val st = stampOf(versionDir, io) ?: return false
        if (st.id != spec.id || st.version != spec.version) return false
        if (st.files.size != spec.files.size) return false
        for (f in spec.files) {
            val s = st.files.firstOrNull { it.name == f.name } ?: return false
            if (s.sizeBytes != f.sizeBytes || s.sha256 != f.sha256) return false
            val m = io.measure(File(versionDir, f.name)) ?: return false
            if (m.size != f.sizeBytes || m.sha256 != f.sha256) return false
        }
        return true
    }

    /** المؤشر بيتكتب في ملف مؤقت وبعدين بيتحول: استبدال ذرّي، ونقلة واحدة على المسار الحي. */
    private fun writePointer(packDir: File, pointer: File, version: String, io: PackTrusted.Io): Boolean {
        return try {
            val tmp = File(packDir, POINTER + ".tmp")
            io.writeText(tmp, version + "\n")
            io.rename(tmp, pointer)
        } catch (e: Exception) {
            false
        }
    }

    /** بينضف النسخ اللي مش نشطة. بيحصل **قبل** التفعيل، مش بعده. */
    private fun pruneOldVersions(packDir: File, keep: String?, io: PackTrusted.Io) {
        if (!io.isDir(packDir)) return
        for (f in io.list(packDir)) {
            val name = f.name
            if (!Regex("^v[1-9][0-9]{0,8}$").matches(name)) continue
            if (name == keep) continue
            deleteTree(f, io)
        }
    }

    private fun writeStamp(versionDir: File, spec: PackSpec, io: PackTrusted.Io): Boolean {
        val sb = StringBuilder()
        sb.append("id=").append(spec.id).append('\n')
        sb.append("version=").append(spec.version).append('\n')
        for (f in spec.files) {
            sb.append("file=").append(f.name).append('|').append(f.sizeBytes).append('|')
                .append(f.sha256).append('\n')
        }
        return try {
            io.writeText(File(versionDir, STAMP), sb.toString())
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun deleteTree(f: File, io: PackTrusted.Io) {
        if (io.isDir(f)) {
            for (c in io.list(f)) deleteTree(c, io)
        }
        io.delete(f)
    }

    /** sha256 للملف. البصمة بتتحسب على البايت اللي على الجهاز. */
    fun sha256(file: File): String? = PackTrusted.measure(file)?.sha256
}
