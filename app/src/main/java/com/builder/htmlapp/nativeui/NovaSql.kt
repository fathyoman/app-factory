package com.builder.htmlapp.nativeui

/**
 * الطبقة اللي بينطق بيها المخزن. الواجهة صغيرة عشان الـSQL نفسه يتقاس على محرك SQLite حقيقي
 * في التست، والكود اللي بيشتغل على الموبايل يبقى نفس الـSQL بالحرف.
 */
interface NovaSql {
    fun exec(sql: String)

    /** بترجع رقم الصف، أو -1. */
    fun insert(table: String, values: Map<String, Any?>): Long

    /** بترجع عدد الصفوف اللي اتغيّرت. */
    fun update(table: String, id: Long, changes: Map<String, Any?>): Int

    /** صفوف كنصوص موحّدة ([canon])، مفهرسة باسم العمود. */
    fun rows(sql: String, args: List<String>): List<Map<String, String?>>
}
