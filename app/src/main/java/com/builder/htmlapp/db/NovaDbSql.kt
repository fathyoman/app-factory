package com.builder.htmlapp.db

/**
 * كل SQL بتاع قاعدة نوفا في مكان واحد، من غير أي اعتماد على أندرويد.
 *
 * ليه ملف منفصل: عشان الاختبار على الـJVM (sqlite-jdbc) يشغّل **نفس** الـSQL اللي بيشتغل على
 * التليفون. لو الـSQL اتكتب مرتين (نسخة في الكود ونسخة في الاختبار)، الاختبار بيختبر نفسه مش
 * التطبيق.
 */
object NovaDbSql {

    const val BUSY_TIMEOUT_MS = 3000

    val SCHEMA = listOf(
        "CREATE TABLE IF NOT EXISTS conversations (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT, created_at INTEGER NOT NULL, " +
            "updated_at INTEGER NOT NULL, archived INTEGER NOT NULL DEFAULT 0, source TEXT)",
        "CREATE TABLE IF NOT EXISTS messages (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT, conv_id INTEGER NOT NULL REFERENCES conversations(id) ON DELETE CASCADE, " +
            "role TEXT NOT NULL, text TEXT NOT NULL, norm TEXT NOT NULL, ts INTEGER NOT NULL, " +
            "hash TEXT NOT NULL, source TEXT, meta_json TEXT, UNIQUE(conv_id, hash))",
        "CREATE INDEX IF NOT EXISTS idx_msg_conv ON messages(conv_id, ts)",
        "CREATE INDEX IF NOT EXISTS idx_msg_ts ON messages(ts)",
        "CREATE TABLE IF NOT EXISTS meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)",
        "INSERT OR IGNORE INTO meta(key, value) VALUES ('schema_version', '1')"
    )

    const val INSERT_MESSAGE =
        "INSERT OR IGNORE INTO messages(conv_id, role, text, norm, ts, hash, source) VALUES (?,?,?,?,?,?,?)"

    /* `source` هو مفتاح المحادثة في الطبقة القديمة (c0، c1712…)، وده اللي بيخلّي الصفحة
       تعرف تربط محادثتها بسطر القاعدة من غير خريطة تانية. */
    const val CONVERSATIONS =
        "SELECT c.id, c.title, c.updated_at, c.source, " +
            "(SELECT count(*) FROM messages m WHERE m.conv_id = c.id) AS n " +
            "FROM conversations c WHERE c.archived = 0 ORDER BY c.updated_at DESC LIMIT ?"

    const val MESSAGES_BY_SOURCE =
        "SELECT m.id, m.role, m.text, m.ts FROM messages m JOIN conversations c ON c.id = m.conv_id " +
            "WHERE c.source = ? ORDER BY m.ts ASC LIMIT ?"

    const val MESSAGES =
        "SELECT id, role, text, ts FROM messages WHERE conv_id = ? AND ts < ? ORDER BY ts DESC LIMIT ?"

    const val COUNT_MESSAGES = "SELECT count(*) FROM messages"
    const val COUNT_CONVERSATIONS = "SELECT count(*) FROM conversations"

    /*
     * البحث: `LIKE '%كلمة%'` على العمود المطبَّع، يعني مسح كامل. مفيش فهرس بيساعد مع بادئة
     * حرة، وFTS5 مش موجود على الجهاز. المسح مقبول لأن الرسائل عشرات الآلاف مش ملايين،
     * والرقم بيتقاس مش بيتفترض (شوف docs/nova-db-design.md). لو الأرقام طلبت، FTS4 هو الخطوة
     * الجاية — متاح على كل نسخ أندرويد، وعمره ما بيرجع «no such module».
     */
    fun searchWhere(terms: List<String>): String = terms.joinToString(" AND ") { "norm LIKE ?" }

    fun searchSql(terms: List<String>): String =
        "SELECT m.id, m.conv_id, m.role, m.text, m.ts FROM messages m WHERE " +
            searchWhere(terms) + " ORDER BY m.ts DESC LIMIT ?"
}
