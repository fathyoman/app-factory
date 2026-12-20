package com.builder.htmlapp.localbrain

/**
 * الوصلات بين الحقائق: إزاي حقيقة بتوصل بحقيقة.
 *
 * كل الوصلات **محسوبة** من بيانات موجودة (نفس المفتاح، نفس اليوم، اتقالوا ورا بعض، نفس النوع)، مش
 * مولّدة بموديل. السبب إن الوصلة المولّدة بتبان معقولة ومحدش يقدر يتحقق منها؛ المحسوبة ليها دليل
 * مكتوب (evidence) ينفع يتقرا ويتناقش.
 *
 * الحساب هنا في كائن لوحده عشان يتختبر على JVM؛ الجدول في [SqliteMemoryStore].
 */
object Links {

    const val SAME_ENTITY = "same_entity"
    const val SAME_DAY = "same_day"
    const val STATED_TOGETHER = "stated_together"
    const val FOLLOWS = "follows"

    /** حقيقتين اتقالوا في نفس الجلسة: الفرق بينهم أقل من ربع ساعة. */
    const val TOGETHER_MS = 15 * 60 * 1000L

    data class Link(val from: String, val to: String, val type: String, val weight: Double, val evidence: String)

    /**
     * الوصلات اللي بتتولد لما حقيقة جديدة تتكتب: بس الوصلات اللي فيها الحقيقة دي، لأن الحساب
     * الكامل لكل صف في كل كتابة بيكبر لوحده.
     */
    fun forNew(incoming: Facts.Fact, all: List<Facts.Fact>, dayOf: (Long) -> String): List<Link> {
        val out = ArrayList<Link>()
        val seen = HashSet<String>()
        fun add(to: Facts.Fact, type: String, weight: Double, evidence: String) {
            if (to.id == incoming.id) { return }
            val k = type + "|" + to.id
            if (!seen.add(k)) { return }
            out.add(Link(incoming.id, to.id, type, weight, evidence))
        }
        val incomingWord = headWord(incoming.key)
        val incomingDay = dayOf(incoming.firstSeen)
        for (f in all) {
            if (f.id == incoming.id) { continue }
            if (f.status != Facts.ACTIVE) { continue }
            /* نفس الكيان: نفس الكلمة الأولى في المفتاح (زي «العربية» في تفضيلين عنها). */
            if (incomingWord.isNotEmpty() && headWord(f.key) == incomingWord) {
                add(f, SAME_ENTITY, 0.8, "نفس الكيان: «" + incomingWord + "»")
                continue
            }
            val gap = Math.abs(f.firstSeen - incoming.firstSeen)
            if (gap <= TOGETHER_MS) {
                add(f, STATED_TOGETHER, 0.9, "اتقالوا في نفس الجلسة (فرق " + (gap / 60000) + " دقيقة)")
                continue
            }
            if (f.kind == incoming.kind && f.firstSeen < incoming.firstSeen && dayOf(f.firstSeen) != incomingDay) {
                add(f, FOLLOWS, 0.5, "نفس النوع («" + incoming.kind + "») وبعده")
                continue
            }
            if (dayOf(f.firstSeen) == incomingDay) {
                add(f, SAME_DAY, 0.3, "نفس اليوم: " + incomingDay)
            }
        }
        return out
    }

    /** الكلمة اللي بيعتمد عليها «نفس الكيان»: أول كلمة في المفتاح بعد النوع. */
    fun headWord(key: String): String {
        val k = (key ?: "").substringAfter(':', "")
        return k.split(' ').firstOrNull { it.isNotBlank() } ?: ""
    }

    /** السطر اللي بيتخزن: نص واحد بيتقري في التشخيص من غير ما نفتح الجدول. */
    fun row(l: Link): String =
        "{\"from\":\"" + l.from + "\",\"to\":\"" + l.to + "\",\"type\":\"" + l.type +
            "\",\"w\":" + String.format(java.util.Locale.US, "%.2f", l.weight) + "}"
}
