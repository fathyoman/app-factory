package com.builder.htmlapp.localbrain

/**
 * تقدّم التوليد المحلي زي ما الشات بيقراه: كام توكن وصل، أول توكن بعد كام، والنص اللي وصل.
 *
 * السبب: النداء الأصلي (llama_jni.c) بيقعد جوّه حلقة التوليد ومارجّعش حاجة غير في الآخر،
 * فالشات كان بيعد الثواني من غير ما يعرف إذا كان الموديل بيكتب ولا لسه بيحمّل ولا واقف.
 * الـnative بقى بينادي [onToken] كل شوية توكنز، والحالة دي بتتحوّل لـJSON في [json] وبترجع
 * مع jobPoll. مفيش أي محتوى هنا بيطلع في لوج.
 */
object LocalProgress {

    private val lock = Any()
    private var startedAt = 0L
    private var firstAt = 0L
    private var tokens = 0
    private var text = ""

    /** مهمة جديدة: العدّاد بيرجع صفر، عشان رقم مهمة قديمة مايتقريش على مهمة جديدة. */
    fun reset(now: Long) {
        synchronized(lock) {
            startedAt = now
            firstAt = 0L
            tokens = 0
            text = ""
        }
    }

    /** نداء من الـnative: [soFar] هو النص كله اللي اتولّد لحد دلوقتي، و[count] عدد التوكنز. */
    fun onToken(soFar: ByteArray?, count: Int, now: Long) {
        synchronized(lock) {
            if (startedAt == 0L) startedAt = now
            if (count > 0 && firstAt == 0L) firstAt = now
            if (count > tokens) tokens = count
            if (soFar != null && soFar.isNotEmpty()) text = completeUtf8(soFar)
        }
    }

    fun tokens(): Int = synchronized(lock) { tokens }

    fun firstTokenMs(): Long = synchronized(lock) {
        if (firstAt == 0L || startedAt == 0L) 0L else (firstAt - startedAt).coerceAtLeast(0L)
    }

    /**
     * الحقول اللي بتتحط في jobPoll وأنا لسه بفكر. المفاتيح ثابتة عشان الصفحة تقراها من غير
     * تخمين، و`phase` بيقول الفرق اللي المستخدم محتاج يعرفه: لسه بيحمّل ولا بيكتب.
     */
    fun json(now: Long): String {
        val t: Int
        val first: Long
        val elapsed: Long
        val body: String
        synchronized(lock) {
            t = tokens
            first = if (firstAt == 0L || startedAt == 0L) 0L else (firstAt - startedAt).coerceAtLeast(0L)
            elapsed = if (startedAt == 0L) 0L else (now - startedAt).coerceAtLeast(0L)
            body = text
        }
        val b = StringBuilder(64 + body.length)
        b.append("\"tokens\":").append(t)
        b.append(",\"firstMs\":").append(first)
        b.append(",\"elapsedMs\":").append(elapsed)
        b.append(",\"phase\":").append(if (t > 0) "\"generate\"" else "\"load\"")
        b.append(",\"partial\":").append(quote(body))
        return b.toString()
    }

    /** نفس اقتباس JSON اللي بيستخدمه باقي الجسر، مكتوب هنا عشان الملف يفضل بلا أندرويد. */
    private fun quote(s: String): String {
        val b = StringBuilder(s.length + 2)
        b.append('"')
        for (c in s) {
            when (c) {
                '"' -> b.append("\\\"")
                '\\' -> b.append("\\\\")
                '\n' -> b.append("\\n")
                '\r' -> b.append("\\r")
                '\t' -> b.append("\\t")
                else -> if (c < ' ') b.append(String.format("\\u%04x", c.code)) else b.append(c)
            }
        }
        b.append('"')
        return b.toString()
    }

    /**
     * فك UTF-8 لبايتات ممكن تكون واقفة في نص حرف عربي (٣ بايت للحرف): آخر تسلسل ناقص بيتشال
     * بدل ما يتحول لـ«؟». الحرف ده مش ضايع، لأنه بيرجع كامل في النداء اللي بعده.
     */
    fun completeUtf8(bytes: ByteArray): String {
        var end = bytes.size
        var i = end - 1
        var back = 0
        while (i >= 0 && back < 4 && (bytes[i].toInt() and 0xC0) == 0x80) { i--; back++ }
        if (i >= 0) {
            val b = bytes[i].toInt() and 0xFF
            val need = when {
                b and 0x80 == 0 -> 1
                b and 0xE0 == 0xC0 -> 2
                b and 0xF0 == 0xE0 -> 3
                b and 0xF8 == 0xF0 -> 4
                else -> 1
            }
            if (end - i < need) end = i
        }
        return String(bytes, 0, end, Charsets.UTF_8)
    }
}
