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
 *
 * [check] answers "may this file be opened". [structure] answers a harder question: is the header
 * whole, does it carry the tensors it declares, and does it account for the bytes the file has. A
 * size and a magic number are not proof that a download finished; walking the tensor list and reading
 * the last byte of the file is.
 */
object GgufCheck {
    const val MIN_BYTES = 100L * 1024 * 1024
    private val MAGIC = byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte())

    /** What the header itself says, and whether the file it sits in is accounted for. */
    data class Structure(
        val complete: Boolean,
        val reason: String,
        val tensorsDeclared: Long,
        val tensorsWalked: Long,
        val dataStart: Long,
        val lastTensorEnd: Long
    )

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

    /** [check] plus a walked header: the file the tier decision treats as certainly complete. */
    fun complete(file: File, pin: GgufPin): Boolean = check(file, pin).ok && structure(file).complete

    private val cache = java.util.concurrent.ConcurrentHashMap<String, Structure>()

    /**
     * Walks the whole header: the tensor count it declares, every tensor it actually carries, and
     * whether the last tensor's data ends inside the file. Then reads the last bytes, so a file that
     * cannot be read to its end is not called complete.
     *
     * What it does not do: re-hash the middle of the file. A file can be structurally whole and still
     * hold a corrupt block; that is what the sha256 at install time is for.
     */
    fun structure(file: File): Structure {
        if (!file.isFile) return Structure(false, "model file not found", 0, 0, 0, 0)
        val key = file.absolutePath + "|" + file.length() + "|" + file.lastModified()
        cache[key]?.let { return it }
        /* ٣١ ديسمبر: الرفض المؤقت مايتخزّنش. قراءة الهيدر ممكن تفشل مرة (IO بطيء على eMMC، أو
           الملف بيتقرا في نفس اللحظة)، ولو خزّنّا الفشل كان الملف بيفضل «مش مكتمل» للأبد،
           و`chosen` كان بينزل لتير تاني و`manager` بيفرّغ محرك سليم ويعيد التحميل. */
        val answer = try { walk(file) } catch (t: Throwable) {
            return Structure(false, "header could not be walked: " + t.javaClass.simpleName, 0, 0, 0, 0)
        }
        if (answer.complete) {
            if (cache.size > 64) cache.clear()
            cache[key] = answer
        }
        return answer
    }

    private fun walk(file: File): Structure {
        val total = file.length()
        val bytes = java.io.BufferedInputStream(java.io.FileInputStream(file), 1 shl 16)
        val r = Reader(bytes)
        var tensors = 0L
        var walked = 0L
        var dataStart = 0L
        try {
            val magic = ByteArray(4)
            r.fully(magic)
            for (i in MAGIC.indices) if (magic[i] != MAGIC[i]) return Structure(false, "not a GGUF file (bad magic)", 0, 0, 0, 0)
            val version = r.u32()
            if (version < 1L || version > 4L) return Structure(false, "unknown GGUF version $version", 0, 0, 0, 0)
            val wide = version >= 2L
            tensors = if (wide) r.u64() else r.u32()
            val kvs = if (wide) r.u64() else r.u32()
            var alignment = 32L
            var k = 0L
            while (k < kvs) {
                val key = r.string()
                val type = r.u32()
                if (key == "general.alignment" && type == 4L) alignment = r.u32() else r.skipValue(type)
                k++
            }
            val ends = ArrayList<Long>()
            while (walked < tensors) {
                /* A tensor always has a name. Reading past the end of the metadata lands in padding or
                   data, and a zero-length name there is how a truncated header shows itself. */
                val name = r.string()
                if (name.isEmpty()) {
                    return Structure(false, "tensor $walked has no name, so the header ends before its declared count of $tensors", tensors, walked, 0, 0)
                }
                val dims = r.u32()
                if (dims < 0L || dims > 8L) return Structure(false, "tensor $walked declares $dims dimensions", tensors, walked, 0, 0)
                val shape = LongArray(dims.toInt())
                var i = 0L
                while (i < dims) { shape[i.toInt()] = r.u64(); i++ }
                val type = r.u32().toInt()
                val offset = r.u64()
                /* Every tensor's own bytes, not just where it starts: a file that ends in the middle of
                   a tensor is not a file the engine can load, however long it is. */
                val size = tensorBytes(type, shape)
                    ?: return Structure(false, "tensor $walked has a ggml type this build cannot size ($type)", tensors, walked, 0, 0)
                ends.add(offset + size)
                walked++
            }
            dataStart = ((r.pos + alignment - 1) / alignment) * alignment
            val worst = ends.maxOrNull() ?: 0L
            val end = dataStart + worst
            if (end > total) {
                return Structure(false, "a tensor ends at " + end + " but the file is " + total + " bytes", tensors, walked, dataStart, end)
            }
        } finally {
            try { bytes.close() } catch (_: Throwable) {}
        }
        /* Readable to the very end: the last bytes are read rather than assumed. */
        try {
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(total - 4)
                raf.readFully(ByteArray(4))
            }
        } catch (t: Throwable) {
            return Structure(false, "the end of the file could not be read", tensors, walked, dataStart, total)
        }
        return Structure(true, "ok", tensors, walked, dataStart, total)
    }

    /**
     * Blocks per element group and bytes per block for the ggml types a phone model uses. A type that
     * is not here is not guessed at: the file is reported as not complete, because a size this build
     * cannot compute is not a check.
     */
    private val BLOCK = mapOf(
        0 to (1 to 4), 1 to (1 to 2), 2 to (32 to 18), 3 to (32 to 20), 6 to (32 to 22), 7 to (32 to 24),
        8 to (32 to 34), 9 to (32 to 40), 10 to (256 to 84), 11 to (256 to 110), 12 to (256 to 144),
        13 to (256 to 176), 14 to (256 to 210), 15 to (256 to 292), 16 to (256 to 66), 17 to (256 to 74),
        18 to (256 to 98), 19 to (256 to 50), 20 to (32 to 18), 21 to (256 to 110), 22 to (256 to 82),
        23 to (256 to 136), 24 to (1 to 1), 25 to (1 to 2), 26 to (1 to 4), 27 to (1 to 8), 28 to (1 to 8),
        29 to (256 to 56), 30 to (1 to 2), 34 to (256 to 54), 35 to (256 to 66), 39 to (32 to 17)
    )

    /** The bytes one tensor of [type] and [shape] takes. Null when this build cannot size the type. */
    fun tensorBytes(type: Int, shape: LongArray): Long? {
        val spec = BLOCK[type] ?: return null
        var elements = 1L
        for (d in shape) {
            if (d <= 0L) return 0L
            if (elements > Long.MAX_VALUE / d) return null
            elements *= d
        }
        val blocks = (elements + spec.first - 1) / spec.first
        return blocks * spec.second
    }

    /** Reads the header field by field and keeps the byte position, which the data section depends on. */
    private class Reader(private val ins: java.io.InputStream) {
        var pos: Long = 0L
            private set

        fun fully(b: ByteArray) {
            var off = 0
            while (off < b.size) {
                val n = ins.read(b, off, b.size - off)
                if (n < 0) throw java.io.EOFException("header ended early")
                off += n
                pos += n
            }
        }

        fun u32(): Long {
            val b = ByteArray(4); fully(b)
            var v = 0L
            for (i in 0 until 4) v = v or ((b[i].toLong() and 0xff) shl (8 * i))
            return v
        }

        fun u64(): Long {
            val b = ByteArray(8); fully(b)
            var v = 0L
            for (i in 0 until 8) v = v or ((b[i].toLong() and 0xff) shl (8 * i))
            return v
        }

        fun skip(n: Long) {
            if (n < 0) throw java.io.EOFException("negative skip")
            var left = n
            val buf = ByteArray(8192)
            while (left > 0) {
                val want = minOf(left, buf.size.toLong()).toInt()
                val got = ins.read(buf, 0, want)
                if (got < 0) throw java.io.EOFException("header ended early")
                left -= got
                pos += got
            }
        }

        fun string(): String {
            val n = u64()
            if (n < 0 || n > (1L shl 24)) throw java.io.EOFException("string of $n bytes")
            val b = ByteArray(n.toInt())
            fully(b)
            return String(b, Charsets.UTF_8)
        }

        /** Skips one metadata value of [type], including arrays of any element type. */
        fun skipValue(type: Long) {
            when (type) {
                0L, 1L, 7L -> skip(1)
                2L, 3L -> skip(2)
                4L, 5L, 6L -> skip(4)
                10L, 11L, 12L -> skip(8)
                8L -> { val n = u64(); skip(n) }
                9L -> {
                    val elem = u32()
                    val count = u64()
                    var i = 0L
                    while (i < count) { skipValue(elem); i++ }
                }
                else -> throw java.io.EOFException("unknown metadata type $type")
            }
        }
    }
}
