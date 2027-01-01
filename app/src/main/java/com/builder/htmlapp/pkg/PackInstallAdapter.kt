package com.builder.htmlapp.pkg

import com.builder.htmlapp.packs.PackCatalog
import com.builder.htmlapp.packs.PackFile
import com.builder.htmlapp.packs.PackInstall
import com.builder.htmlapp.packs.PackSpec
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * تنفيذ [PkgManager.Installer] على الجهاز: بيحوّل البيان لحزمة [PackSpec] ويسلّمها لـ[PackInstall]
 * اللي بيعمل التجهيز المعزول والتحقق والتفعيل بنقلة واحدة على المؤشر.
 *
 * الملف ده رفيع بقصد: كل منطق التثبيت (تجهيز · قياس · تفعيل · قفل) موجود في packs/ من قبل
 * النهاردة ومقيس بتستاته. اللي بيتضاف هنا حاجتين بس: تحويل البيان، وسحب الملفات من الشبكة
 * بالسقف الصحيح.
 *
 * اللي ما بيعملهوش: ما بياخدش قرار. التوقيع والتوافق والموافقة كلهم قبل ما يتنادى ([PkgManager]).
 */
class PackInstallAdapter(
    private val packsDir: File,
    private val logFile: File,
    private val fetchFile: ((url: String, dest: File, size: Long, sha256: String) -> PackInstall.Fetch)? = null,
) : PkgManager.Installer {

    /** التنزيل الفعلي: الافتراضي https، والتست بيحقن بديله. */
    private fun download(url: String, dest: File, size: Long, sha256: String): PackInstall.Fetch {
        val injected = fetchFile
        return if (injected != null) injected(url, dest, size, sha256) else httpFetch(url, dest, size, sha256)
    }

    override fun install(manifest: PkgManifest, confirmed: Boolean): PkgManager.Step {
        if (!confirmed) return PkgManager.Step.Refused("التثبيت مش هيبدأ غير لما تدوس موافقة")
        val spec = try {
            specOf(manifest)
        } catch (e: IllegalArgumentException) {
            return PkgManager.Step.Refused(e.message ?: "البيان مش صالح للتثبيت")
        }
        PackCatalog.problem(spec)?.let { return PkgManager.Step.Refused(it) }
        val dir = PkgManager.dirName(manifest.id)
        val result = PackInstall.install(
            spec = spec,
            dir = packsDir,
            confirmed = true,
            freeBytes = { packsDir.usableSpace },
            fetch = { url, dest, size, sha, _ -> download(url, dest, size, sha) },
        )
        return when (result) {
            is PackInstall.Result.Installed -> PkgManager.Step.Ok
            is PackInstall.Result.AlreadyInstalled -> PkgManager.Step.Refused("النسخة " + manifest.version + " متسطّبة بالفعل")
            is PackInstall.Result.Refused -> PkgManager.Step.Refused(result.why)
            is PackInstall.Result.Failed -> PkgManager.Step.Failed(result.why)
            else -> PkgManager.Step.Failed("نتيجة تثبيت مش معروفة")
        }.also { note("install " + manifest.id + " v" + manifest.version + " dir=" + dir) }
    }

    override fun remove(id: String): PkgManager.Step {
        val packDir = File(packsDir, PkgManager.dirName(id))
        if (!packDir.isDirectory) return PkgManager.Step.Refused("الحزمة مش متسطّبة")
        return if (deleteTree(packDir)) {
            note("remove " + id)
            PkgManager.Step.Ok
        } else {
            PkgManager.Step.Failed("مقدرتش أمسح مجلد الحزمة")
        }
    }

    override fun rollback(id: String): PkgManager.Step {
        val packDir = File(packsDir, PkgManager.dirName(id))
        if (!packDir.isDirectory) return PkgManager.Step.Refused("الحزمة مش متسطّبة")
        val versions = versionDirs(packDir)
        if (versions.size < 2) return PkgManager.Step.Refused("مفيش نسخة قديمة ترجع لها")
        val active = PackInstall.activeVersion(packDir)?.removePrefix("v")?.toIntOrNull()
        val target = versions.filter { it != active }.maxOrNull()
            ?: return PkgManager.Step.Refused("مفيش نسخة قديمة ترجع لها")
        return if (writePointer(packDir, target)) {
            note("rollback " + id + " -> " + target)
            PkgManager.Step.Ok
        } else {
            PkgManager.Step.Failed("المؤشر ماتغيّرش")
        }
    }

    /** بيان → حزمة بالشكل اللي packs/ بيفهمه. أي حقل ناقص بيرمي برسالة عربية. */
    private fun specOf(m: PkgManifest): PackSpec {
        val base = BASE_URL.trimEnd('/')
        val host = URL(base).host
        if (!base.startsWith("https://")) throw IllegalArgumentException("مصدر الحزم لازم يكون https")
        val files = m.files.map { f ->
            PackFile(f.name, base + "/" + m.id + "/" + f.name, f.bytes, f.sha256)
        }
        return PackSpec(
            id = PkgManager.dirName(m.id),
            titleAr = if (m.type == "design") "ثيم: " + m.id else m.id,
            host = host,
            files = files,
            minNative = m.minPlatform,
            version = m.version,
        )
    }

    private fun note(line: String) {
        try {
            logFile.parentFile?.mkdirs()
            FileOutputStream(logFile, true).use { out ->
                out.write((System.currentTimeMillis().toString() + " " + line + "\n").toByteArray(Charsets.UTF_8))
            }
        } catch (e: Exception) {
            /* سجل مساعد: فشل الكتابة مش سبب يفشّل حاجة نجحت. */
        }
    }

    private fun versionDirs(packDir: File): List<Int> =
        (packDir.listFiles() ?: emptyArray())
            .filter { it.isDirectory && it.name.startsWith("v") }
            .mapNotNull { it.name.removePrefix("v").toIntOrNull() }
            .sorted()

    private fun writePointer(packDir: File, version: Int): Boolean {
        return try {
            val tmp = File(packDir, "current.tmp")
            tmp.writeText("v" + version)
            val pointer = File(packDir, PackInstall.POINTER)
            if (pointer.exists()) pointer.delete()
            tmp.renameTo(pointer)
        } catch (e: Exception) {
            false
        }
    }

    private fun deleteTree(f: File): Boolean {
        if (!f.exists()) return true
        val kids = f.listFiles()
        if (kids != null) for (k in kids) if (!deleteTree(k)) return false
        return f.delete()
    }

    companion object {
        /**
         * مصدر الحزم: نفس مستودع نوفا اللي بيستخدمه تحديث الواجهة (OTA)، تحت `packs/`.
         * الاسم ده هو العقد بين اللي بيبني الحزمة واللي بينزّلها.
         */
        const val BASE_URL = "https://raw.githubusercontent.com/fathyoman/app-factory/main/packs/dist"

        /** أقصى حجم لملف واحد عند التنزيل. الحد الأكبر للحزمة كلها في [PkgCompat]. */
        const val MAX_FILE_BYTES = 64L * 1024 * 1024

        /**
         * تنزيل ملف واحد إلى مكانه. بيرجع [PackInstall.Fetch.Failed] برسالة مفهومة بدل ما
         * يرمي، والتحقق من الحجم والبصمة بعد التنزيل شغل [PackInstall] نفسه.
         */
        fun httpFetch(url: String, dest: File, size: Long, sha256: String): PackInstall.Fetch {
            if (!url.startsWith("https://")) return PackInstall.Fetch.Refused("الرابط مش https")
            if (size <= 0 || size > MAX_FILE_BYTES) return PackInstall.Fetch.Refused("حجم الملف مش مقبول: " + size)
            var conn: HttpURLConnection? = null
            return try {
                conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 20000
                    instanceFollowRedirects = true
                }
                val code = conn.responseCode
                if (code != 200) return PackInstall.Fetch.Failed("السيرفر رد " + code)
                dest.parentFile?.mkdirs()
                var total = 0L
                FileOutputStream(dest).use { out ->
                    val input = conn.inputStream
                    try {
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val r = input.read(buf)
                            if (r <= 0) break
                            total += r
                            if (total > MAX_FILE_BYTES) return PackInstall.Fetch.Failed("الملف أكبر من الحد")
                            out.write(buf, 0, r)
                        }
                    } finally {
                        try {
                            input.close()
                        } catch (e: Exception) {
                        }
                    }
                }
                if (total != size) PackInstall.Fetch.Failed("الحجم اللي وصل " + total + " مش " + size)
                else PackInstall.Fetch.Ok
            } catch (e: Exception) {
                PackInstall.Fetch.Failed("التنزيل فشل: " + e.javaClass.simpleName)
            } finally {
                try {
                    conn?.disconnect()
                } catch (e: Exception) {
                }
            }
        }
    }
}
