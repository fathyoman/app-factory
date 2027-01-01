package com.builder.htmlapp.nativeui

import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.builder.htmlapp.access.Labs

/**
 * [NativeControlSkills.Control] فوق شاشات النظام و[Labs] الموجودين في التطبيق.
 *
 * شاشات النظام بتتفتح بـIntent — لو مفيش شاشة تستقبلها، بنرجّع false بدل ما نقول «فتحت».
 */
class AndroidControl(private val ctx: Context) : NativeControlSkills.Control {

    private fun open(action: String): Boolean = try {
        val i = Intent(action)
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (i.resolveActivity(ctx.packageManager) == null) false
        else {
            ctx.startActivity(i)
            true
        }
    } catch (t: Throwable) {
        false
    }

    override fun openDevOptions(): Boolean = open(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)

    override fun openNotifAccess(): Boolean = open(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)

    override fun labsList(): String = try {
        Labs.json()
    } catch (t: Throwable) {
        ""
    }

    override fun labsRun(id: String, arg: String): String = try {
        Labs.run(ctx.applicationContext, id, arg)
    } catch (t: Throwable) {
        "الأداة وقعت: " + (t.message ?: t.javaClass.simpleName)
    }

    override fun labsUndo(id: String, arg: String): String = try {
        Labs.undo(ctx.applicationContext, id, arg)
    } catch (t: Throwable) {
        "التراجع وقع: " + (t.message ?: t.javaClass.simpleName)
    }
}
