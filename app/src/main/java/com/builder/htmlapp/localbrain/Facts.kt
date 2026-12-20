package com.builder.htmlapp.localbrain

/**
 * الحقائق اللي لسه صح، مش سجل الشات.
 *
 * القاعدة اللي جاية من التصميم: الحقيقة مبتتكتبش من استنتاج، ومفيش حذف — الحقيقة اللي بتتغيّر
 * بتتعلّم superseded وبتشاور على اللي بدّلها. الحساب هنا (المفتاح، ومين يتعلّم superseded) في
 * كائن لوحده عشان يتختبر على JVM؛ الجدول نفسه في [SqliteMemoryStore].
 */
object Facts {

    /** أطول مفتاح بيتخزن. المفاتيح الطويلة بتتقص عند حد. */
    const val MAX_KEY = 120

    /** أطول قيمة بتتخزن. */
    const val MAX_VALUE = 400

    const val ACTIVE = "active"
    const val SUPERSEDED = "superseded"

    data class Fact(
        val id: String,
        val kind: String,
        val key: String,
        val value: String,
        val status: String = ACTIVE,
        val supersededBy: String? = null,
        val importance: Int = 0,
        val firstSeen: Long = 0L,
        val lastSeen: Long = 0L
    )

    /**
     * المفتاح اللي البحث بيتم بيه: من غير تشكيل ولا تطويل، والمسافات مسافة واحدة، والحروف
     * اللاتينية صغيرة. عربي «العربية» و«العربيــة» لازم يبقوا نفس المفتاح.
     */
    fun key(kind: String, raw: String): String {
        val k = (kind ?: "").trim().lowercase()
        var v = (raw ?: "").trim()
        v = v.replace("\u0640", "")                       /* التطويل */
        v = v.replace(Regex("[\u064B-\u0652\u0670\u0640]"), "") /* التشكيل */
        v = v.replace(Regex("\\s+"), " ")
        v = v.replace(Regex("[\u0623\u0625\u0622]"), "\u0627") /* أ إ آ -> ا */
        v = v.replace("\u0649", "\u064A")                  /* ى -> ي */
        v = v.lowercase()
        return (k + ":" + v).take(MAX_KEY)
    }

    /**
     * معرّف ثابت للحقيقة: النوع والمفتاح والقيمة وبس. الوقت مش داخل فيه، فلو فتحي قال نفس الحقيقة
     * تاني بعد شهر تفضل صف واحد و last_seen بيتحدّث، مش صفين متكررين.
     */
    fun id(fact: Fact): String {
        val s = fact.kind + "|" + fact.key + "|" + fact.value
        val d = java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
        return d.joinToString("") { String.format(java.util.Locale.US, "%02x", it) }.take(32)
    }

    /**
     * اللي بيتعلّم superseded لما الحقيقة دي تتكتب: كل حقيقة شغالة بنفس النوع والمفتاح وقيمتها
     * مختلفة. القيمة نفسها مش بتستبدل نفسها — بتتحدّث last_seen بس.
     */
    fun supersededBy(existing: List<Fact>, incoming: Fact): List<String> =
        existing.filter { it.status == ACTIVE && it.kind == incoming.kind && it.key == incoming.key && it.value != incoming.value }
            .map { it.id }

    /** الحقيقة اللي جاية من كلام المستخدم: المفتاح والقيمة بيتقصّوا، والأهمية بين ٠ و١٠. */
    fun of(kind: String, rawKey: String, rawValue: String, importance: Int, ts: Long): Fact? {
        val v = (rawValue ?: "").trim().take(MAX_VALUE)
        if (v.isEmpty()) { return null }
        val k = key(kind, rawKey)
        if (k.isEmpty() || k.endsWith(":")) { return null }
        val f = Fact(id = "", kind = (kind ?: "").trim().lowercase(), key = k, value = v,
            importance = importance.coerceIn(0, 10), firstSeen = ts, lastSeen = ts)
        return f.copy(id = id(f))
    }
}
