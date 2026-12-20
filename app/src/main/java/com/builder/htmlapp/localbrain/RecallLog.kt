package com.builder.htmlapp.localbrain

/**
 * سطر في سجل الاسترجاع: كل استعلام وبيرجع إيه وليه.
 *
 * من غير السطر ده أي رد غلط بيبقى غير قابل للتشخيص: مش عارفين الاسترجاع كان فيه الحقيقة الصح
 * ولا لأ، ولا الاسترجاع جاب حاجة تانية بدالها. الجدول نفسه في [SqliteMemoryStore]، والحساب هنا
 * عشان يتختبر على JVM من غير جهاز.
 */
object RecallLog {

    /** أطول استعلام بيتخزن. السؤال الطويل بيتقص عند حد. */
    const val MAX_QUERY = 300

    /** أقصى عدد نتايج بيتخزنوا في السطر. أكتر من كده مش بيغير أي قرار. */
    const val MAX_HITS = 50

    /** سطر واحد: النتائج بترتيبها، وكل واحدة معاها درجتها ومكانها في النص. */
    fun row(query: String, hits: List<StoredMessage>, scores: DoubleArray?, why: String): String {
        val q = (query ?: "").trim().take(MAX_QUERY)
        val sb = StringBuilder()
        sb.append("{\"q\":\"").append(esc(q)).append("\",\"why\":\"").append(esc((why ?: "").take(160))).append("\",\"hits\":[")
        val n = minOf(hits.size, MAX_HITS)
        for (i in 0 until n) {
            val m = hits[i]
            if (i > 0) sb.append(',')
            /* الدرجة ممكن تكون مش محسوبة (بحث FTS بيرجع ترتيب من غير رقم): بتتخزن null مش صفر،
               عشان صفر معناها «درجة صفر» وده كلام تاني. */
            val score = if (scores != null && i < scores.size) String.format(java.util.Locale.US, "%.4f", scores[i]) else "null"
            sb.append("{\"r\":\"").append(esc(m.role)).append("\",\"ts\":").append(m.ts)
                .append(",\"score\":").append(score)
                .append(",\"t\":\"").append(esc(m.content.take(120))).append("\"}")
        }
        sb.append("]}")
        return sb.toString()
    }

    /** السطر الفاضي نتيجة برضه: «مفيش نتايج» بيفسّر رد عام. */
    fun isEmpty(row: String): Boolean = row.contains("\"hits\":[]")

    private fun esc(s: String): String {
        val b = StringBuilder(s.length + 8)
        for (c in s) {
            when (c) {
                '"' -> b.append("\\\"")
                '\\' -> b.append("\\\\")
                '\n' -> b.append("\\n")
                '\r' -> b.append("\\r")
                '\t' -> b.append("\\t")
                else -> if (c < ' ') b.append(' ') else b.append(c)
            }
        }
        return b.toString()
    }
}
