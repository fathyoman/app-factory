package com.builder.htmlapp.nativeui

import android.media.audiofx.Visualizer
import android.os.Handler
import android.os.Looper
import kotlin.math.sqrt

/** مصدر مستوى الفك: بيتفتح مع الكلام ويتقفل بعده. */
interface JawSource {
    fun start(): Boolean
    fun stop()
}

/**
 * الفك من الصوت اللي بيتنطق فعلًا — مش من لوب جاهز.
 *
 * الطريقين:
 *  - [AudioJawDriver]: يقيس RMS من [Visualizer] على جلسة صوت محرك أندرويد. بيشتغل لما المحرك يعلن
 *    جلسته.
 *  - [PcmJawDriver]: بيسأل مصدر جاهز كل ٣٣ مللي. ده اللي بيستخدم مع الصوت المصري: المحرك بيرسم
 *    الـAudioTrack بنفسه ومش بيعلن جلسة، فـNativeArz بيحسب المستوى من الـPCM اللي بيتشغّل.
 *
 * التنعيم واحد في الاتنين: هجوم أسرع من الإفلات، فالكلمة تفتح والسكتة تقفل بهدوء.
 */
class AudioJawDriver(private val sessionId: Int, private val onLevel: (Float) -> Unit) : JawSource {

    private val main = Handler(Looper.getMainLooper())
    private var visualizer: Visualizer? = null
    private var running = false
    private var smoothed = 0f

    override fun start(): Boolean {
        if (running) return true
        if (sessionId <= 0) return false
        val v = try { Visualizer(sessionId) } catch (_: Throwable) { return false }
        val ok = try {
            v.captureSize = Visualizer.getCaptureSizeRange()[0]
            v.setDataCaptureListener(
                object : Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(vz: Visualizer?, waveform: ByteArray?, rate: Int) {
                        if (waveform == null || waveform.isEmpty()) return
                        var sum = 0.0
                        for (b in waveform) {
                            val x = (b.toInt() and 0xFF) - 128
                            sum += (x * x).toDouble()
                        }
                        push((sqrt(sum / waveform.size) / 128.0).toFloat())
                    }

                    override fun onFftDataCapture(vz: Visualizer?, fft: ByteArray?, rate: Int) { }
                },
                Visualizer.getMaxCaptureRate() / 2,
                true,
                false
            )
            v.enabled = true
            true
        } catch (_: Throwable) {
            false
        }
        if (!ok) {
            try { v.release() } catch (_: Throwable) { }
            return false
        }
        visualizer = v
        running = true
        return true
    }

    private fun push(rms: Float) {
        val target = (rms * 2.2f).coerceIn(0f, 1f)
        smoothed += (target - smoothed) * (if (target > smoothed) 0.55f else 0.25f)
        val out = if (smoothed < 0.03f) 0f else smoothed
        main.post { onLevel(out) }
    }

    override fun stop() {
        running = false
        smoothed = 0f
        try { visualizer?.enabled = false } catch (_: Throwable) { }
        try { visualizer?.release() } catch (_: Throwable) { }
        visualizer = null
        main.post { onLevel(0f) }
    }
}

/** الفك من مستوى جاهز بيتقرا كل ٣٣ مللي (الصوت المصري: NativeArz). */
class PcmJawDriver(private val source: () -> Float, private val onLevel: (Float) -> Unit) : JawSource {

    private val main = Handler(Looper.getMainLooper())
    private var running = false
    private var smoothed = 0f

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            val target = try { source().coerceIn(0f, 1f) } catch (_: Throwable) { 0f }
            smoothed += (target - smoothed) * (if (target > smoothed) 0.6f else 0.3f)
            onLevel(if (smoothed < 0.03f) 0f else smoothed)
            main.postDelayed(this, 33L)
        }
    }

    override fun start(): Boolean {
        if (running) return true
        running = true
        main.post(tick)
        return true
    }

    override fun stop() {
        running = false
        smoothed = 0f
        main.removeCallbacks(tick)
        onLevel(0f)
    }
}
