package android.database.sqlite

import android.content.Context

abstract class SQLiteOpenHelper(
    context: Context?,
    name: String?,
    factory: Any?,
    version: Int
) {
    abstract fun onCreate(db: SQLiteDatabase)
    abstract fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int)
    open val writableDatabase: SQLiteDatabase get() = throw UnsupportedOperationException()
    open val readableDatabase: SQLiteDatabase get() = throw UnsupportedOperationException()
    open fun close() {}
}
