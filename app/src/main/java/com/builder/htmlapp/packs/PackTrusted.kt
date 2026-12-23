package com.builder.htmlapp.packs

import java.io.File
import java.security.MessageDigest

/**
 * الواجهة الموثوقة اللي الحزمة بتتقاس وتتفعّل من خلالها: **قياس على القرص**، و**تفعيل بالنقل**،
 * ورفض التفعيل لو الأثر اللي هيتفعّل مش هو اللي اتقاس.
 *
 * ليه الملف ده موجود: أي حاجة بتيجي من اللي نزّل ("التنزيل خلص") مش إثبات. الإثبات الوحيد هو
 * إعادة حساب الحجم والبصمة على البايت اللي على الجهاز.
 *
 * **إغلاق نافذة آخر-قياس/نقل (TOCTOU):** التفعيل مابيعيدش فتح مسار المصدر بعد القياس. الترتيب:
 *   ١. [stage] بينسخ المصدر لملف تجهيز معزول جوه مجلد الهدف، **ويقيس ملف التجهيز ده** ويقارنه
 *      بالقياس المطلوب.
 *   ٢. [commit] بينقل ملف التجهيز (نفس الأثر اللي اتقاس) نقلة ذرية لاسمه النهائي، وبعد النقل
 *      **بيقيس النسخة المنقولة نفسها** قبل ما يعلنها صالحة. أي اختلاف = الملف الجديد بيتشال
 *      والنسخة القديمة بترجع.
 * يعني لو حد بدّل الملف بين آخر قياس والنقل، النقل نفسه بيفشل — مش بس البديل ما بيشتغلش.
 * اللي مابيتغطاش هنا: تبديل مسار **المصدر** بعد القياس مابيأثرش على اللي اتنقل (المنقول هو نسخة
 * التجهيز)؛ وده مش إثبات للشرط، وده مذكور عشان ما يتخلطش بالحالة اللي بتفشل.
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
     * التجهيز: نسخة معزولة من الأثر، بتتقاس هي نفسها. بعد كده مفيش أي إعادة فتح للمصدر.
     * التجهيز بيحصل في نفس مجلد الهدف، فالنقل بعده بيبقى نقلة في نفس القسم (ذرّية).
     */
    fun stage(measured: Measure, from: File, to: File): Prepared {
        if (!from.isFile) return Prepared.Refused("الملف اللي هيتفعّل مش موجود")
        try {
            to.absoluteFile.parentFile?.mkdirs()
        } catch (e: Exception) {
            return Prepared.Refused("مقدرتش أجهّز مكان التفعيل")
        }
        val staging = File(to.absolutePath + ".staging")
        return try {
            staging.delete()
            from.inputStream().use { input ->
                staging.outputStream().use { out -> input.copyTo(out, 1 shl 16) }
            }
            val got = measure(staging) ?: return Prepared.Refused("مقدرتش أقيس نسخة التجهيز")
            if (got.size != measured.size || got.sha256 != measured.sha256) {
                staging.delete()
                return Prepared.Refused("الأثر اللي هيتفعّل مش هو اللي اتقاس")
            }
            Prepared.Ready(Stage(staging, to, got))
        } catch (e: Exception) {
            staging.delete()
            Prepared.Refused("التجهيز فشل: " + (e.message ?: e.javaClass.simpleName))
        }
    }

    /**
     * التفعيل: نقل ذرّي لملف التجهيز، وبعد النقل قياس **النسخة المنقولة** قبل الإعلان.
     * أي فشل بيرجّع النسخة القديمة زي ما كانت.
     */
    fun commit(stage: Stage): Activate {
        val staging = stage.staging
        val to = stage.target
        if (!staging.isFile) return Activate.Refused("نسخة التجهيز مش موجودة")
        val old = File(to.absolutePath + ".old")
        old.delete()
        val hadOld = to.isFile
        if (hadOld && !to.renameTo(old)) {
            return Activate.Refused("مقدرتش أزح النسخة القديمة، فهي زي ما هي")
        }
        if (!staging.renameTo(to)) {
            if (hadOld) old.renameTo(to)
            return Activate.Refused("مقدرتش أنقل الملف الجديد. النسخة القديمة رجعت زي ما كانت.")
        }
        val moved = measure(to)
        if (moved == null || moved.size != stage.measured.size || moved.sha256 != stage.measured.sha256) {
            to.delete()
            if (hadOld) old.renameTo(to)
            return Activate.Refused("الملف اتغيّر بين القياس والنقل، فاتشال ورجعت النسخة القديمة")
        }
        old.delete()
        return Activate.Done
    }

    /** التفعيل كامل: تجهيز ثم نقل. أي رفض في أي مرحلة = مفيش تفعيل. */
    fun activate(measured: Measure, from: File, to: File): Activate {
        return when (val p = stage(measured, from, to)) {
            is Prepared.Refused -> Activate.Refused(p.why)
            is Prepared.Ready -> commit(p.stage)
        }
    }
}
