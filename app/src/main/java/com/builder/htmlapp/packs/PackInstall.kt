package com.builder.htmlapp.packs

import java.io.File
import java.security.MessageDigest

/**
 * تثبيت حزمة كوحدة واحدة: تنزيل، تحقق، وضع مكانه، ختم — والترتيب هو الضمانة.
 *
 * القاعدة اللي الملف ده كله مبني عليها: **الحزمة القديمة ما تتلمسش لحد ما الجديدة تتحقق**.
 * الملف بينزل في `.part`، بيتفحص الحجم والبصمة عليه هو نفسه (مش على كلام اللي نزّل)، وبعد كده
 * بس بيتحول لاسمه النهائي. أي فشل قبل كده بيسيب اللي كان مثبت زي ما هو.
 *
 * التنزيل نفسه مش هنا: بيتحقن في [install] كدالة. السبب إن قواعد التنزيل والاستكمال وإعادة
 * المحاولة موجودة بالفعل في ModelDownloader ومكتوب عليها تستات؛ إعادة كتابتها هنا كانت هتخلي
 * نسختين تختلفوا بعد أول تعديل. اللي بيوصّل الاتنين هو `ModelDownloader.download(allowedHost=…)`:
 * نفس القواعد، والمضيف المسموح بييجي من تعريف الحزمة بدل مضيف الموديل.
 */
object PackInstall {

    /** اسم ملف الختم جوه مجلد الحزم. */
    const val STAMP = "installed.txt"

    /** هامش مساحة فوق حجم الحزمة، لأن الملف بينزل ويتحول في نفس المجلد. */
    const val SPACE_MARGIN = 16L * 1024L * 1024L

    /** نتيجة التنزيل زي ما التثبيت شايفها. الرفض مش فشل: الأول معناه «مش هينفع أبدأ»، والتاني «بدأت ووقفت». */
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

    /** اللي مكتوب في ختم آخر تثبيت ناجح. */
    data class Stamp(val id: String, val version: Int, val sha256: String, val sizeBytes: Long)

    /** ملف الحزمة النهائي على الجهاز. الاسم مشتق من المعرّف، فمفيش مسار بيتاخد من بره. */
    fun file(dir: File, id: String): File = File(dir, id + ".pack")

    /** الختم، أو null لو مش موجود أو مش مفهوم. ختم تالف = مفيش تثبيت، مش تثبيت مجهول. */
    fun stamp(dir: File): Stamp? {
        val f = File(dir, STAMP)
        if (!f.isFile) return null
        return try {
            val map = HashMap<String, String>()
            f.readLines().forEach { line ->
                val i = line.indexOf('=')
                if (i > 0) map[line.substring(0, i).trim()] = line.substring(i + 1).trim()
            }
            val id = map["id"] ?: return null
            val version = map["version"]?.toIntOrNull() ?: return null
            val sha = map["sha256"] ?: return null
            val size = map["size"]?.toLongOrNull() ?: return null
            if (!Regex("^[0-9a-f]{64}$").matches(sha) || size <= 0L || version < 1) return null
            Stamp(id, version, sha, size)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * التثبيت.
     *
     * @param confirmed دوسة فتحي. من غيرها مفيش أي بايت بينزل.
     * @param freeBytes مساحة فاضية على الجهاز، محقونة عشان الاختبار ما يحتاجش قرص حقيقي.
     * @param fetch اللي بينزّل فعلًا: (url, dest, size, sha256, onProgress) -> [Fetch].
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
            val target = file(dir, spec.id)
            val part = File(dir, spec.id + ".pack.part")
            val current = stamp(dir)
            /* نفس البصمة ونفس النسخة والملف موجود وسليم: مفيش تنزيل، ومفيش كتابة. */
            if (current != null && current.sha256 == spec.sha256 && current.version == spec.version &&
                target.isFile && sha256(target) == spec.sha256
            ) {
                return Result.AlreadyInstalled(spec.id, spec.version, dir)
            }
            return try {
                dir.mkdirs()
                if (!dir.isDirectory) return Result.Failed("مقدرتش أجهّز مجلد الحزم")
                if (freeBytes() < spec.sizeBytes + SPACE_MARGIN) {
                    return Result.Refused("مساحة التخزين مش كفاية للحزمة")
                }
                when (val got = fetch(spec.url, part, spec.sizeBytes, spec.sha256, onProgress)) {
                    is Fetch.Refused -> return Result.Refused(got.why)
                    is Fetch.Failed -> return Result.Failed(got.why)
                    Fetch.Ok -> {}
                }
                if (!part.isFile) return Result.Failed("التنزيل رجع تمام ومفيش ملف على الجهاز")
                val got = part.length()
                if (got != spec.sizeBytes) {
                    /* الحجم مش مطابق: الملف ناقص، وسايبه عشان التنزيل يكمّل منه لو حب. */
                    return Result.Failed("الحزمة وصلت " + got + " من " + spec.sizeBytes + " بايت")
                }
                if (sha256(part) != spec.sha256) {
                    part.delete()
                    return Result.Failed("بصمة الحزمة مش مطابقة، والملف اتمسح. اللي كان مثبت زي ما هو.")
                }
                if (!part.renameTo(target)) {
                    return Result.Failed("مقدرتش أحط الحزمة مكانها. القديمة زي ما هي، والجديدة محفوظة.")
                }
                if (!writeStamp(dir, spec)) {
                    return Result.Failed("الحزمة اتحطت بس ختمها ماتكتبش، فهتتنزّل تاني في المرة الجاية")
                }
                Result.Installed(spec.id, spec.version, dir)
            } catch (e: Exception) {
                Result.Failed("التثبيت وقف: " + (e.message ?: e.javaClass.simpleName))
            }
        }
    }

    /** الختم بيتكتب على ملف مؤقت وبعدين بيتحول، عشان ختم نصف-مكتوب ما يبقاش «تثبيت ناجح». */
    private fun writeStamp(dir: File, spec: PackSpec): Boolean {
        val tmp = File(dir, STAMP + ".tmp")
        val text = "id=" + spec.id + "\nversion=" + spec.version + "\nsha256=" + spec.sha256 +
            "\nsize=" + spec.sizeBytes + "\n"
        return try {
            tmp.writeText(text)
            val ok = tmp.renameTo(File(dir, STAMP))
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
