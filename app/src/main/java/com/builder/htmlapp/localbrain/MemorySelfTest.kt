package com.builder.htmlapp.localbrain

/**
 * A fixed Egyptian-dialect check the phone can run on itself.
 *
 * Eight questions against eight stored memories, the same shape that chose the model. The numbers
 * this returns are the only honest way to say "the memory layer works": top-1 is how often the
 * first hit is the right one, recall@3 is how often the right one is among the three handed to
 * the model. Measured on the desktop with e5-small plus the lexical term: top-1 6/8, recall@3 7/8.
 * If a phone reports less than that, the tokenizer or the runtime is not doing its job and the
 * number says so instead of the feature looking fine.
 */
object MemorySelfTest {

    val memories: List<String> = listOf(
        "فتحي بيشتغل على تطبيق Nova على أندرويد ومحتاج يخلص البناء الكبير",
        "جعان وعايز آكل كشري النهاردة",
        "بيتمرن في الجيم كل يوم الصبح",
        "عنده مقابلة شغل الأسبوع الجاي ومحتاج يحضر",
        "بيحب يسمع مزيكا في العربية وهو سايق",
        "مش عارف ينام كويس الفترة دي",
        "بيدور على شقة قريبة من الشغل في طنطا",
        "متضايق من كتر الرسايل على الواتساب"
    )

    /** question to the index of the memory that should come back. */
    val cases: List<Pair<String, Int>> = listOf(
        "زهقان من الشغل" to 0,
        "عايز آكل حاجة حلوة" to 1,
        "بقى بيتمرن امتى" to 2,
        "عنده انترفيو قريب" to 3,
        "مش قادر ينام" to 5,
        "بيدور على سكن" to 6,
        "الواتساب زهقني" to 7,
        "الشغل على التطبيق واقف" to 0
    )

    data class Result(val top1: Int, val recall3: Int, val n: Int, val misses: List<String>) {
        fun json(): String {
            val m = StringBuilder("[")
            misses.forEachIndexed { i, s ->
                if (i > 0) m.append(',')
                m.append('"').append(s.replace("\\", "\\\\").replace("\"", "'")).append('"')
            }
            m.append(']')
            return "{\"top1\":" + top1 + ",\"recall3\":" + recall3 + ",\"n\":" + n + ",\"misses\":" + m + "}"
        }
    }

    fun run(e: Embedder, k: Int = 3): Result {
        val store = InMemoryVecStore()
        val search = NovaMemorySearch(store, e, null, TextSearch { _, _ -> emptyList() })
        memories.forEachIndexed { i, text -> search.index("m" + i, text) }
        var top1 = 0
        var recall3 = 0
        val misses = ArrayList<String>()
        for ((q, want) in cases) {
            val hits = search.search(q, k)
            val refs = hits.map { it.ref }
            if (refs.firstOrNull() == "m" + want) top1++ else misses.add(q)
            if (refs.contains("m" + want)) recall3++
        }
        return Result(top1, recall3, cases.size, misses)
    }
}
