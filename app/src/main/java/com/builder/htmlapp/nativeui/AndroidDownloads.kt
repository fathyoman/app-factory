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
class AndroidDownloads(private val ctx: Context) : NovaFiles.Sink {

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

    override fun readBack(name: String): ByteArray? {
        return try {
            val uri = uris[name] ?: return null
            ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        } catch (e: Throwable) {
            null
        }
    }
}
