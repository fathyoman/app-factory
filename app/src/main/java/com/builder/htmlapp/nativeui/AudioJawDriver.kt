package com.builder.htmlapp.nativeui

import android.media.audiofx.Visualizer
import android.os.Handler
import android.os.Looper
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt

/** مصدر شكل الفك: بيتفتح مع الكلام ويتقفل بعده. */
interface JawSource {
    fun start(): Boolean
    fun stop()
}

/**
 * الفك من الصوت اللي بيتنطق فعلًا — مش من لوب جاهز.
 *
 * الطريقين:
 *  - [AudioJawDriver]: مستوى من RMS وبريق من طيف الـFFT على جلسة صوت محرك أندرويد. بيشتغل لما
 *    المحرك يعلن جلسته، وده المسار اللي فيه طيف حقيقي.
 *  - [PcmJawDriver]: بيسأل مصدر جاهز كل ٣٣ مللي. ده اللي بيستخدم مع الصوت المصري: المحرك بيرسم
 *    الـAudioTrack بنفسه ومش بيعلن جلسة، فـNativeArz بيحسب المستوى والبريق من الـPCM اللي
 *    بيتشغّل، والاتنين بيوصلوا هنا.
 *
 * التنعيم واحد في الاتنين: هجوم أسرع من الإفلات، فالكلمة تفتح والسكتة تقفل بهدوء.
 */
class AudioJawDriver(private val sessionId: Int, private val onShape: (MouthShape) -> Unit) : JawSource {

    private val main = Handler(Looper.getMainLooper())
    private val tracker = ShapeTracker()
    private var visualizer: Visualizer? = null
    private var running = false
    private var level = 0f
    private var bright = 0.45f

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
                        level = (sqrt(sum / waveform.size) / 128.0).toFloat()
                        push()
                    }

                    /**
                     * البريق من الطيف: نسبة الطاقة في التلت الأعلى للترددات. الفتحة العالية (إيه)
                     * طاقتها فوق، والمدوّرة (أو) تحت، فالنسبة دي بتقول شكل الفم.
                     */
                    override fun onFftDataCapture(vz: Visualizer?, fft: ByteArray?, rate: Int) {
                        if (fft == null || fft.size < 8) return
                        val bins = fft.size / 2
                        var low = 0.0
                        var all = 0.0
                        for (i in 1 until bins) {
                            val db = fft[2 * i].toInt()
                            val mag = 10.0.pow(db / 20.0)
                            all += mag
                            if (i < bins / 3) low += mag
                        }
                        if (all > 0.0) {
                            bright = (1.0 - low / all).toFloat()
                            push()
                        }
                    }
                },
                Visualizer.getMaxCaptureRate() / 2,
                true,
                true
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

    private fun push() {
        val target = (level * 2.2f).coerceIn(0f, 1f)
        val shape = tracker.push(target, bright)
        main.post { onShape(shape) }
    }

    override fun stop() {
        running = false
        tracker.reset()
        try { visualizer?.enabled = false } catch (_: Throwable) { }
        try { visualizer?.release() } catch (_: Throwable) { }
        visualizer = null
        main.post { onShape(MouthShape()) }
    }
}

/** الفك من مستوى وبريق جاهزين بيتقروا كل ٣٣ مللي (الصوت المصري: NativeArz). */
class PcmJawDriver(
    private val level: () -> Float,
    private val brightness: () -> Float,
    private val onShape: (MouthShape) -> Unit
) : JawSource {

    private val main = Handler(Looper.getMainLooper())
    private val tracker = ShapeTracker()
    private var running = false

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            val lv = try { level().coerceIn(0f, 1f) } catch (_: Throwable) { 0f }
            val br = try { brightness().coerceIn(0f, 1f) } catch (_: Throwable) { 0.45f }
            val shape = tracker.push(lv, br)
            onShape(shape)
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
        tracker.reset()
        main.removeCallbacks(tick)
        onShape(MouthShape())
    }
}
