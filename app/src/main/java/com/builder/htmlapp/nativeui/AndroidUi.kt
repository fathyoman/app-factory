package com.builder.htmlapp.nativeui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.widget.Toast

/**
 * [NativeDeviceSkills.Ui] على أندرويد: الحافظة، شاشة المشاركة، التنبيه القصير، والشبكة.
 *
 * كل دالة بترجّع دليل حقيقي: النسخ بيرجّع `hasPrimaryClip` بعد الكتابة، والمشاركة بترجّع
 * نجاح لو الـchooser اتفتح فعلًا، والشبكة بترجّع null لو مش قادر يعرف (مش false).
 */
class AndroidUi(private val ctx: Context) : NativeDeviceSkills.Ui {

    override fun copy(text: String): Boolean = try {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Nova", text))
        cm.hasPrimaryClip()
    } catch (t: Throwable) {
        false
    }

    override fun share(text: String): Boolean = try {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(send, "مشاركة").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(chooser)
        true
    } catch (t: Throwable) {
        false
    }

    override fun toast(text: String): Boolean = try {
        Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show()
        true
    } catch (t: Throwable) {
        false
    }

    override fun online(): Boolean? {
        return try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (t: Throwable) {
            null
        }
    }
}
