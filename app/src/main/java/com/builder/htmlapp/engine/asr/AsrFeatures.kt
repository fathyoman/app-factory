package com.builder.htmlapp.engine.asr

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Kaldi-style log-mel features for the pinned Nawah model, ported line for line from the
 * reference implementation that was run against the real ONNX graphs.
 *
 * The model card is explicit about the front end: torchaudio.compliance.kaldi.fbank(wav * 32768,
 * num_mel_bins=128, frame_length=25, frame_shift=10, window_type="povey", snip_edges=False,
 * dither=0). That means kaldi ordering (per-frame DC removal, then per-frame preemphasis, then
 * the window), the plain mel scale, and NO per-feature normalisation. Both of the first two
 * mistakes I made here, normalising per feature and scaling int16 by 32768 a second time,
 * produced zero tokens on real Arabic speech. With them removed the same audio transcribes
 * word for word.
 */
class AsrFeatures(
    private val sampleRate: Int = AsrFiles.MODEL_SAMPLE_RATE,
    val melBins: Int = MEL_BINS,
    frameLengthMs: Double = 25.0,
    frameShiftMs: Double = 10.0
) {
    companion object {
        const val MEL_BINS = 128
        const val INPUT_SCALE = 1.0 // samples arrive already at the 32768 scale (int16)
        const val PREEMPHASIS = 0.97
        const val ENERGY_FLOOR = 1e-10 // config.json energy_floor, kaldi clamps instead of adding a guard

        private fun mel(f: Double): Double = 1127.0 * ln(1.0 + f / 700.0)
        private fun hz(m: Double): Double = 700.0 * (exp(m / 1127.0) - 1.0)
    }

    private val win: Int = Math.round(frameLengthMs * sampleRate / 1000.0).toInt()
    private val hop: Int = Math.round(frameShiftMs * sampleRate / 1000.0).toInt()
    private val nfft: Int = Integer.highestOneBit(win - 1) shl 1
    private val window: DoubleArray = DoubleArray(win) { n ->
        val v = 0.5 - 0.5 * cos(2.0 * PI * n / (win - 1))
        v.pow(0.85)
    }
    private val filters: Array<DoubleArray> = buildFilters()

    private fun buildFilters(): Array<DoubleArray> {
        val bins = nfft / 2 + 1
        val edges = DoubleArray(melBins + 2) { i ->
            hz(mel(0.0) + (mel(sampleRate / 2.0) - mel(0.0)) * i / (melBins + 1))
        }
        val freqs = DoubleArray(bins) { k -> k * (sampleRate / 2.0) / (bins - 1) }
        val fb = Array(melBins) { DoubleArray(bins) }
        for (m in 0 until melBins) {
            val l = edges[m]
            val c = edges[m + 1]
            val r = edges[m + 2]
            for (k in 0 until bins) {
                val f = freqs[k]
                fb[m][k] = when {
                    f > l && f <= c -> (f - l) / (c - l)
                    f > c && f < r -> (r - f) / (r - c)
                    else -> 0.0
                }
            }
            // No Slaney area normalisation: the model card's front end is plain kaldi fbank.
        }
        return fb
    }

    /** frames x melBins, kaldi style, unnormalised. */
    fun compute(samples: ShortArray): Array<DoubleArray> {
        val x = DoubleArray(samples.size) { samples[it] * INPUT_SCALE }
        val pad = nfft / 2
        val padded = DoubleArray(x.size + 2 * pad)
        System.arraycopy(x, 0, padded, pad, x.size)

        val frames = if (padded.size >= win) 1 + (padded.size - win) / hop else 0
        val out = Array(frames) { DoubleArray(melBins) }
        val re = DoubleArray(nfft)
        val im = DoubleArray(nfft)
        val power = DoubleArray(nfft / 2 + 1)
        val frame = DoubleArray(win)
        for (t in 0 until frames) {
            var fm = 0.0
            for (i in 0 until win) {
                frame[i] = padded[t * hop + i]
                fm += frame[i]
            }
            fm /= win
            for (i in 0 until win) frame[i] -= fm
            for (i in win - 1 downTo 1) frame[i] -= PREEMPHASIS * frame[i - 1]
            for (i in 0 until nfft) {
                re[i] = if (i < win) frame[i] * window[i] else 0.0
                im[i] = 0.0
            }
            fft(re, im)
            for (k in power.indices) power[k] = re[k] * re[k] + im[k] * im[k]
            for (m in 0 until melBins) {
                var s = 0.0
                val row = filters[m]
                for (k in power.indices) s += row[k] * power[k]
                out[t][m] = ln(if (s < ENERGY_FLOOR) ENERGY_FLOOR else s)
            }
        }
        return out
    }

    /** In-place radix-2 FFT. */
    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j or bit
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2.0 * PI / len
            val wr = cos(ang)
            val wi = kotlin.math.sin(ang)
            var i = 0
            while (i < n) {
                var cr = 1.0
                var ci = 0.0
                for (k in 0 until len / 2) {
                    val ur = re[i + k]
                    val ui = im[i + k]
                    val vr = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci
                    val vi = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                    re[i + k] = ur + vr
                    im[i + k] = ui + vi
                    re[i + k + len / 2] = ur - vr
                    im[i + k + len / 2] = ui - vi
                    val ncr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = ncr
                }
                i += len
            }
            len = len shl 1
        }
    }

    /** Flattened [melBins][frames] layout the encoder expects, as float. */
    fun flatMelFirst(samples: ShortArray): FloatArray {
        val f = compute(samples)
        val frames = f.size
        val out = FloatArray(melBins * frames)
        for (t in 0 until frames) for (m in 0 until melBins) out[m * frames + t] = f[t][m].toFloat()
        return out
    }

    fun frameCount(samples: Int): Int = if (samples + nfft >= win) 1 + (samples + nfft - win) / hop else 0
}
