// Run the app's own recogniser (NawahAsr + AsrFeatures + AsrChunker, unchanged) on real speech
// files outside Android, and print how much of each sentence came back.
//
// Usage: qa/asr/run-asr.sh <dir-with-wavs> [model-dir]
// Each wav may sit next to a .txt with the same name holding the reference sentence.
package com.builder.htmlapp.share

import com.builder.htmlapp.engine.asr.AsrChunker
import com.builder.htmlapp.engine.asr.AsrFiles
import java.io.File

private fun readWav(f: File): ShortArray {
    val bytes = f.readBytes()
    var i = 12
    var dataOffset = -1
    var dataLen = 0
    var sampleRate = 0
    while (i + 8 <= bytes.size) {
        val id = String(bytes, i, 4, Charsets.US_ASCII)
        val size = ((bytes[i + 4].toInt() and 0xFF) or ((bytes[i + 5].toInt() and 0xFF) shl 8) or
            ((bytes[i + 6].toInt() and 0xFF) shl 16) or ((bytes[i + 7].toInt() and 0xFF) shl 24))
        when (id) {
            "fmt " -> sampleRate = ((bytes[i + 12].toInt() and 0xFF) or ((bytes[i + 13].toInt() and 0xFF) shl 8) or
                ((bytes[i + 14].toInt() and 0xFF) shl 16) or ((bytes[i + 15].toInt() and 0xFF) shl 24))
            "data" -> {
                dataOffset = i + 8
                dataLen = minOf(size, bytes.size - dataOffset)
            }
        }
        i += 8 + size + (size and 1)
    }
    require(dataOffset > 0) { "no data chunk in ${f.name}" }
    val n = dataLen / 2
    val out = ShortArray(n)
    for (k in 0 until n) {
        val lo = bytes[dataOffset + 2 * k].toInt() and 0xFF
        val hi = bytes[dataOffset + 2 * k + 1].toInt()
        out[k] = ((hi shl 8) or lo).toShort()
    }
    if (sampleRate != AsrFiles.MODEL_SAMPLE_RATE) {
        return AsrChunker.resample(out, sampleRate, AsrFiles.MODEL_SAMPLE_RATE)
    }
    return out
}

/** Letters and digits only, so diacritics and punctuation do not count as a mishearing. */
private fun flat(s: String): String = s.filter { it.isLetterOrDigit() }

private fun cer(ref: String, hyp: String): Double {
    val a = flat(ref)
    val b = flat(hyp)
    if (a.isEmpty()) return if (b.isEmpty()) 0.0 else 1.0
    val prev = IntArray(b.length + 1) { it }
    val cur = IntArray(b.length + 1)
    for (i in 1..a.length) {
        cur[0] = i
        for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
        }
        System.arraycopy(cur, 0, prev, 0, cur.size)
    }
    return prev[b.length].toDouble() / a.length
}

fun main(args: Array<String>) {
    require(args.isNotEmpty()) { "usage: AsrRun <dir-with-wavs> [model-dir]" }
    val dir = File(args[0])
    val modelDir = File(if (args.size > 1) args[1] else "/downloads/asr-model")
    val asr = NawahAsr(null, modelDir)
    require(asr.isReady()) { "model not ready in ${modelDir.path}" }
    val wavs = dir.listFiles { f -> f.name.endsWith(".wav") }?.sortedBy { it.name } ?: emptyList()
    require(wavs.isNotEmpty()) { "no wav files in ${dir.path}" }
    val useAgc = args.size > 2 && args[2] == "agc"
    var firstTime = 0
    var total = 0
    var cerSum = 0.0
    var wordsRef = 0
    var wordsWrong = 0
    for (w in wavs) {
        var samples = readWav(w)
        if (useAgc) samples = com.builder.htmlapp.voice.VoiceAgc.normalize(samples)
        val t = asr.transcribe(samples, AsrFiles.MODEL_SAMPLE_RATE)
        val hyp = t?.text ?: ""
        val refFile = File(w.parentFile, w.nameWithoutExtension + ".txt")
        val ref = if (refFile.isFile) refFile.readText().trim() else ""
        val e = if (ref.isEmpty()) 0.0 else cer(ref, hyp)
        total++
        if (ref.isNotEmpty() && e <= 0.15) firstTime++
        cerSum += e
        val refWords = ref.split(" ").filter { it.isNotBlank() }.size
        wordsRef += refWords
        wordsWrong += Math.round(e * refWords).toInt()
        println("${w.name}  cer=${String.format(java.util.Locale.US, "%.2f", e)}  conf=${String.format(java.util.Locale.US, "%.2f", t?.confidence ?: 0.0)}")
        println("   ref: $ref")
        println("   hyp: $hyp")
    }
    println("----")
    println("clips=$total  understood_first_time(cer<=0.15)=$firstTime  mean_cer=${String.format(java.util.Locale.US, "%.3f", cerSum / total)}")
}
