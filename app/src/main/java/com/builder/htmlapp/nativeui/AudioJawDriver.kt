package com.builder.htmlapp.nativeui

import android.media.audiofx.Visualizer
import android.os.Handler
import android.os.Looper
import kotlin.math.sqrt

/**
 * مستوى فتح الفك من الصوت اللي بيتنطق فعلًا، مش من لوب جاهز.
 *
 * بيقيس RMS من [Visualizer] على جلسة الصوت بتاعة النطق، وبينعّم القراءة بهجوم سريع وإفلات أبطأ
 * (زي أي ميك درايفر)، فالفك بيتحرك مع المقاطع: كلمة تفتح، سكتة تقفل.
 *
 * لو الجلسة مش متاحة (محرك نطق مخصص مش بيعلن جلسته) بيرجع false من [start]، والوحش بيرجع للوب
 * الـWebP العادي — مفيش كراش ومفيش صوت مكسور.
 */
class AudioJawDriver(private val sessionId: Int, private val onLevel: (Float) -> Unit) {

    private val main = Handler(Looper.getMainLooper())
    private var visualizer: Visualizer? = null
    private var running = false
    private var smoothed = 0f

    fun start(): Boolean {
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

    /** تنعيم: الهجوم أسرع من الإفلات، عشان الفم يفتح مع أول المقاطع ويقفل بهدوء. */
    private fun push(rms: Float) {
        val target = (rms * 2.2f).coerceIn(0f, 1f)
        smoothed += (target - smoothed) * (if (target > smoothed) 0.55f else 0.25f)
        val out = if (smoothed < 0.03f) 0f else smoothed
        main.post { onLevel(out) }
    }

    fun stop() {
        running = false
        smoothed = 0f
        try { visualizer?.enabled = false } catch (_: Throwable) { }
        try { visualizer?.release() } catch (_: Throwable) { }
        visualizer = null
        main.post { onLevel(0f) }
    }
}
