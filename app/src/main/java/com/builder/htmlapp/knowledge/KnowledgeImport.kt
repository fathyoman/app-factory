package com.builder.htmlapp.knowledge

/**
 * فحص شكل ملف القاعدة قبل ما يتحط مكان salma.db.
 *
 * ليه دالة لوحدها: عشان تتست على الـJVM من غير أندرويد. الملف اللي المستخدم بيختاره ممكن يكون
 * أي حاجة (صورة، مضغوط، ملف تالف)، والقاعدة لازم تتفتح بعد كده بـSQLite — فالحكم على أول ١٦
 * بايت هو أرخص فحص بيقول «ده ملف SQLite» قبل ما نستبدل قاعدة شغالة بملف مش قاعدة.
 */
object KnowledgeImport {
    /** أول ١٦ بايت في أي ملف SQLite: "SQLite format 3" + صفر. */
    val MAGIC = byteArrayOf(
        'S'.code.toByte(), 'Q'.code.toByte(), 'L'.code.toByte(), 'i'.code.toByte(),
        't'.code.toByte(), 'e'.code.toByte(), ' '.code.toByte(), 'f'.code.toByte(),
        'o'.code.toByte(), 'r'.code.toByte(), 'm'.code.toByte(), 'a'.code.toByte(),
        't'.code.toByte(), ' '.code.toByte(), '3'.code.toByte(), 0.toByte()
    )

    fun looksLikeSqlite(head: ByteArray?): Boolean {
        if (head == null || head.size < MAGIC.size) return false
        for (i in MAGIC.indices) { if (head[i] != MAGIC[i]) return false }
        return true
    }
}
