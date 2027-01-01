package com.builder.htmlapp.nativeui

/**
 * صف اتقرا من القرص. كل القيم نصية بعد التوحيد ([canon]) عشان المقارنة تبقى واحدة
 * مهما كان نوع العمود في SQLite.
 */
data class StoreRecord(
    val table: String,
    val id: Long,
    val fields: Map<String, String?>
) {
    fun text(column: String): String = fields[column] ?: ""

    fun number(column: String): Long = fields[column]?.toLongOrNull() ?: 0L
}

/** نتيجة كتابة: نجاح مصحوب بالصف اللي اتقرا من القرص، أو فشل برسالة للمستخدم. */
sealed class WriteResult {
    data class Verified(val record: StoreRecord) : WriteResult()

    data class Failed(val code: String, val message: String) : WriteResult()

    val ok: Boolean get() = this is Verified

    /** الصف اللي اتأكد، أو null لو الكتابة فشلت. */
    fun recordOrNull(): StoreRecord? = (this as? Verified)?.record
}

/**
 * اللي المخزن لازم يعمله. الواجهة صغيرة بقصد: أي طبقة فوقها (البوابة) هي اللي بتقرر النجاح،
 * والمخزن بيرجع أرقام وصفوف بس — مش بيرجع "تم".
 */
interface NovaStore {
    /** بترجع رقم الصف، أو -1 لو ما كتبش. */
    fun insert(table: String, values: Map<String, Any?>): Long

    /** بترجع عدد الصفوف اللي اتغيّرت. */
    fun update(table: String, id: Long, changes: Map<String, Any?>): Int

    fun read(table: String, id: Long): StoreRecord?

    fun readAll(table: String): List<StoreRecord>

    fun count(table: String): Int
}

/**
 * توحيد القيمة للمقارنة: ١٢ و 12L و 12.0 كلهم "12"، و null بيفضل null.
 * من غير التوحيد ده، صف سليم بيتقارن غلط ويتقال عليه فاشل — أو الأسوأ، صف غلط يعدي.
 */
fun canon(v: Any?): String? = when (v) {
    null -> null
    is Boolean -> if (v) "1" else "0"
    is Byte, is Short, is Int, is Long -> v.toString()
    is Float -> canon(v.toDouble())
    is Double -> if (v == Math.floor(v) && !v.isInfinite()) v.toLong().toString() else v.toString()
    else -> v.toString()
}
