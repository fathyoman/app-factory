package com.builder.htmlapp.share

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle

/**
 * A see-through activity whose only job is the two consents a session needs: the microphone, which
 * Android asks once and remembers, and the screen capture, which Android 14+ asks once per session
 * and cannot be avoided. The bubble opens this, then hands the consent to the service and disappears.
 */
class ShareConsentActivity : Activity() {

    companion object {
        private const val REQUEST_CAPTURE = 4101
        private const val REQUEST_MIC = 4102
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            // Android 10 is the floor: it is the first version that both has the mediaProjection
            // foreground-service type and ships an Opus encoder, and the session needs both.
            finish()
            return
        }
        // The microphone comes first: the session declares it as a foreground-service type, and
        // without the grant Android 14 stops the service the moment the session starts.
        if (!ShareLaunch.hasMic(this)) {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), REQUEST_MIC)
            return
        }
        askForScreen()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        // A refusal is not a reason to stop: the session runs with the screen only, and the service
        // says which part is missing.
        if (requestCode == REQUEST_MIC) askForScreen()
    }

    private fun askForScreen() {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        try {
            startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_CAPTURE)
        } catch (t: Throwable) {
            finish()
        }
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
