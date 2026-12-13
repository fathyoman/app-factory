package android.database.sqlite

import android.content.ContentValues
import android.database.Cursor

class SQLiteDatabase {
    fun execSQL(sql: String) {}
    fun execSQL(sql: String, bindArgs: Array<out Any?>?) {}
    fun insert(table: String, nullColumnHack: String?, values: ContentValues?): Long = 0L
    fun insertWithOnConflict(table: String, nullColumnHack: String?, values: ContentValues?, conflictAlgorithm: Int): Long = 0L
    fun delete(table: String, whereClause: String?, whereArgs: Array<String>?): Int = 0
    fun update(table: String, values: ContentValues?, whereClause: String?, whereArgs: Array<String>?): Int = 0
    fun rawQuery(sql: String, selectionArgs: Array<String>?): Cursor = throw UnsupportedOperationException()
    fun beginTransaction() {}
    fun setTransactionSuccessful() {}
    fun endTransaction() {}
    fun close() {}

    companion object { const val CONFLICT_REPLACE = 5 }
}
