package com.builder.htmlapp.nativeui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.provider.MediaStore

/**
 * [NativeMusicSkills.Music] فوق مكتبة الموبايل (MediaStore) وMediaPlayer.
 *
 * - الإذن: READ_MEDIA_AUDIO على أندرويد ١٣+، وREAD_EXTERNAL_STORAGE قبله. مقفول = NoPermission.
 * - البحث: عنوان الأغنية أو الفنان فيه كلمة البحث (تطبيع عربي زي باقي التطبيق)، وأقرب عنوان
 *   بيفوز (أقصر اسم) — نفس فكرة فتح التطبيقات.
 * - الدليل: بعد التشغيل بنقرا `isPlaying` من المشغّل نفسه. مش شغال = فشل.
 */
class AndroidMusic(private val ctx: Context) : NativeMusicSkills.Music {

    private var player: MediaPlayer? = null
    private var currentTitle: String? = null

    private fun hasAudioPermission(): Boolean {
        val p = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE
        return try {
            ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
        } catch (t: Throwable) {
            false
        }
    }

    private data class Track(val title: String, val artist: String, val uri: Uri)

    private fun find(query: String): Track? {
        val want = NativeIntent.norm(query)
        if (want.isEmpty()) return null
        val found = ArrayList<Track>()
        return try {
            val cols = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST
            )
            val cur = ctx.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cols, null, null,
                MediaStore.Audio.Media.TITLE + " ASC"
            ) ?: return null
            try {
                while (cur.moveToNext() && found.size < 500) {
                    val title = cur.getString(1) ?: continue
                    val artist = cur.getString(2) ?: ""
                    val hay = NativeIntent.norm(title + " " + artist)
                    if (!hay.contains(want)) continue
                    val uri = android.content.ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cur.getLong(0)
                    )
                    found.add(Track(title, artist, uri))
                }
            } finally {
                cur.close()
            }
            found.minByOrNull { it.title.length }
        } catch (t: Throwable) {
            null
        }
    }

    override fun play(query: String): NativeMusicSkills.Played {
        if (!hasAudioPermission()) return NativeMusicSkills.Played.NoPermission
        val track = find(query) ?: return NativeMusicSkills.Played.NotFound
        stop()
        return try {
            val mp = MediaPlayer()
            mp.setDataSource(ctx, track.uri)
            mp.prepare()
            mp.start()
            player = mp
            currentTitle = track.title
            /* القراءة الراجعة: المشغّل نفسه بيقول شغال ولا لأ. */
            if (!mp.isPlaying) {
                try { mp.release() } catch (t: Throwable) { }
                player = null
                currentTitle = null
                NativeMusicSkills.Played.Failed
            } else {
                NativeMusicSkills.Played.Playing(track.title, track.artist)
            }
        } catch (t: Throwable) {
            try { player?.release() } catch (e: Throwable) { }
            player = null
            currentTitle = null
            NativeMusicSkills.Played.Failed
        }
    }

    override fun stop(): Boolean {
        val p = player ?: run {
            currentTitle = null
            return true
        }
        return try {
            p.stop()
            p.release()
            player = null
            currentTitle = null
            true
        } catch (t: Throwable) {
            /* لو stop() رمى، بنحرّر برضه وبنقول الحقيقة: المشغّل مش شغال. */
            try { p.release() } catch (e: Throwable) { }
            player = null
            currentTitle = null
            true
        }
    }

    override fun current(): String? = try {
        val p = player
        if (p != null && p.isPlaying) currentTitle else null
    } catch (t: Throwable) {
        null
    }
}
