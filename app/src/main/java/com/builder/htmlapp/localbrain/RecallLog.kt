package com.builder.htmlapp.localbrain

/**
 * سطر في سجل الاسترجاع: الاستعلام وبيرجع إيه — من غير نص السؤال ومن غير نص الرسايل.
 *
 * قاعدة فتحي (١٢ ديسمبر): سجلات نوفا ما تحتويش محتوى الرسايل الخاصة ولا بيانات شخصية مش لازمة.
 * فالسطر بيحتفظ باللي بيفيد التشخيص بس: بصمة السؤال (مش السؤال)، وعدده، وترتيب النتايج ودرجاتها،
 * والمحرك، وهل الرد استخدمها. البصمة بتفرّق بين الاستعلامات ومش بترجّع النص.
 *
 * الجدول نفسه في [SqliteMemoryStore]، والحساب هنا عشان يتختبر على JVM من غير جهاز.
 */
object RecallLog {

    /** أقصى عدد نتايج بيتخزنوا في السطر. أكتر من كده مش بيغير أي قرار. */
    const val MAX_HITS = 50

    /** طول بصمة السؤال بالحروف. ١٢ حرف كفاية للتمييز ومش بيكشف النص. */
    const val HASH_LEN = 12

    /** بصمة السؤال: SHA-256 مقصوصة. مش قابلة للرجوع، وثابتة لنفس السؤال. */
    fun hash(query: String): String {
        val q = (query ?: "").trim()
        if (q.isEmpty()) { return "" }
        val d = java.security.MessageDigest.getInstance("SHA-256").digest(q.toByteArray(Charsets.UTF_8))
        return d.joinToString("") { String.format(java.util.Locale.US, "%02x", it) }.take(HASH_LEN)
    }

    /**
     * سطر واحد: بصمة السؤال، وعدد النتايج، والمحرك، وكل نتيجة برتبتها ودرجتها ووقتها.
     * مفيش نص رسالة ولا نص سؤال — اللي بيتخزن أرقام وبصمة.
     */
    fun row(query: String, hits: List<StoredMessage>, scores: DoubleArray?, why: String): String {
        val sb = StringBuilder()
        sb.append("{\"qh\":\"").append(hash(query)).append("\",\"n\":").append(hits.size)
            .append(",\"why\":\"").append(esc((why ?: "").take(40))).append("\",\"hits\":[")
        val n = minOf(hits.size, MAX_HITS)
        for (i in 0 until n) {
            if (i > 0) sb.append(',')
            /* الدرجة ممكن تكون مش محسوبة (بحث FTS بيرجع ترتيب من غير رقم): بتتخزن null مش صفر،
               عشان صفر معناها «درجة صفر» وده كلام تاني. */
            val score = if (scores != null && i < scores.size) String.format(java.util.Locale.US, "%.4f", scores[i]) else "null"
            sb.append("{\"rank\":").append(i).append(",\"ts\":").append(hits[i].ts).append(",\"score\":").append(score).append('}')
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
