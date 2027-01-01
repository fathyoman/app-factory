package com.builder.htmlapp.nativeui

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri

/**
 * [NativeSystemSkills.Sys] فوق أندرويد: مستوى صوت الميديا، وفتح لينك في المتصفح.
 *
 * مستوى الصوت بيتقرا من النظام بعد الكتابة (`getStreamVolume`) — ده الدليل، مش نيّة الأمر.
 */
class AndroidSystem(private val ctx: Context) : NativeSystemSkills.Sys {

    private fun am(): AudioManager? = try {
        ctx.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    } catch (t: Throwable) {
        null
    }

    override fun volume(): Int? = try {
        am()?.getStreamVolume(AudioManager.STREAM_MUSIC)
    } catch (t: Throwable) {
        null
    }

    override fun maxVolume(): Int? = try {
        am()?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    } catch (t: Throwable) {
        null
    }

    override fun setVolume(level: Int): Int? {
        return try {
            val a = am() ?: return null
            a.setStreamVolume(AudioManager.STREAM_MUSIC, level, 0)
            a.getStreamVolume(AudioManager.STREAM_MUSIC)
        } catch (t: Throwable) {
            null
        }
    }

    override fun openLink(url: String): Boolean = try {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.applicationContext.startActivity(i)
        true
    } catch (t: Throwable) {
        false
    }
}
