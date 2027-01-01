package com.builder.htmlapp.pkg

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * مدير الحزم: القرار والسجل. التنزيل والتثبيت على القرص بيحصلوا في [com.builder.htmlapp.packs.PackInstall]
 * — الملف ده ما بيعيدش كتابتهم، بيديرهم.
 *
 * الترتيب ملزم ومقصود: **بيان → توقيع → توافق → موافقة → تثبيت**. أي خطوة تفشل بتوقف اللي
 * بعدها، ومفيش بايت بيتنزّل قبل ما الأربعة يعدّوا. الرفض بيتكتب في سجل التغييرات زي النجاح
 * بالظبط، عشان «ليه الحزمة دي ما اشتغلتش» يبقى له جواب على الجهاز مش في دماغ حد.
 *
 * ليه واجهات ([Installer] · [ChangeLog]) مش تنفيذ مباشر: عشان القرار والترتيب يتقاسوا على
 * الكمبيوتر بذاكرة بس، من غير قرص ولا نت ولا أندرويد. التنفيذ الحقيقي في
 * [com.builder.htmlapp.pkg.PackInstallAdapter].
 */
object PkgManager {

    /**
     * سقف عدد ملفات الحزمة في مسار التثبيت. ده سقف [com.builder.htmlapp.packs.PackCatalog]
     * نفسه؛ لو البيان فيه أكتر، الحزمة بتترفض قبل أي تنزيل بدل ما تفشل في النص.
     */
    const val MAX_INSTALL_FILES = 32

    /** اسم مجلد الحزمة على الجهاز. المعرّف فيه نقط، والمجلد لأ. */
    fun dirName(id: String): String = id.replace('.', '_').replace('-', '_')

    sealed class Step {
        object Ok : Step()
        data class Refused(val why: String) : Step()
        data class Failed(val why: String) : Step()
    }

    /** اللي بينفّذ فعلًا: تثبيت · إزالة · تراجع. */
    interface Installer {
        fun install(manifest: PkgManifest, confirmed: Boolean): Step
        fun remove(id: String): Step
        /** بيرجع للنسخة السابقة، أو يرفض لو مفيش نسخة قبلها. */
        fun rollback(id: String): Step
    }

    /** سجل التغييرات: سطر لكل محاولة، نجحت أو اترفضت. */
    interface ChangeLog {
        fun append(line: String)
    }

    /**
     * تثبيت حزمة من نص بيانها.
     *
     * @param confirmed دوسة فا. من غيرها مفيش تثبيت، حتى لو كل حاجة سليمة.
     * @param publicKeyB64 المفتاح العام المثبّت (فاضي = مفيش حزمة موقّعة بتتقبل).
     */
    fun install(
        manifestText: String?,
        ctx: PkgCompat.Context,
        publicKeyB64: String,
        confirmed: Boolean,
        installer: Installer,
        log: ChangeLog,
        now: Long = System.currentTimeMillis(),
    ): Step {
        val parsed = PkgManifests.parse(manifestText)
        if (parsed is PkgManifests.Parsed.Rejected) {
            return record(log, now, "install", "?", 0, Step.Refused("البيان: " + parsed.why))
        }
        val m = (parsed as PkgManifests.Parsed.Ok).manifest
        val signature = PkgSign.verify(parsed.body.toByteArray(Charsets.UTF_8), m.signature, publicKeyB64)
        val decision = PkgCompat.check(m, signature, ctx)
        if (decision is PkgCompat.Decision.Refused) {
            return record(log, now, "install", m.id, m.version, Step.Refused(decision.reasons.joinToString(" · ")))
        }
        if (!confirmed) {
            return record(log, now, "install", m.id, m.version, Step.Refused("مفيش موافقة من فا على التثبيت"))
        }
        if (m.files.size > MAX_INSTALL_FILES) {
            return record(
                log, now, "install", m.id, m.version,
                Step.Refused("الحزمة فيها " + m.files.size + " ملف، والحد " + MAX_INSTALL_FILES),
            )
        }
        val step = try {
            installer.install(m, true)
        } catch (e: Exception) {
            Step.Failed("التثبيت وقع: " + e.javaClass.simpleName)
        }
        return record(log, now, "install", m.id, m.version, step)
    }

    fun remove(id: String, installer: Installer, log: ChangeLog, now: Long = System.currentTimeMillis()): Step {
        if (!id.contains('.') || id.length < 4) {
            return record(log, now, "remove", id, 0, Step.Refused("معرّف حزمة مش صالح"))
        }
        val step = try {
            installer.remove(id)
        } catch (e: Exception) {
            Step.Failed("الإزالة وقعت: " + e.javaClass.simpleName)
        }
        return record(log, now, "remove", id, 0, step)
    }

    fun rollback(id: String, installer: Installer, log: ChangeLog, now: Long = System.currentTimeMillis()): Step {
        if (!id.contains('.') || id.length < 4) {
            return record(log, now, "rollback", id, 0, Step.Refused("معرّف حزمة مش صالح"))
        }
        val step = try {
            installer.rollback(id)
        } catch (e: Exception) {
            Step.Failed("التراجع وقع: " + e.javaClass.simpleName)
        }
        return record(log, now, "rollback", id, 0, step)
    }

    /** سطر السجل: وقت · فعل · معرّف · نسخة · نتيجة. سطر واحد، بيتقرا بالعين وبالـgrep. */
    fun line(now: Long, action: String, id: String, version: Int, step: Step): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        val stamp = fmt.format(Date(now))
        val v = if (version > 0) " v" + version else ""
        val outcome = when (step) {
            is Step.Ok -> "ok"
            is Step.Refused -> "rejected: " + step.why
            is Step.Failed -> "failed: " + step.why
        }
        return stamp + " " + action + " " + id + v + " " + outcome
    }

    private fun record(log: ChangeLog, now: Long, action: String, id: String, version: Int, step: Step): Step {
        try {
            log.append(line(now, action, id, version, step))
        } catch (e: Exception) {
            /* السجل مش سبب يفشّل تثبيت نجح؛ الفشل في الكتابة بيبان في اللي بيتكلم مش هنا. */
        }
        return step
    }
}
