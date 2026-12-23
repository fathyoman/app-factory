package com.builder.htmlapp.packs

/**
 * الحزمة كوحدة واحدة: تعريفها كله في [PackSpec]، ومفيش رقم منها في الكود.
 *
 * سبب وجود الملف: [com.builder.htmlapp.engine.ModelDownloader] بيعرف ينزّل ملف واحد ويتحقق من
 * حجمه وبصمته. اللي مكانش موجود هو **قول الحزمة دي إيه** قبل أي تنزيل: المصدر المسموح، الحجم،
 * البصمة، وأقل نسخة تطبيق تقبلها. من غير ده، أي رابط يتبعت بيتنزّل، وأي بصمة غلط بتتحول لملف
 * نص-نص على جهاز فتحي.
 *
 * القاعدة: قايمة [known] **مابتتكتبش بالتخمين**. حزمة مالهاش رابط مثبّت وبصمة معروفة ما تدخلش
 * القايمة؛ الحزمة اللي بصمتها مخترعة بتتثبت عادي وبتبوظ بعدين، والوقت ده مش وقت اكتشافها.
 */
data class PackSpec(
    /** معرّف ثابت، بيستخدم اسم ملف على الجهاز، فحروفه محدودة. */
    val id: String,
    /** الاسم اللي بيتعرض لفتحي. */
    val titleAr: String,
    /** المضيف المسموح للتنزيل. أي رابط لمضيف تاني بيترفض قبل ما يفتح. */
    val host: String,
    /** رابط https كامل. */
    val url: String,
    /** الحجم بالبايت. */
    val sizeBytes: Long,
    /** sha256 للبايت اللي المفروض توصل، ٦٤ حرف صغير. */
    val sha256: String,
    /** أقل versionCode للتطبيق يقبل الحزمة. */
    val minNative: Int,
    /** نسخة الحزمة نفسها. بتزيد لما محتواها يتغير. */
    val version: Int,
)

object PackCatalog {

    /**
     * الحزم المعروفة. فاضية لحد ما يبقى فيه حزمة لها رابط مثبّت وبصمة مقيسة فعلًا؛
     * الاختبارات بتحقن قايمة من عندها، والكود مابيحتاجش تخمين.
     */
    val known: List<PackSpec> = emptyList()

    fun find(id: String, from: List<PackSpec> = known): PackSpec? = from.firstOrNull { it.id == id }

    /**
     * كل اللي لازم يبقى صح قبل أي تنزيل. بترجع السبب بالعربي، أو null لو التعريف سليم.
     * الفحص هنا مش شكلي: كل سطر بيقفل طريق ضرر حقيقي (مضيف تاني، بصمة مش كاملة، حجم صفر، …).
     */
    fun problem(spec: PackSpec): String? {
        if (!Regex("^[a-z][a-z0-9_]{1,40}$").matches(spec.id)) {
            return "معرّف الحزمة لازم حروف إنجليزي صغيرة وأرقام و_ بس"
        }
        if (spec.titleAr.isBlank()) return "اسم الحزمة العربي فاضي"
        if (!Regex("^[a-z0-9.-]+$").matches(spec.host)) return "مضيف الحزمة مش صالح"
        if (!spec.url.startsWith("https://" + spec.host + "/")) {
            return "رابط الحزمة لازم يبدأ بـ https://" + spec.host + "/"
        }
        if (!Regex("^[0-9a-f]{64}$").matches(spec.sha256)) return "بصمة الحزمة لازم sha256 كامل (٦٤ حرف صغير)"
        if (spec.sizeBytes <= 0L) return "حجم الحزمة لازم يكون أكبر من صفر"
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
