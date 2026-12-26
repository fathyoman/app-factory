package com.builder.htmlapp.localbrain

import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/**
 * Checks a LiteRT-LM model file before the engine is asked to open it.
 * A .litertlm file starts with the 8 bytes "LITERTLM", three uint32 version numbers,
 * 4 bytes of padding and a uint64 header-end offset (source: LiteRT-LM schema docs).
 * Pure java.io, no Android APIs.
 */
object ModelFileCheck {
    /** Size of the pinned model on Hugging Face (BrainModelPin.BYTES), for display only. */
    /* من البصمة نفسها، مش رقم مكتوب تاني: أول ما الموديل المثبّت يتغيّر، الحجم بيتغيّر معاه
       ومفيش رقم قديم يفضل يتأكد غلط. */
    const val KNOWN_MODEL_BYTES = BrainModelPin.BYTES
    const val MIN_BYTES = 50L * 1024 * 1024
    const val MAX_BYTES = 4L * 1024 * 1024 * 1024
    private val MAGIC = "LITERTLM".toByteArray(Charsets.US_ASCII)

    data class Result(val ok: Boolean, val reason: String, val sizeBytes: Long = 0L)

    fun check(file: File): Result {
        if (!file.exists()) return Result(false, "model file not found")
        if (!file.isFile) return Result(false, "model path is not a file")
        if (!file.canRead()) return Result(false, "model file is not readable")
        // The LITERTLM header below identifies the format from the content. A name rule on top of it
        // rejected a correct file that was still called .part while it was being verified.
        val size = file.length()
        if (size < MIN_BYTES) return Result(false, "model file too small ($size bytes), probably a partial copy", size)
        if (size > MAX_BYTES) return Result(false, "model file too large ($size bytes)", size)
        return try {
            RandomAccessFile(file, "r").use { raf ->
                val head = ByteArray(32)
                raf.readFully(head)
                for (i in MAGIC.indices) {
                    if (head[i] != MAGIC[i]) return Result(false, "not a LiteRT-LM file (bad header)", size)
                }
                var headerEnd = 0L
                for (i in 0 until 8) headerEnd = headerEnd or ((head[24 + i].toLong() and 0xff) shl (8 * i))
                if (headerEnd < 32L || headerEnd > size) {
                    return Result(false, "damaged model file (header offset out of range)", size)
                }
            }
            Result(true, "ok", size)
        } catch (e: Exception) {
            Result(false, "could not read model header: ${e.javaClass.simpleName}", size)
        }
    }

    /** Streaming sha256 of a file, lowercase hex. Used to check the pinned model after it is copied in. */
    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(1 shl 20)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        val out = StringBuilder(64)
        for (byte in md.digest()) out.append("%02x".format(byte))
        return out.toString()
    }
}
