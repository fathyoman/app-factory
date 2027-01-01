package com.builder.htmlapp.pkg

/**
 * بيان الحزمة الموحّد: كل حزمة في نوفا ليها بيان واحد بنفس الشكل، مهما كان نوعها.
 *
 * ليه الملف ده موجود: النهاردة كل آلية بتحمل تعريفها بصيغتها — حزمة الويب في `ota/ota.json`،
 * والحزم في `packs/PackCatalog`، والكتب في `sufi/SufiManifest`، والثيمات جوّه `NovaThemes.java`.
 * يعني مفيش مكان واحد يقول «الحزمة دي إيه، ومين مسموح لها، وبتعتمد على إيه». البيان ده هو
 * المكان الواحد، والصيغة نص بسيط (`key value`) زي `SufiManifest` بالظبط: المولّد يكتبها
 * بـprintf، والإنسان يقراها، والفرق بين نسختين يبان في `git diff`.
 *
 * القواعد اللي الملف بيفرضها مش شكلية: كل سطر بيقفل طريق ضرر حقيقي — معرّف غلط بيبقى اسم
 * مجلد على الجهاز، ونوع مش معروف بيبقى حزمة بتتثبت ومحدش بيعرف يقراها، وصلاحية برّه القايمة
 * بتبقى حزمة بتطلب حاجة التطبيق ما بيدّعيهاش.
 *
 * اللي الملف ما بيعملهوش: ما بيتحققش من التوقيع ([PkgSign] بيعمل ده)، وما بيقررش توافق
 * ([PkgCompat] بيقرر). هنا الشكل والقواعد بس.
 */
data class PkgFile(
    /** اسم الملف جوه الحزمة. بيبقى اسم ملف على الجهاز، فحروفه محدودة. */
    val name: String,
    /** الحجم بالبايت. */
    val bytes: Long,
    /** sha256 كامل (٦٤ حرف صغير). */
    val sha256: String,
)

data class PkgDep(
    /** معرّف الحزمة اللي بنعتمد عليها. */
    val id: String,
    /** أقل نسخة مقبولة منها. */
    val minVersion: Int,
)

data class PkgManifest(
    val format: Int,
    /** معرّف ثابت على شكل `<type>.<name>`، زي `design.orbit`. */
    val id: String,
    /** نوع الحزمة: design · skills · models · settings · content · core. */
    val type: String,
    /** نسخة الحزمة نفسها. بتزيد لما محتواها يتغير. */
    val version: Int,
    /** أقل versionCode للتطبيق يقبل الحزمة. */
    val minPlatform: Int,
    /** الصلاحيات اللي الحزمة بتطلبها. لازم تكون من اللي التطبيق بيعلنه. */
    val permissions: List<String>,
    val deps: List<PkgDep>,
    val files: List<PkgFile>,
    /** التوقيع (base64) على جسم البيان. */
    val signature: String,
)

object PkgManifests {

    /** النسخة اللي الكود ده بيفهمها. بيان بنسخة تانية بيترفض بدل ما يتقري بالغلط. */
    const val FORMAT = 1

    /** الأنواع المسموحة. نوع جديد بياخد سطر هنا واختبار معاه، مش بيتقري كأنه نص حر. */
    val TYPES = listOf("design", "skills", "models", "settings", "content", "core")

    /** أقصى عدد ملفات في حزمة واحدة. الحد مش شكلي: كل ملف خطوة تنزيل وفحص. */
    const val MAX_FILES = 64

    /** أقصى عدد حزم يعتمد عليها بيان واحد. */
    const val MAX_DEPS = 16

    sealed class Parsed {
        /** البيان، وجسمه بالبايت اللي التوقيع بيتحسب عليه. */
        data class Ok(val manifest: PkgManifest, val body: String) : Parsed()
        data class Rejected(val why: String) : Parsed()
    }

    private val ID_RE = Regex("^[a-z][a-z0-9_-]{1,40}\\.[a-z][a-z0-9_-]{1,40}$")
    private val NAME_RE = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$")
    private val SHA_RE = Regex("^[0-9a-f]{64}$")
    private val PERM_RE = Regex("^[A-Za-z][A-Za-z0-9_.]{2,80}$")

    /**
     * بيقرا بيان. `null` أو فاضي مش استثناء: بيرجع سبب عربي واضح، لأن اللي بيقرا البيان
     * لازم يقول «مرفوض وليه» بدل ما يقع أو يقبل حزمة مش مفهومة.
     */
    fun parse(text: String?): Parsed {
        if (text.isNullOrBlank()) return Parsed.Rejected("البيان فاضي")
        val lines = text.split("\n")
        var signatureLineAt = -1
        for (i in lines.indices) {
            if (lines[i].trimStart().startsWith("signature ")) {
                if (signatureLineAt >= 0) return Parsed.Rejected("البيان فيه أكتر من سطر توقيع")
                signatureLineAt = i
            }
        }
        if (signatureLineAt < 0) return Parsed.Rejected("البيان مالوش توقيع")
        /* الجسم = كل اللي قبل سطر التوقيع بالحرف. التوقيع بيتحسب على البايتات دي زي ما هي. */
        val body = lines.subList(0, signatureLineAt).joinToString("\n") + "\n"
        val signature = lines[signatureLineAt].trim().removePrefix("signature ").trim()
        if (signature.isEmpty()) return Parsed.Rejected("سطر التوقيع فاضي")

        var format = 0
        var id = ""
        var type = ""
        var version = 0
        var minPlatform = 0
        val permissions = ArrayList<String>()
        val deps = ArrayList<PkgDep>()
        val files = ArrayList<PkgFile>()

        for (raw in lines.subList(0, signatureLineAt)) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val parts = line.split(Regex("\\s+"))
            when (parts[0]) {
                "format" -> {
                    if (parts.size != 2) return Parsed.Rejected("سطر format غلط")
                    format = parts[1].toIntOrNull() ?: return Parsed.Rejected("format مش رقم")
                }
                "id" -> {
                    if (parts.size != 2) return Parsed.Rejected("سطر id غلط")
                    id = parts[1]
                }
                "type" -> {
                    if (parts.size != 2) return Parsed.Rejected("سطر type غلط")
                    type = parts[1]
                }
                "version" -> {
                    if (parts.size != 2) return Parsed.Rejected("سطر version غلط")
                    version = parts[1].toIntOrNull() ?: return Parsed.Rejected("version مش رقم")
                }
                "min_platform" -> {
                    if (parts.size != 2) return Parsed.Rejected("سطر min_platform غلط")
                    minPlatform = parts[1].toIntOrNull() ?: return Parsed.Rejected("min_platform مش رقم")
                }
                "permission" -> {
                    if (parts.size != 2) return Parsed.Rejected("سطر permission غلط")
                    if (!PERM_RE.matches(parts[1])) return Parsed.Rejected("اسم صلاحية مش صالح: " + parts[1])
                    if (!permissions.contains(parts[1])) permissions.add(parts[1])
                }
                "dep" -> {
                    if (parts.size != 3) return Parsed.Rejected("سطر dep غلط")
                    val v = parts[2].toIntOrNull() ?: return Parsed.Rejected("نسخة الاعتماد مش رقم: " + parts[1])
                    if (!ID_RE.matches(parts[1])) return Parsed.Rejected("معرّف اعتماد مش صالح: " + parts[1])
                    if (deps.any { it.id == parts[1] }) return Parsed.Rejected("اعتماد مكرر: " + parts[1])
                    deps.add(PkgDep(parts[1], v))
                }
                "file" -> {
                    if (parts.size != 4) return Parsed.Rejected("سطر file غلط")
                    val bytes = parts[2].toLongOrNull() ?: return Parsed.Rejected("حجم مش رقم: " + parts[1])
                    if (!NAME_RE.matches(parts[1]) || parts[1].contains("..")) {
                        return Parsed.Rejected("اسم ملف مش صالح: " + parts[1])
                    }
                    if (!SHA_RE.matches(parts[3])) return Parsed.Rejected("بصمة مش كاملة للملف: " + parts[1])
                    if (bytes <= 0L) return Parsed.Rejected("حجم مش صالح للملف: " + parts[1])
                    if (files.any { it.name == parts[1] }) return Parsed.Rejected("اسم ملف مكرر: " + parts[1])
                    files.add(PkgFile(parts[1], bytes, parts[3]))
                }
                else -> return Parsed.Rejected("سطر مش معروف في البيان: " + parts[0])
            }
        }

        if (format != FORMAT) {
            return Parsed.Rejected(if (format == 0) "البيان مالوش format" else "نسخة بيان مش مفهومة: " + format)
        }
        if (!ID_RE.matches(id)) return Parsed.Rejected("معرّف الحزمة لازم يكون <type>.<name> بحروف إنجليزي صغيرة")
        if (!TYPES.contains(type)) return Parsed.Rejected("نوع حزمة مش معروف: " + (if (type.isEmpty()) "(فاضي)" else type))
        if (id.substringBefore('.') != type) return Parsed.Rejected("المعرّف " + id + " مش مطابق للنوع " + type)
        if (version < 1) return Parsed.Rejected("نسخة الحزمة لازم تبدأ من ١")
        if (minPlatform < 1) return Parsed.Rejected("أقل نسخة تطبيق مش صالحة")
        if (files.isEmpty()) return Parsed.Rejected("الحزمة مفيهاش ولا ملف")
        if (files.size > MAX_FILES) return Parsed.Rejected("الحزمة فيها ملفات أكتر من " + MAX_FILES)
        if (deps.size > MAX_DEPS) return Parsed.Rejected("اعتمادات أكتر من " + MAX_DEPS)
        if (deps.any { it.id == id }) return Parsed.Rejected("الحزمة بتعتمد على نفسها")

        return Parsed.Ok(
            PkgManifest(format, id, type, version, minPlatform, permissions, deps, files, signature),
            body,
        )
    }

    /** نفس البيان مكتوب بالصيغة القياسية، من غير سطر التوقيع — ده اللي بيتوقّع. */
    fun bodyOf(m: PkgManifest): String = buildString {
        appendLine("format " + m.format)
        appendLine("id " + m.id)
        appendLine("type " + m.type)
        appendLine("version " + m.version)
        appendLine("min_platform " + m.minPlatform)
        for (p in m.permissions) appendLine("permission " + p)
        for (d in m.deps) appendLine("dep " + d.id + " " + d.minVersion)
        for (f in m.files) appendLine("file " + f.name + " " + f.bytes + " " + f.sha256)
    }
}
