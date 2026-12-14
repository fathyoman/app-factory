package com.builder.htmlapp.db

/**
 * تطبيع عربي واحد للتطبيق كله: التشكيل والتطويل يتشالوا، والهمزات والألف والياء والتاء
 * بيتوحدوا. نفس القاعدة اللي في `SufiScan` و`NovaGoals` — لو اتغيرت في مكان، تتغير هنا بس.
 */
object NovaText {
    /** بصمة الرسالة: نفس فكرة `hash` في SqliteMemoryStore. بيها الترحيل بيبقى idempotent. */
    fun hash(convId: String, role: String, ts: Long, text: String): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        md.update((convId + "|" + role + "|" + ts + "|" + text).toByteArray(Charsets.UTF_8))
        return md.digest().joinToString("") { b -> Integer.toHexString((b.toInt() and 0xff) + 0x100).substring(1) }
    }

    fun norm(text: String): String = text
        .replace(Regex("[\\u064B-\\u0652\\u0640]"), "")
        .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ٱ', 'ا')
        .replace('ى', 'ي')
        .replace('ة', 'ه')
        .lowercase()
        .replace(Regex("\\s+"), " ")
        .trim()
}
