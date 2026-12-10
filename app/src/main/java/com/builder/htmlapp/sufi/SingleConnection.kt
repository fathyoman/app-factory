package com.builder.htmlapp.sufi

import java.io.Closeable

/**
 * اتصال واحد بيفضل مفتوح طول عمر العملية.
 *
 * قبل كده كان كل بحث بيفتح قاعدة الكتب ويقفلها. على فهرس ١٢١ ميجا ده كان ببلاش تقريبًا،
 * وعلى فهرس ١ جيجا الفتح لوحده بقى أغلى من البحث نفسه. فبقى فيه اتصال واحد بيتفتح أول مرة،
 * وبيفضل مفتوح لحد ما حد يقفله (الذاكرة قلت) أو الاتصال يبوظ.
 *
 * [get] و[drop] و[close] متزامنين، فمفيش اتصال بيتقفل مرتين ولا بيتفتح مرتين في نفس اللحظة.
 */
class SingleConnection<T : Closeable>(private val opener: (String) -> T?) {

    private var conn: T? = null
    private var path: String = ""

    /** عدد مرات الفتح الفعلي. للاختبار وللتشخيص. */
    var opens: Int = 0
        private set

    /** الاتصال الحالي، أو واحد جديد لو مفيش، أو لو المطلوب ملف تاني. */
    @Synchronized
    fun get(target: String): T? {
        val current = conn
        if (current != null && path == target) return current
        closeQuietly()
        val fresh = try {
            opener(target)
        } catch (t: Throwable) {
            null
        }
        if (fresh != null) {
            conn = fresh
            path = target
            opens++
        }
        return fresh
    }

    /** الاتصال يبوظ (استعلام رجع خطأ): بنقفله، والنداء الجاي بيفتح واحد جديد. */
    @Synchronized
    fun drop() = closeQuietly()

    /** الذاكرة قلت: بنقفل من غير ما نكسر حاجة، والنداء الجاي بيفتح تاني. */
    @Synchronized
    fun close() = closeQuietly()

    @Synchronized
    fun isOpen(): Boolean = conn != null

    private fun closeQuietly() {
        val current = conn
        conn = null
        path = ""
        try {
            current?.close()
        } catch (_: Throwable) {
        }
    }
}
