package com.builder.htmlapp.share

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle

/**
 * A see-through activity whose only job is Android's own screen-capture consent dialog.
 * Android 14+ shows that dialog once per session and there is no way around it, so the
 * bubble opens this, then hands the consent to the service and disappears.
 */
class ShareConsentActivity : Activity() {

    companion object {
        private const val REQUEST_CAPTURE = 4101
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            // Android 10 is the floor: it is the first version that both has the mediaProjection
            // foreground-service type and ships an Opus encoder, and the session needs both.
            finish()
            return
        }
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_CAPTURE)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == REQUEST_CAPTURE && resultCode == RESULT_OK && data != null) {
            val i = Intent(this, FloatingShareService::class.java)
                .setAction(FloatingShareService.ACTION_SESSION_ON)
                .putExtra(FloatingShareService.EXTRA_RESULT_CODE, resultCode)
                .putExtra(FloatingShareService.EXTRA_RESULT_DATA, data)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i) else startService(i)
        }
        finish()
        super.onActivityResult(requestCode, resultCode, data)
    }
}
