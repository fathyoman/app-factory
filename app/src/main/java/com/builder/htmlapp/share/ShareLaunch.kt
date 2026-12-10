package com.builder.htmlapp.share

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/** Starting and stopping the bubble, and the two permission screens it needs. */
object ShareLaunch {

    fun canDrawOverlays(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(ctx)

    fun overlaySettings(ctx: Context): Intent =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName))

    fun start(ctx: Context) {
        val i = Intent(ctx, FloatingShareService::class.java).setAction(FloatingShareService.ACTION_START)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i) else ctx.startService(i)
    }

    fun stop(ctx: Context) {
        ctx.stopService(Intent(ctx, FloatingShareService::class.java))
    }

    /** True when the mic is already granted, so the session can use it silently. */
    fun hasMic(ctx: Context): Boolean =
        ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED

    fun requestMic(activity: Activity, requestCode: Int) {
        if (hasMic(activity)) return
        activity.requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), requestCode)
    }
}
