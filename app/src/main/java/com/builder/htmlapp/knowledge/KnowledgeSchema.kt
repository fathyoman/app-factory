package com.builder.htmlapp.knowledge

/**
 * شكل قاعدة الكتب اللي الكود بيعتمد عليه (٢٤ ديسمبر).
 *
 * ليه الملف ده لوحده: عشان يبقى قابل للقياس في تست JVM من غير SQLite.
 * الجسر بيقرا الجداول والميتا من الملف، وبيسلّمهم هنا، والقرار هنا.
 *
 * الأسماء مش مخترعة: دي الجداول اللي `KnowledgeStore` بيستعلم منها فعلًا.
 * جداول البحث (FTS) واحدة لكل علم باسم `passages_fts_<slug>`، وبتتطابق مع `passages.id`
 * عن طريق rowid — فبنطلب جدول لكل علم، وعدد صفوف مطابق.
 */
object KnowledgeSchema {

    /** الجداول اللي بدونها البحث بيرجع فاضي بصمت. */
    val REQUIRED_TABLES = listOf("meta", "disciplines", "items", "item_text", "passages", "df")

    /** مفاتيح الميتا اللي الكود بيقراها. `schema` **مش** مطلوب. */
    val META_KEYS = listOf("items", "passages", "built_at", "norm_version", "chunk")

    fun missingTables(tables: Collection<String>): List<String> {
        val have = tables.map { it.lowercase() }.toSet()
        return REQUIRED_TABLES.filter { it !in have }
    }

    fun missingMeta(meta: Map<String, String>): List<String> =
        META_KEYS.filter { (meta[it] ?: "").isBlank() }

    /**
     * القرار النهائي. `null` معناها سليمة. غير كده سبب بالعربي يتقال للمستخدم
     * بدل «القاعدة مش منزّلة» وهي موجودة ومكسورة.
     */
    fun verdict(
        tables: Collection<String>,
        meta: Map<String, String>,
        slugsMissingFts: List<String>,
        ftsCountMismatch: List<String>
    ): String? {
        val missing = missingTables(tables)
        if (missing.isNotEmpty()) return "ناقصة جداول: " + missing.joinToString("، ")
        val metaMissing = missingMeta(meta)
        if (metaMissing.isNotEmpty()) return "ناقصة بيانات في meta: " + metaMissing.joinToString("، ")
        if (slugsMissingFts.isNotEmpty()) {
            return "ناقصة جداول بحث للأعلام: " + slugsMissingFts.take(5).joinToString("، ")
        }
        if (ftsCountMismatch.isNotEmpty()) {
            return "جدول البحث مش مطابق للم passages في: " + ftsCountMismatch.take(5).joinToString("، ")
        }
        return null
    }
}
