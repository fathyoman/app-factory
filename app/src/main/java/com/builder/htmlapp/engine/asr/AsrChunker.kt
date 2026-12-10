package com.builder.htmlapp.engine.asr

/**
 * Cuts a recording into model-sized windows and puts the texts back together.
 *
 * Why this exists: the int8 model was measured at about 14 MB of extra peak RAM per second of
 * audio, so one 60 s pass needs roughly a gigabyte and gets killed on a 2 GB phone. Fifteen
 * seconds stays near 300 MB. [NovaAsr.transcribe] runs every recording through here, so a
 * caller cannot hand the recogniser a whole minute by forgetting to split it.
 *
 * Pure Kotlin on purpose: no Android types, so the window arithmetic and the stitch are
 * JVM-tested rather than trusted.
 */
object AsrChunker {

    /** Half-open sample range [startSample, endSample). */
    data class Window(val startSample: Int, val endSample: Int) {
        val count: Int get() = endSample - startSample
    }

    fun maxSamples(sampleRate: Int): Int = AsrFiles.MAX_WINDOW_SECONDS * sampleRate

    fun overlapSamples(sampleRate: Int): Int = AsrFiles.WINDOW_OVERLAP_SECONDS * sampleRate

    /**
     * Windows of at most [maxSamples]. Consecutive windows share [overlapSamples] so a word cut
     * by a boundary is still heard whole on one side of it. A tail shorter than the overlap
     * becomes one full-length final window instead of a sliver: it starts further back, which
     * only adds overlap, and no window ever exceeds the limit.
     */
    fun windows(totalSamples: Int, sampleRate: Int): List<Window> {
        if (totalSamples <= 0 || sampleRate <= 0) return emptyList()
        val max = maxSamples(sampleRate)
        if (max <= 0) return emptyList()
        val overlap = overlapSamples(sampleRate).coerceIn(0, max / 2)
        if (totalSamples <= max) return listOf(Window(0, totalSamples))

        val out = ArrayList<Window>()
        var start = 0
        while (start < totalSamples) {
            val end = minOf(start + max, totalSamples)
            val remaining = totalSamples - end
            if (remaining in 1..overlap && out.isNotEmpty()) {
                // Too short to say anything on its own: take one full window ending at the end.
                // Only when a window before it already covers the start, which it always does
                // once out is non-empty.
                out.add(Window(totalSamples - max, totalSamples))
                break
            }
            out.add(Window(start, end))
            if (end >= totalSamples) break
            val next = end - overlap
            start = if (next > start) next else end
        }
        return out
    }

    /**
     * Brings the caller's audio to the rate the model was trained on.
     *
     * The mic records at 48 kHz; the model wants 16 kHz. Handing 48 kHz samples straight in is
     * not an error the model reports, it just transcribes noise, so the conversion happens here
     * rather than in every caller. Downsampling averages each output sample's source span, which
     * is a box filter: crude, but it is a real low pass rather than dropping two samples in
     * three and aliasing the top octave into the speech band. Upsampling is left alone because
     * nothing in the app records below the model rate.
     */
    fun resample(samples: ShortArray, fromRate: Int, toRate: Int): ShortArray {
        if (samples.isEmpty() || fromRate <= 0 || toRate <= 0 || fromRate == toRate) return samples
        if (toRate > fromRate) return samples
        val outLen = (samples.size.toLong() * toRate / fromRate).toInt()
        if (outLen <= 0) return ShortArray(0)
        val out = ShortArray(outLen)
        val step = fromRate.toDouble() / toRate
        for (i in 0 until outLen) {
            val from = (i * step).toInt().coerceIn(0, samples.size)
            val to = ((i + 1) * step).toInt().coerceIn(from, samples.size)
            var sum = 0L
            var n = 0
            for (j in from until to) {
                sum += samples[j]
                n++
            }
            out[i] = if (n == 0) 0 else (sum / n).toInt().toShort()
        }
        return out
    }

    /**
     * Joins per-window texts, dropping the words a window repeats from the one before it.
     * Best effort: the match is exact word equality over at most [maxOverlapWords] words, which
     * is what the overlap produces in practice. The per-window texts stay on the transcript so a
     * ragged join can be seen instead of guessed at.
     */
    fun stitch(parts: List<String>, maxOverlapWords: Int = AsrFiles.MAX_STITCH_WORDS): String {
        val out = ArrayList<String>()
        for (part in parts) {
            val words = part.trim().split(WHITESPACE).filter { it.isNotEmpty() }
            if (words.isEmpty()) continue
            if (out.isEmpty()) {
                out.addAll(words)
                continue
            }
            val limit = minOf(maxOverlapWords, out.size, words.size)
            var drop = 0
            for (k in limit downTo 1) {
                var same = true
                for (i in 0 until k) {
                    if (out[out.size - k + i] != words[i]) {
                        same = false
                        break
                    }
                }
                if (same) {
                    drop = k
                    break
                }
            }
            for (i in drop until words.size) out.add(words[i])
        }
        return out.joinToString(" ")
    }

    private val WHITESPACE = Regex("\\s+")
}
