package com.builder.htmlapp.packs

import java.io.File
import java.security.MessageDigest

/**
 * الواجهة الموثوقة اللي الحزمة بتتقاس وتتفعّل من خلالها: **قياس على القرص**، و**نقلة ذرّية واحدة**
 * لمسار التشغيل بعد التحقق.
 *
 * ليه الملف ده موجود: أي حاجة بتيجي من اللي نزّل ("التنزيل خلص") مش إثبات. الإثبات الوحيد هو
 * إعادة حساب الحجم والبصمة على البايت اللي على الجهاز.
 *
 * الترتيب اللي بيقفل نافذة آخر-قياس/نقل:
 *   ١. [stage] بينسخ المصدر لمجلد تجهيز **معزول عن مسار التشغيل** (مجلد `.staging` جنب مجلد الحزم،
 *      على نفس الـfilesystem عشان النقل يفضل ذرّي)، **ويقيس ملف التجهيز هناك**. مش مطابق = رفض،
 *      ومسار التشغيل **ما اتفتحش ولا اتلمس**.
 *   ٢. [commit] بيعيد قياس ملف التجهيز (اللي هيتنقل بالظبط)، ولو اتغيّر بيرفض برضه من غير أي لمس
 *      لمسار التشغيل. لو مطابق: **نقلة ذرّية واحدة** لمسار التشغيل، وهي آخر خطوة.
 * مفيش «انقل ثم اقيس ثم ارجّع»: مسار التشغيل مابيتفتحش للكتابة أبدًا — بيتستبدل بـrename ذرّي.
 *
 * الحد المعروف: النافذة بين إعادة القياس في [commit] ولحظة `rename` بتفضل موجودة في أي حل بيعتمد
 * على المسار (Java/Android مابتضمنش rename من مقبض مفتوح). اللي بيضيّقها إن مجلد التجهيز خاص
 * بالتطبيق، والنقل نفسه بيحصل في السطر اللي بعده.
 *
 * كل عمليات القرص بتعدّي من [Io]، فالتست بيقدر يعدّها ويثبت إن مسار التشغيل ما اتلمسش في الرفض.
 */
object PackTrusted {

    /** القياس: الحجم والبصمة كما هما على القرص دلوقتي. */
    data class Measure(val size: Long, val sha256: String)

    /** الأثر اللي اتقاس وجهز للتفعيل: ملف التجهيز وهدفه والقياس اللي اتبني عليه القرار. */
    data class Stage(val staging: File, val target: File, val measured: Measure)

    sealed class Activate {
        object Done : Activate()
        data class Refused(val why: String) : Activate()
    }

    sealed class Prepared {
        data class Ready(val stage: Stage) : Prepared()
        data class Refused(val why: String) : Prepared()
    }

    /** كل عمليات القرص في مكان واحد. الاختبار بيغلفها ويعدّ النداءات على مسار التشغيل. */
    interface Io {
        fun isFile(f: File): Boolean
        fun isDir(f: File): Boolean
        fun list(f: File): Array<File>
        fun measure(f: File): Measure?
        fun copy(from: File, to: File)
        fun rename(from: File, to: File): Boolean
        fun delete(f: File): Boolean
        fun mkdirs(d: File): Boolean
        fun writeText(f: File, text: String)
        fun readText(f: File): String?
    }

    object RealIo : Io {
        override fun isFile(f: File): Boolean = f.isFile

        override fun measure(f: File): Measure? {
            if (!f.isFile) return null
            return try {
                val md = MessageDigest.getInstance("SHA-256")
                var size = 0L
                f.inputStream().use { input ->
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        md.update(buf, 0, n)
                        size += n
                    }
                }
                Measure(size, md.digest().joinToString("") { b -> String.format("%02x", b) })
            } catch (e: Exception) {
                null
            }
        }

        override fun copy(from: File, to: File) {
            from.inputStream().use { input -> to.outputStream().use { out -> input.copyTo(out, 1 shl 16) } }
        }

        override fun rename(from: File, to: File): Boolean = from.renameTo(to)
        override fun delete(f: File): Boolean = f.delete()
        override fun mkdirs(d: File): Boolean = d.mkdirs()
        override fun isDir(f: File): Boolean = f.isDirectory
        override fun list(f: File): Array<File> = f.listFiles() ?: emptyArray()
        override fun writeText(f: File, text: String) { f.writeText(text) }
        override fun readText(f: File): String? = try { if (f.isFile) f.readText() else null } catch (e: Exception) { null }
    }

    /** قياس حقيقي على القرص. */
    fun measure(file: File): Measure? = RealIo.measure(file)

    /** مجلد التجهيز: منفصل عن مسار التشغيل، وجوه نفس مجلد الحزم (نفس الـfilesystem). */
    fun stagingDir(to: File): File {
        val parent = to.absoluteFile.parentFile
        val base = parent?.parentFile ?: parent ?: File(".")
        /* اسم المجلد الأب جزء من المسار: مجلدات حزم مختلفة ما بيتصادموش في نفس مكان التجهيز. */
        return File(File(base, ".staging"), parent?.name ?: "root")
    }

    /**
     * التجهيز: نسخة معزولة من الأثر، بتتقاس هي نفسها في مجلد التجهيز.
     * مش مطابق = رفض، ومسار التشغيل ما اتفتحش خالص.
     */
    fun stage(measured: Measure, from: File, to: File, io: Io = RealIo): Prepared {
        if (!io.isFile(from)) return Prepared.Refused("الملف اللي هيتفعّل مش موجود")
        val dir = stagingDir(to)
        val staging = File(dir, to.name)
        return try {
            io.mkdirs(dir)
            io.delete(staging)
            io.copy(from, staging)
            val got = io.measure(staging) ?: return Prepared.Refused("مقدرتش أقيس نسخة التجهيز")
            if (got.size != measured.size || got.sha256 != measured.sha256) {
                io.delete(staging)
                return Prepared.Refused("الأثر اللي هيتفعّل مش هو اللي اتقاس")
            }
            Prepared.Ready(Stage(staging, to, got))
        } catch (e: Exception) {
            io.delete(staging)
            Prepared.Refused("التجهيز فشل: " + (e.message ?: e.javaClass.simpleName))
        }
    }

    /**
     * التفعيل: إعادة قياس ملف التجهيز، وبعدها نقلة ذرّية واحدة لمسار التشغيل.
     * أي رفض بيحصل **قبل** النقل، ومسار التشغيل ما بيتلمسش في الرفض.
     */
    fun commit(stage: Stage, io: Io = RealIo): Activate {
        val staging = stage.staging
        val to = stage.target
        if (!io.isFile(staging)) return Activate.Refused("نسخة التجهيز مش موجودة")
        val now = io.measure(staging) ?: return Activate.Refused("مقدرتش أقيس نسخة التجهيز قبل النقل")
        if (now.size != stage.measured.size || now.sha256 != stage.measured.sha256) {
            io.delete(staging)
            return Activate.Refused("الملف اتغيّر بعد القياس، فمفيش نقل. مسار التشغيل ما اتلمسش.")
        }
        to.absoluteFile.parentFile?.let { io.mkdirs(it) }
        /* نقلة واحدة: rename بيستبدل الهدف ذرّيًا على Linux/Android. مفيش نقل مؤقت للهدف ولا رجوع. */
        if (!io.rename(staging, to)) {
            return Activate.Refused("النقل الذرّي فشل. مسار التشغيل زي ما هو، والملف الجديد في التجهيز.")
        }
        return Activate.Done
    }

    /** التفعيل كامل: تجهيز ثم نقلة ذرّية. أي رفض في أي مرحلة = مفيش تفعيل. */
    fun activate(measured: Measure, from: File, to: File, io: Io = RealIo): Activate {
        return when (val p = stage(measured, from, to, io)) {
            is Prepared.Refused -> Activate.Refused(p.why)
            is Prepared.Ready -> commit(p.stage, io)
        }
    }
}
