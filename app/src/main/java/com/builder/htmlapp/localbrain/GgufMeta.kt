package com.builder.htmlapp.localbrain

import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream

/**
 * قراءة الحقول اللي منها بيتحسب الرام من رأس الـGGUF.
 *
 * ملف مستقل عن [GgufCheck] عن قصد: الفحص اللي بيتأكد إن الملف سليم شغال ومتست، وماينفعش ألمسه
 * عشان أضيف قراية حقول. لو الحقول مش موجودة، بترجع null، والشاشة بتقول إن الرقم التقديري في
 * الجدول هو اللي متاح — مفيش تخمين.
 *
 * بيتقرا من الملف اللي على القرص فعلًا، مش من بيانات الكتالوج.
 */
object GgufMeta {

    private val WANTED = setOf(
        "block_count",
        "attention.head_count",
        "attention.head_count_kv",
        "embedding_length",
        "attention.key_length",
        "attention.value_length",
        "context_length"
    )

    fun read(file: File): GgufRam.Meta? {
        if (!file.isFile || file.length() < 64) return null
        return try {
            parse(BufferedInputStream(FileInputStream(file), 1 shl 16), file.length())
        } catch (t: Throwable) {
            null
        }
    }

    /**
     * نفس القراية من أي ستريم، مش من ملف على القرص.
     *
     * راس موديل لسه مش منزّل بيتقرا بـRange من أول الملف: أول ٥١٢ كيلو بس، والقراية بتقف لما
     * الحقول توصل. الفرق الوحيد إن الستريم ده ممكن ينقطع، فالفشل بيرجع null مش استثناء.
     */
    fun readStream(ins: InputStream, totalBytes: Long): GgufRam.Meta? = try {
        parse(ins, totalBytes)
    } catch (t: Throwable) {
        null
    }

    private fun parse(ins: InputStream, totalBytes: Long): GgufRam.Meta? {
        val r = R(ins)
        val magic = ByteArray(4)
        r.fully(magic)
        if (magic[0] != 'G'.code.toByte() || magic[1] != 'G'.code.toByte() ||
            magic[2] != 'U'.code.toByte() || magic[3] != 'F'.code.toByte()
        ) return null
        val version = r.u32()
        if (version < 2L || version > 4L) return null
        val tensors = r.u64()
        if (tensors < 0) return null
        val kvs = r.u64()
        if (kvs < 0 || kvs > 100000L) return null
        var arch = ""
        val nums = HashMap<String, Long>()
        var k = 0L
        while (k < kvs) {
            val key = r.string()
            val type = r.u32()
            if (key == "general.architecture" && type == 8L) {
                arch = r.string()
            } else if (type >= 0L && type <= 12L && type != 8L && type != 9L && isWanted(key)) {
                nums[key] = r.number(type)
            } else {
                r.skipValue(type)
            }
            k++
        }
        if (arch.isEmpty()) return null
        fun pick(suffix: String): Long = nums["$arch.$suffix"] ?: 0L
        val meta = GgufRam.Meta(
            arch = arch,
            blocks = pick("block_count").toInt(),
            heads = pick("attention.head_count").toInt(),
            headsKv = pick("attention.head_count_kv").toInt(),
            embedding = pick("embedding_length").toInt(),
            keyLength = pick("attention.key_length").toInt(),
            valueLength = pick("attention.value_length").toInt(),
            contextTrain = pick("context_length").toInt(),
            fileBytes = totalBytes
        )
        return if (meta.blocks > 0) meta else null
    }

    private fun isWanted(key: String): Boolean {
        val i = key.indexOf('.')
        if (i <= 0 || i == key.length - 1) return false
        return WANTED.contains(key.substring(i + 1))
    }

    /** قارئ صغير: little-endian زي ما الـGGUF بيكتب. */
    private class R(private val ins: InputStream) {
        fun fully(b: ByteArray) {
            var off = 0
            while (off < b.size) {
                val n = ins.read(b, off, b.size - off)
                if (n < 0) throw java.io.EOFException("header ended early")
                off += n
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

        fun number(type: Long): Long = when (type) {
            0L, 7L -> { val b = ByteArray(1); fully(b); b[0].toLong() and 0xff }
            1L -> { val b = ByteArray(1); fully(b); b[0].toLong() }
            2L -> { val b = ByteArray(2); fully(b); (b[0].toLong() and 0xff) or ((b[1].toLong() and 0xff) shl 8) }
            3L -> { val b = ByteArray(2); fully(b); (b[0].toLong() and 0xff) or (b[1].toLong() shl 8) }
            4L -> u32()
            5L -> { val v = u32(); if (v and 0x80000000L != 0L) v - 0x100000000L else v }
            6L -> { val b = ByteArray(4); fully(b); java.lang.Float.intBitsToFloat(
                ((b[0].toLong() and 0xff) or ((b[1].toLong() and 0xff) shl 8) or
                    ((b[2].toLong() and 0xff) shl 16) or ((b[3].toLong() and 0xff) shl 24)).toInt()).toLong() }
            10L, 11L -> u64()
            12L -> { val b = ByteArray(8); fully(b); java.lang.Double.longBitsToDouble(u64From(b)).toLong() }
            else -> 0L
        }

        private fun u64From(b: ByteArray): Long {
            var v = 0L
            for (i in 0 until 8) v = v or ((b[i].toLong() and 0xff) shl (8 * i))
            return v
        }

        fun string(): String {
            val n = u64()
            if (n < 0 || n > (1L shl 24)) throw java.io.EOFException("string of $n bytes")
            val b = ByteArray(n.toInt()); fully(b)
            return String(b, Charsets.UTF_8)
        }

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

        fun skip(n: Long) {
            if (n < 0) throw java.io.EOFException("negative skip")
            var left = n
            val buf = ByteArray(8192)
            while (left > 0) {
                val want = minOf(left, buf.size.toLong()).toInt()
                val got = ins.read(buf, 0, want)
                if (got < 0) throw java.io.EOFException("header ended early")
                left -= got
            }
        }
    }
}
