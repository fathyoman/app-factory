package com.builder.htmlapp.localbrain

import java.io.File
import java.io.RandomAccessFile

/**
 * Checks a GGUF file before the native engine is asked to open it, and before the app calls it ready.
 *
 * A GGUF file starts with the four ASCII bytes "GGUF" and a little-endian uint32 format version
 * (1 to 3 in current llama.cpp, 4 for the new v4 writers). Both are checked, then the exact pinned
 * size. The sha256 is checked once at install time, not on every load: hashing a 1.1 GB file at
 * startup would stall the first reply for seconds on a phone.
 */
object GgufCheck {
    const val MIN_BYTES = 100L * 1024 * 1024
    private val MAGIC = byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte())

    fun check(file: File, pin: GgufPin): ModelFileCheck.Result {
        if (!file.exists()) return ModelFileCheck.Result(false, "model file not found")
        if (!file.isFile) return ModelFileCheck.Result(false, "model path is not a file")
        if (!file.canRead()) return ModelFileCheck.Result(false, "model file is not readable")
        // Identity comes from the pin and the bytes, never from the file's name: a download is checked
        // while it is still called .part, and a name rule here rejected every correct download.
        val size = file.length()
        if (size < MIN_BYTES) return ModelFileCheck.Result(false, "model file too small ($size bytes), probably a partial copy", size)
        if (size != pin.bytes) return ModelFileCheck.Result(false, "size is $size, the pin says ${pin.bytes}", size)
        return try {
            RandomAccessFile(file, "r").use { raf ->
                val head = ByteArray(8)
                raf.readFully(head)
                for (i in MAGIC.indices) {
                    if (head[i] != MAGIC[i]) return ModelFileCheck.Result(false, "not a GGUF file (bad magic)", size)
                }
                var version = 0L
                for (i in 0 until 4) version = version or ((head[4 + i].toLong() and 0xff) shl (8 * i))
                if (version < 1L || version > 4L) return ModelFileCheck.Result(false, "unknown GGUF version $version", size)
            }
            ModelFileCheck.Result(true, "ok", size)
        } catch (e: Exception) {
            ModelFileCheck.Result(false, "could not read model header: ${e.javaClass.simpleName}", size)
        }
    }

    /** True when the bytes on disk are exactly the pinned file: size, header and sha256. */
    fun verify(file: File, pin: GgufPin): Boolean =
        check(file, pin).ok && ModelFileCheck.sha256(file).equals(pin.sha256, ignoreCase = true)
}
