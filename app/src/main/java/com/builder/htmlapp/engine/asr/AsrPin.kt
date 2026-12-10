package com.builder.htmlapp.engine.asr

import java.io.File
import java.security.MessageDigest

enum class HashAlgo { SHA256, GIT_SHA1 }

/**
 * One file of the speech model, pinned. Big files are LFS objects and carry a sha256; the two
 * small JSON files are plain git blobs and carry the git sha1 the Hub API reports for them.
 * Mixing the two up makes verification fail forever, so the algorithm is part of the pin.
 */
data class AsrFile(val name: String, val bytes: Long, val hash: String, val algo: HashAlgo)

/**
 * The pinned model, exactly as the Hub API returned it on 2026-12-10.
 * Parakeet-style ONNX needs encoder + decoder + joiner + tokenizer + config. The 240 MB fp32
 * encoder is deliberately absent: only the int8 encoder was measured.
 */
object AsrFiles {
    const val REPO = "oddadmix/Nawah-ASR-60M-Max-Arabic-ONNX"
    const val REVISION = "1fefe017350e857c7d2449f9c9b4547a0e49f72c"
    const val HOST = "huggingface.co"

    val files: List<AsrFile> = listOf(
        AsrFile("encoder.int8.onnx", 61_802_504L, "6d7844faf7f1258ff40e9dd56702255d14d31e8a83cdf0b008efa200f54ff0cb", HashAlgo.SHA256),
        AsrFile("decoder.onnx", 8_381_676L, "2d9c052cb356b92f934b59c7c3d2f1a21fb90ba22133964b92ca1665ded1ccd7", HashAlgo.SHA256),
        AsrFile("joiner.onnx", 1_585_012L, "8299c4e9c09268a4917f136579f77d4d55b8eda8a1d94eaa592bb1cf58127e40", HashAlgo.SHA256),
        AsrFile("tokenizer_bpe1024.json", 51_514L, "1d55dd1388634a71e174e28687e65abf13a877d8", HashAlgo.GIT_SHA1),
        AsrFile("config.json", 9_689L, "c270ff442ccfef98443a7eea6937e7d9c5be6cd3", HashAlgo.GIT_SHA1)
    )

    /** The fp32 encoder exists on the Hub and must never be fetched. */
    const val FP32_ENCODER = "encoder.onnx"

    /**
     * Longest stretch of audio handed to the model in one pass.
     *
     * Measured on Nawah-1.1 int8 over a 128 s Egyptian recording: 10 s chunks gave 36.7 percent
     * word error, 15 s 35.7, 20 s 33.1, 30 s 31.2, and the whole file 31.2 but with 1043 MB of
     * working memory. 20 s costs 1.9 points against the whole file and needs 464 MB, which is
     * what fits on a 2 GB phone next to the app and the OS. Peak RAM climbs about 14 MB per
     * second of audio (3 s -> 214 MB, 10 s -> 287 MB, 28 s -> 560 MB), so a full minute is
     * around a gigabyte and dies there. Decode cost is not the problem (28 s decodes in 0.46 s);
     * memory is. Enforced inside NovaAsr.transcribe and by AsrBridge's live cuts.
     */
    const val MAX_WINDOW_SECONDS = 20

    /**
     * What the model expects. The mic records at 48 kHz, so NovaAsr.transcribe converts; a
     * caller that hands over 48 kHz audio must not end up feeding 3x the samples to a model
     * trained on 16 kHz.
     */
    const val MODEL_SAMPLE_RATE = 16_000

    /** Re-sent on both sides of every cut, so a word split by the cut is still heard whole. */
    const val WINDOW_OVERLAP_SECONDS = 1

    /** Words at a boundary that may be dropped as the overlap's duplicate. */
    const val MAX_STITCH_WORDS = 4

    val totalBytes: Long = files.sumOf { it.bytes }

    fun url(f: AsrFile): String = "https://$HOST/$REPO/resolve/$REVISION/${f.name}"

    /** True when a name may be downloaded: in the pin list and not the fp32 encoder. */
    fun allowed(name: String): Boolean = name != FP32_ENCODER && files.any { it.name == name }
}

/** Byte-level checks, kept here so both the downloader and the tests use one implementation. */
object HashCheck {

    fun sha256(file: File): String = digest(file, "SHA-256")

    /** git's own blob id: sha1 over "blob <len>\0" + content. */
    fun gitSha1(file: File): String {
        val md = MessageDigest.getInstance("SHA-1")
        md.update("blob ${file.length()}\u0000".toByteArray(Charsets.UTF_8))
        file.inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return hex(md.digest())
    }

    fun matches(file: File, pin: AsrFile): Boolean {
        if (!file.isFile || file.length() != pin.bytes) return false
        val actual = if (pin.algo == HashAlgo.SHA256) sha256(file) else gitSha1(file)
        return actual.equals(pin.hash, ignoreCase = true)
    }

    private fun digest(file: File, algorithm: String): String {
        val md = MessageDigest.getInstance(algorithm)
        file.inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return hex(md.digest())
    }

    private fun hex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            if (v < 16) sb.append('0')
            sb.append(Integer.toHexString(v))
        }
        return sb.toString()
    }
}
