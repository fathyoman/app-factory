package com.builder.htmlapp.packs

/**
 * الحزمة كوحدة واحدة: تعريفها كله في [PackSpec]، ومفيش رقم منها في الكود.
 *
 * سبب وجود الملف: [com.builder.htmlapp.engine.ModelDownloader] بيعرف ينزّل ملف واحد ويتحقق من
 * حجمه وبصمته. اللي مكانش موجود هو **قول الحزمة دي إيه** قبل أي تنزيل: المصدر المسموح، وكل ملف
 * فيها بحجمه وبصمته، وأقل نسخة تطبيق تقبلها. من غير ده، أي رابط يتبعت بيتنزّل، وأي بصمة غلط
 * بتتحول لملف نص-نص على جهاز فتحي.
 *
 * الحزمة **متعددة الملفات**: كل ملف بيتقاس ويتحقق لوحده، والتفعيل بيحصل مرة واحدة بعد ما كلهم
 * يتحققوا. القاعدة: قايمة [known] **مابتتكتبش بالتخمين**. حزمة مالهاش روابط مثبّتة وبصمات
 * معروفة ما تدخلش القايمة؛ الحزمة اللي بصمتها مخترعة بتتثبت عادي وبتبوظ بعدين.
 */
data class PackFile(
    /** اسم الملف جوه الحزمة. حروف محدودة لأنه بيتحول لاسم ملف على الجهاز. */
    val name: String,
    /** رابط https كامل للملف ده. */
    val url: String,
    /** الحجم بالبايت. */
    val sizeBytes: Long,
    /** sha256 للبايت اللي المفروض توصل، ٦٤ حرف صغير. */
    val sha256: String,
)

data class PackSpec(
    /** معرّف ثابت، بيستخدم اسم مجلد على الجهاز، فحروفه محدودة. */
    val id: String,
    /** الاسم اللي بيتعرض لفتحي. */
    val titleAr: String,
    /** المضيف المسموح للتنزيل. أي رابط لمضيف تاني بيترفض قبل ما يفتح. */
    val host: String,
    /** ملفات الحزمة. ملف واحد على الأقل. */
    val files: List<PackFile>,
    /** أقل versionCode للتطبيق يقبل الحزمة. */
    val minNative: Int,
    /** نسخة الحزمة نفسها. بتزيد لما محتواها يتغير. */
    val version: Int,
)

object PackCatalog {

    /** أقصى عدد ملفات في حزمة واحدة. الحد مش شكلي: كل ملف خطوة تنزيل وفحص. */
    const val MAX_FILES = 32

    /**
     * الحزم المعروفة. فاضية لحد ما يبقى فيه حزمة لها روابط مثبّتة وبصمات مقيسة فعلًا؛
     * الاختبارات بتحقن قايمة من عندها، والكود مابيحتاجش تخمين.
     */
    val known: List<PackSpec> = emptyList()

    fun find(id: String, from: List<PackSpec> = known): PackSpec? = from.firstOrNull { it.id == id }

    /** اسم الملف آمن كاسم على الجهاز؟ مفيش / ولا .. ولا بداية نقطة. */
    private fun safeName(name: String): Boolean =
        Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$").matches(name) && !name.contains("..")

    /**
     * كل اللي لازم يبقى صح قبل أي تنزيل. بترجع السبب بالعربي، أو null لو التعريف سليم.
     * الفحص هنا مش شكلي: كل سطر بيقفل طريق ضرر حقيقي (مضيف تاني، بصمة مش كاملة، اسم فيه /، …).
     */
    fun problem(spec: PackSpec): String? {
        if (!Regex("^[a-z][a-z0-9_]{1,40}$").matches(spec.id)) {
            return "معرّف الحزمة لازم حروف إنجليزي صغيرة وأرقام و_ بس"
        }
        if (spec.titleAr.isBlank()) return "اسم الحزمة العربي فاضي"
        if (!Regex("^[a-z0-9.-]+$").matches(spec.host)) return "مضيف الحزمة مش صالح"
        if (spec.files.isEmpty()) return "الحزمة مفيهاش ولا ملف"
        if (spec.files.size > MAX_FILES) return "الحزمة فيها ملفات أكتر من الحد"
        val seen = HashSet<String>()
        for (f in spec.files) {
            if (!safeName(f.name)) return "اسم ملف مش صالح في الحزمة: " + f.name
            if (!seen.add(f.name)) return "اسم ملف مكرر في الحزمة: " + f.name
            if (!f.url.startsWith("https://" + spec.host + "/")) {
                return "رابط الملف «" + f.name + "» لازم يبدأ بـ https://" + spec.host + "/"
            }
            if (!Regex("^[0-9a-f]{64}$").matches(f.sha256)) {
                return "بصمة الملف «" + f.name + "» لازم sha256 كامل (٦٤ حرف صغير)"
            }
            if (f.sizeBytes <= 0L) return "حجم الملف «" + f.name + "» لازم يكون أكبر من صفر"
        }
        if (spec.minNative < 1) return "أقل نسخة تطبيق مش صالحة"
        if (spec.version < 1) return "نسخة الحزمة لازم تبدأ من ١"
        return null
    }

    /** نفس فحص [problem] على قايمة كاملة: بيرجع أول حزمة غلط وسببها. */
    fun firstProblem(from: List<PackSpec>): Pair<PackSpec, String>? {
        for (spec in from) {
            val why = problem(spec) ?: continue
            return spec to why
        }
        return null
    }
}
