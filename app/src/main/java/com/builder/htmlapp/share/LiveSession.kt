package com.builder.htmlapp.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import com.builder.htmlapp.share.core.FrameSignature
import com.builder.htmlapp.share.core.LiveGate
import java.io.ByteArrayOutputStream

/**
 * Screen half of a live session: MediaProjection frames, a fingerprint of each frame,
 * and a JPEG out only when [LiveGate] says the screen really changed.
 *
 * Frames arrive at the display's refresh rate; they are only inspected every
 * [MIN_CAPTURE_GAP_MS] so a still screen costs almost no CPU.
 */
class LiveSession(
    private val ctx: Context,
    private val projection: MediaProjection,
    private val width: Int,
    private val height: Int,
    private val densityDpi: Int,
    private val onFrame: (ByteArray, String) -> Unit,
    private val onError: (String) -> Unit = {}
) {

    companion object {
        const val MIN_CAPTURE_GAP_MS = 500L
        private const val GRID_W = 16
        private const val GRID_H = 28
        private const val SIGNATURE_W = 160
        private const val SIGNATURE_H = 280
        private const val JPEG_WIDTH = 720
        private const val JPEG_QUALITY = 65
    }

    private val gate = LiveGate()
    private val thread = HandlerThread("nova-live")
    private var handler: Handler? = null
    private var reader: ImageReader? = null
    private var display: VirtualDisplay? = null
    private var lastSentAt: Long? = null
    private var lastSentSig: FrameSignature? = null
    private var lastInspectedAt = 0L
    @Volatile private var paused = false
    @Volatile private var stopped = false

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            stop()
        }
    }

    fun start(): Boolean {
        return try {
            thread.start()
            val h = Handler(thread.looper)
            handler = h
            val r = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            reader = r
            r.setOnImageAvailableListener({ source ->
                val image = try {
                    source.acquireLatestImage()
                } catch (_: Exception) {
                    null
                }
                if (image != null) handleImage(image)
            }, h)
            projection.registerCallback(projectionCallback, h)
            display = projection.createVirtualDisplay(
                "nova-share", width, height, densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, h
            )
            true
        } catch (e: Exception) {
            // start() may have allocated the reader or registered the projection callback before
            // a later step failed. Run the same idempotent cleanup path so a failed Live start
            // cannot leave the screen-capture resources held.
            stop()
            try { onError("screen: " + e.javaClass.simpleName) } catch (_: Exception) {}
            false
        }
    }

    fun setPaused(value: Boolean) {
        paused = value
    }

    @Synchronized
    fun stop() {
        if (stopped) return
        stopped = true

        // One failing cleanup must not skip the remaining resources. MediaProjection and the
        // ImageReader can already be stopped by Android when the user revokes screen capture.
        try { reader?.setOnImageAvailableListener(null, null) } catch (_: Exception) {}
        try { display?.release() } catch (_: Exception) {}
        try { reader?.close() } catch (_: Exception) {}
        try { projection.unregisterCallback(projectionCallback) } catch (_: Exception) {}
        try { projection.stop() } catch (_: Exception) {}

        display = null
        reader = null
        handler = null
        try { thread.quitSafely() } catch (_: Exception) {}
    }

    private fun handleImage(image: Image) {
        try {
            val now = SystemClock.uptimeMillis()
            if (now - lastInspectedAt < MIN_CAPTURE_GAP_MS) return
            lastInspectedAt = now
            val bmp = toBitmap(image) ?: return
            try {
                val sig = signatureOf(bmp)
                val decision = gate.decide(sig, now, lastSentAt, lastSentSig, paused)
                if (decision is LiveGate.Decision.Send) {
                    val jpeg = jpegOf(bmp)
                    if (jpeg != null) {
                        lastSentAt = now
                        lastSentSig = sig
                        onFrame(jpeg, caption(decision))
                    }
                }
            } finally {
                bmp.recycle()
            }
        } catch (_: Exception) {
        } finally {
            image.close()
        }
    }

    private fun caption(send: LiveGate.Decision.Send): String = when (send.band) {
        LiveGate.Band.TOP -> "اتغير فوق"
        LiveGate.Band.MIDDLE -> "اتغير في النص"
        LiveGate.Band.BOTTOM -> "اتغير تحت"
        LiveGate.Band.FULL -> "الشاشة اتغيرت"
    }

    private fun toBitmap(image: Image): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        if (pixelStride != 4 || rowStride <= 0) return null
        val padded = try {
            Bitmap.createBitmap(rowStride / pixelStride, image.height, Bitmap.Config.ARGB_8888)
        } catch (_: Exception) {
            return null
        }
        padded.copyPixelsFromBuffer(plane.buffer)
        val cropped = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
        padded.recycle()
        return cropped
    }

    private fun signatureOf(bmp: Bitmap): FrameSignature {
        val small = Bitmap.createScaledBitmap(bmp, SIGNATURE_W, SIGNATURE_H, false)
        val pixels = IntArray(SIGNATURE_W * SIGNATURE_H)
        small.getPixels(pixels, 0, SIGNATURE_W, 0, 0, SIGNATURE_W, SIGNATURE_H)
        small.recycle()
        val gray = IntArray(pixels.size)
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            gray[i] = (r * 299 + g * 587 + b * 114) / 1000
        }
        return FrameSignature.fromGray(gray, SIGNATURE_W, SIGNATURE_H, GRID_W, GRID_H)
    }

    private fun jpegOf(bmp: Bitmap): ByteArray? {
        val w = minOf(JPEG_WIDTH, bmp.width)
        val h = (bmp.height.toLong() * w / bmp.width).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(bmp, w, h, true)
        val out = ByteArrayOutputStream()
        val ok = scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        if (scaled !== bmp) scaled.recycle()
        return if (ok) out.toByteArray() else null
    }
}
