package com.builder.htmlapp.nativeui

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore

/**
 * كتابة الملفات في مجلد التنزيلات عن طريق MediaStore — مجلد واحد بس، وبدون أي صلاحية تخزين.
 * القراءة الراجعة بتمر من نفس الـUri اللي الكتابة رجّعته.
 */
class AndroidDownloads(private val ctx: Context) : NovaFiles.Sink, NovaFiles.Reader {

    private val uris = HashMap<String, Uri>()

    override fun write(name: String, mime: String, bytes: ByteArray): NovaFiles.Written? {
        return try {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Nova")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        }
        val resolver = ctx.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        if (uri == null) null else {
            resolver.openOutputStream(uri)?.use { it.write(bytes); it.flush() } ?: return null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            uris[name] = uri
            NovaFiles.Written(name, uri.toString(), bytes.size)
        }
        } catch (e: Throwable) {
            null
        }
    }

    /**
     * بيقرا ملف موجود في التنزيلات/Nova بالاسم — مش شرط يكون اتكتب في نفس الجلسة.
     * null = مفيش ملف بالاسم ده (أو مش مقروء).
     */
    override fun readExisting(name: String): ByteArray? {
        return try {
            uris[name]?.let { u ->
                ctx.contentResolver.openInputStream(u)?.use { return it.readBytes() }
            }
            val resolver = ctx.contentResolver
            val cols = arrayOf(MediaStore.Downloads._ID)
            val where = MediaStore.Downloads.DISPLAY_NAME + "=?"
            val cur = resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cols, where, arrayOf(name), null)
                ?: return null
            try {
                if (!cur.moveToFirst()) return null
                val id = cur.getLong(0)
                val uri = android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
                resolver.openInputStream(uri)?.use { it.readBytes() }
            } finally {
                cur.close()
            }
        } catch (e: Throwable) {
            null
        }
    }

    /**
     * أحدث ملف اسمه بيبدأ بـ[prefix] (زي `nova-export-`). null = مفيش.
     * بيرجّع (الاسم، المحتوى).
     */
    fun latest(prefix: String): Pair<String, ByteArray>? {
        return try {
            val resolver = ctx.contentResolver
            val cols = arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME)
            val where = MediaStore.Downloads.DISPLAY_NAME + " LIKE ?"
            val args = arrayOf(prefix + "%")
            val order = MediaStore.Downloads.DATE_ADDED + " DESC"
            val cur = resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cols, where, args, order)
                ?: return null
            try {
                if (!cur.moveToFirst()) return null
                val id = cur.getLong(0)
                val name = cur.getString(1) ?: return null
                val uri = android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
                val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
                name to bytes
            } finally {
                cur.close()
            }
        } catch (e: Throwable) {
            null
        }
    }

    override fun readBack(name: String): ByteArray? {
        return try {
            val uri = uris[name] ?: return null
            ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        } catch (e: Throwable) {
            null
        }
    }
}
