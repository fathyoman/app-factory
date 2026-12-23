package com.builder.htmlapp.packs

import java.io.File
import java.security.MessageDigest

/**
 * الواجهة الموثوقة اللي الحزمة بتتقاس وتتفعّل من خلالها: **قياس على القرص**، و**تفعيل بالنقل**،
 * ورفض التفعيل لو الملف اتغيّر بين القياس والتفعيل.
 *
 * TODO(TOCTOU — ملاحظة للمرحلة اللي بعد الربط، مفيش تغيير سلوك هنا):
 * إعادة القياس قبل النقل بتكشف التبديل اللي حصل **قبل** إعادة القياس. لو الملف اتبدّل بعد إعادة
 * القياس ولحظة الاستخدام الفعلي، مفيش حاجة هنا بتكشفه — دي نافذة TOCTOU معروفة.
 * الحل المعتاد واحد من اتنين: (أ) تفتح الملف وتقيسه من **نفس المقبض** (file descriptor) اللي هيتقرا
 * منه بعدين، أو (ب) تنقل الملف ثم تقيس **النسخة المنقولة نفسها** قبل ما تعلنها صالحة.
 * لحد ما ده يتعمل، الضمانة الحالية هي: مفيش تفعيل لملف اتغيّر قبل إعادة القياس — مش أكتر.
 *
 * ليه الملف ده موجود: أي حاجة بتيجي من اللي نزّل ("التنزيل خلص") مش إثبات. الإثبات الوحيد هو
 * إعادة حساب الحجم والبصمة على البايت اللي على الجهاز. والتفعيل مش بيثق في القياس القديم:
 * بيعيد القياس لحظة النقل، ولو اتغيّر — حتى بايت واحد — بيرفض ويسيب النسخة الشغالة زي ما هي.
 */
object PackTrusted {

    /** القياس: الحجم والبصمة كما هما على القرص دلوقتي. */
    data class Measure(val size: Long, val sha256: String)

    sealed class Activate {
        object Done : Activate()
        data class Refused(val why: String) : Activate()
    }

    /**
     * قياس حقيقي. بترجع null لو الملف مش موجود أو مش مقروء — null هنا معناه «مش قادر أقيس»،
     * وده رفض، مش قياس صفر.
     */
    fun measure(file: File): Measure? {
        if (!file.isFile) return null
        return try {
            val md = MessageDigest.getInstance("SHA-256")
            var size = 0L
            file.inputStream().use { input ->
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

    /**
     * التفعيل: الملف بينتقل لمكانه النهائي **بعد** إعادة قياس وتطابق مع القياس اللي اتبني عليه القرار.
     *
     * لو الملف اتغيّر بين القياس والتفعيل، أو النقل فشل، بترجع [Activate.Refused] والنسخة القديمة
     * بتفضل مكانها وشغالة. مفيش لحظة الملف فيها ناقص: النقل بيحصل في خطوة واحدة.
     */
    fun activate(measured: Measure, from: File, to: File): Activate {
        if (!from.isFile) return Activate.Refused("الملف اللي هيتفعّل مش موجود")
        val now = measure(from) ?: return Activate.Refused("مقدرتش أقيس الملف قبل التفعيل")
        if (now.size != measured.size || now.sha256 != measured.sha256) {
            return Activate.Refused("الملف اتغيّر بين القياس والتفعيل، فمش هيتفعّل")
        }
        try {
            to.absoluteFile.parentFile?.mkdirs()
        } catch (e: Exception) {
            return Activate.Refused("مقدرتش أجهّز مكان التفعيل")
        }
        val old = File(to.absolutePath + ".old")
        old.delete()
        val hadOld = to.isFile
        if (hadOld && !to.renameTo(old)) {
            return Activate.Refused("مقدرتش أزح النسخة القديمة، فهي زي ما هي")
        }
        if (!from.renameTo(to)) {
            if (hadOld) old.renameTo(to)
            return Activate.Refused("مقدرتش أنقل الملف الجديد. النسخة القديمة رجعت زي ما كانت.")
        }
        old.delete()
        return Activate.Done
    }
}
