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
    /**
     * القرار (٢٦ ديسمبر). الرفض القاسي لتلات حالات بس:
     *   ملف مش SQLite · ناقص جداول أساسية · ناقص مفاتيح meta.
     *
     * فحص FTS **مش** بوابة. السبب: جهاز فتحي مش عنده FTS5 أصلًا (نفس الحالة الموثّقة في
     * BrainWalk.kt:214 و NawahSufiIndex.kt:110)، فقاعدة سليمة تمامًا كانت بتترفض هناك وخلاص —
     * ٨٨ جزء نزلوا والملف اتمسح. الفهرس هو الوسيلة، مش الدليل على إن المحتوى صح. الدليل على
     * المحتوى هو بصمة الأرشيف مطابقة للمانيفست المشحون، ودي بتتحقق في KnowledgeDownloader.
     *
     * اللي فاضل من فحص FTS بيتسجل في [diagnosis] وبس.
     */
    fun verdict(
        tables: Collection<String>,
        meta: Map<String, String>,
        slugsMissingFts: List<String> = emptyList(),
        ftsCountMismatch: List<String> = emptyList()
    ): String? {
        val missing = missingTables(tables)
        if (missing.isNotEmpty()) return "ناقصة جداول: " + missing.joinToString("، ")
        val metaMissing = missingMeta(meta)
        if (metaMissing.isNotEmpty()) return "ناقصة بيانات في meta: " + metaMissing.joinToString("، ")
        return null
    }

    /**
     * تشخيص الفهرس — بيتسجل ويظهر في الحالة، ومش بيمنع التركيب.
     * فاضي معناها الفهرس سليم ومطابق. غير كده بيتقال للمستخدم بكلامه.
     */
    fun diagnosis(
        slugsMissingFts: List<String>,
        ftsCountMismatch: List<String>,
        ftsProbeOk: Boolean,
        probeWhy: String = ""
    ): String {
        val bits = ArrayList<String>()
        /* السبب الحقيقي (٢٦ ديسمبر): الفهرس محتاج FTS5، وSQLite اللي جوه أندرويد مبني من غيره
           (platform_external_sqlite/Android.bp: FTS3/FTS4 موجودين، FTS5 لأ). فالمستخدم لازم
           يقرا ده، مش «الفهرس مش مطابق». */
        if (!ftsProbeOk) {
            bits.add(
                "الفهرس محتاج FTS5 وSQLite اللي في أندرويد مش مبني بيه" +
                    (if (probeWhy.isNotBlank()) " (" + probeWhy + ")" else "")
            )
        }
        if (slugsMissingFts.isNotEmpty()) bits.add("مفيش جدول بحث لـ: " + slugsMissingFts.take(5).joinToString("، "))
        if (ftsCountMismatch.isNotEmpty()) bits.add("جدول البحث مش مطابق في: " + ftsCountMismatch.take(5).joinToString("، "))
        if (bits.isEmpty()) return ""
        return bits.joinToString(" · ") + " — البحث هيمشي بالمسح"
    }
}
