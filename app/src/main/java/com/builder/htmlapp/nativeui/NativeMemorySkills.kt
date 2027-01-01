package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.ToolSkill

/**
 * الذاكرة: [fact_add] بيسجّل حقيقة عن فا، و[recall] بيدوّر في كل اللي متسجّل.
 *
 * - الحقيقة بتتسجّل في جدول المعرفة (`kb`) بوسم `fact` — مفيش جدول جديد ومفيش نسخة قاعدة جديدة،
 *   والكتابة بتمر من [VerifiedWrite] فمفيش «اتحفظت» من غير قراءة راجعة.
 * - [recall] بيدوّر في الملاحظات والمعرفة والقرارات، وبيرجّع من أنهي جدول جه كل نتيجة.
 *   مفيش نتيجة = «مفيش حاجة متسجّلة فيها الكلمة دي» — مش تخمين.
 */
object NativeMemorySkills {

    const val ARG_TEXT = "text"
    const val ARG_QUERY = "query"
    const val TAG_FACT = "fact"
    const val LIMIT = 8
    const val EXCERPT = 140

    fun build(enabled: Boolean, write: VerifiedWrite?, store: NovaStore?, now: () -> Long): List<ToolSkill> {
        if (!enabled || write == null || store == null) return emptyList()
        return listOf(factAdd(write, now), recall(store))
    }

    fun ids(enabled: Boolean, write: VerifiedWrite?, store: NovaStore?): List<String> =
        build(enabled, write, store) { 0L }.map { it.id }

    private fun factAdd(write: VerifiedWrite, now: () -> Long) = tool(
        "fact_add",
        "سجّل حقيقة عن المستخدم تفضل متسجّلة. الوسيط " + ARG_TEXT + ": الحقيقة بجملة.",
        mapOf(ARG_TEXT to "الحقيقة")
    ) { args ->
        val text = args[ARG_TEXT]?.trim().orEmpty()
        if (text.isEmpty()) return@tool false to "مفيش حقيقة أسجّلها."
        val r = write.insert(
            "kb",
            mapOf("ts" to now(), "title" to text.take(80), "body" to text, "tags" to TAG_FACT)
        )
        when (r) {
            is WriteResult.Verified -> true to ("اتسجّلت حقيقة رقم " + r.record.id + ": «" + excerpt(text) +
                "» — واتقرأت تاني من المخزن.")
            is WriteResult.Failed -> false to r.message
        }
    }

    private fun recall(store: NovaStore) = tool(
        "recall",
        "دوّر في كل اللي متسجّل (ملاحظات، معرفة، قرارات). الوسيط " + ARG_QUERY + ".",
        mapOf(ARG_QUERY to "الكلام اللي بتدوّر عليه")
    ) { args ->
        val q = args[ARG_QUERY]?.trim().orEmpty()
        if (q.isEmpty()) return@tool false to "محتاج كلمة أدوّر بيها."
        val hits = ArrayList<String>()
        for ((table, cols) in listOf(
            "notes" to listOf("text"),
            "kb" to listOf("title", "body", "tags"),
            "decisions" to listOf("decision", "reason", "project")
        )) {
            for (r in matching(store.readAll(table), q, cols)) {
                if (hits.size >= LIMIT) break
                val body = cols.joinToString(" ") { r.text(it) }.trim()
                hits.add("[" + label(table) + " " + r.id + "] " + excerpt(body))
            }
            if (hits.size >= LIMIT) break
        }
        /* مفيش نتيجة = إجابة، مش فشل. الفشل معناه إن الأداة ماقدرتش تشتغل. */
        if (hits.isEmpty()) true to ("مفيش حاجة متسجّلة فيها «" + q + "».")
        else true to ("لقيت " + hits.size + ":\n" + hits.joinToString("\n"))
    }

    private fun label(table: String): String = when (table) {
        "notes" -> "ملاحظة"
        "kb" -> "معرفة"
        else -> "قرار"
    }

    /** كل كلمة في البحث لازم تكون موجودة — نفس قاعدة بحث المخزن. */
    fun matching(rows: List<StoreRecord>, query: String, columns: List<String>): List<StoreRecord> {
        val words = NativeIntent.norm(query).split(" ").filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        return rows.filter { r ->
            val hay = NativeIntent.norm(columns.joinToString(" ") { r.text(it) })
            words.all { hay.contains(it) }
        }.takeLast(LIMIT).reversed()
    }

    fun excerpt(text: String): String {
        val one = text.replace("\n", " ").trim()
        return if (one.length <= EXCERPT) one else one.substring(0, EXCERPT) + "…"
    }

    private fun tool(
        id: String,
        description: String,
        required: Map<String, String>,
        run: (Map<String, String>) -> Pair<Boolean, String>
    ): ToolSkill = object : ToolSkill {
        override val id: String get() = id
        override val description: String
            get() = if (required.isEmpty()) description
            else description + " الوسايط المطلوبة: " + required.keys.joinToString(", ") + "."
        override fun risk(args: Map<String, String>): Risk = Risk.SAFE
        override fun execute(args: Map<String, String>): Pair<Boolean, String> = run(args)
    }
}
