package com.builder.htmlapp.nativeui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * [NativePhotoSkills.Photos] فوق كاميرا النظام ومكتبة الصور.
 *
 * - فتح الكاميرا: `ACTION_IMAGE_CAPTURE` — الكاميرا تطبيق تاني، والنتيجة بترجع متأخرة،
 *   فإحنا بنقول بس إنها اتفتحت.
 * - آخر صورة: MediaStore (صور خارجية) مرتبة بتاريخ الإضافة تنازلي، أول واحدة.
 * - الإذن: READ_MEDIA_IMAGES على ١٣+ وREAD_EXTERNAL_STORAGE قبله. الكاميرا ليها إذنها لوحدها.
 */
class AndroidPhotos(private val ctx: Context) : NativePhotoSkills.Photos {

    private fun granted(p: String): Boolean = try {
        ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    } catch (t: Throwable) {
        false
    }

    private fun cameraGranted(): Boolean = granted(Manifest.permission.CAMERA)

    private fun imagesGranted(): Boolean = granted(
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES
        else Manifest.permission.READ_EXTERNAL_STORAGE
    )

    /**
     * بتفتح الكاميرا **وبتحدد لها مكان الصورة** في مكتبة الصور (EXTRA_OUTPUT على MediaStore).
     * من غير EXTRA_OUTPUT الصورة بترجع لتطبيق الكاميرا مش للمكتبة، و`last_photo` بتقرا المكتبة —
     * يعني فا يصوّر ويجيله وصف صورة قديمة.
     */
    override fun openCamera(): Boolean {
        return try {
            val i = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (i.resolveActivity(ctx.packageManager) == null) return false
            val name = "nova-" + System.currentTimeMillis() + ".jpg"
            val values = android.content.ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, android.os.Environment.DIRECTORY_PICTURES + "/Nova")
                }
            }
            val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return false
            i.putExtra(MediaStore.EXTRA_OUTPUT, uri)
            ctx.startActivity(i)
            true
        } catch (t: Throwable) {
            false
        }
    }

    /** الكاميرا ليها إذنها، والمكتبة ليها إذنها — إذن واحد للاتنين كان بيمنع التصوير عشان المكتبة. */
    override fun noPermission(): Boolean = !cameraGranted()

    /** إذن مكتبة الصور لوحده — لقراءة آخر صورة. */
    override fun noLibraryPermission(): Boolean = !imagesGranted()

    override fun last(): NativePhotoSkills.Shot? {
        return try {
            val cols = arrayOf(
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.SIZE,
                MediaStore.Images.Media.DATE_ADDED
            )
            val cur = ctx.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cols, null, null,
                MediaStore.Images.Media.DATE_ADDED + " DESC"
            ) ?: return null
            val out = try {
                if (!cur.moveToFirst()) null
                else NativePhotoSkills.Shot(
                    name = cur.getString(0) ?: "",
                    bytes = cur.getLong(1),
                    takenAt = cur.getLong(2) * 1000L
                )
            } finally {
                cur.close()
            }
            out
        } catch (t: Throwable) {
            null
        }
    }

    override fun format(ts: Long): String = try {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(ts))
    } catch (t: Throwable) {
        ts.toString()
    }
}
