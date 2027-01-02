package com.builder.htmlapp.engine.queue

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.security.SecureRandom

/**
 * إطار WebSocket (RFC 6455): الترميز والفك على إيدينا.
 *
 * ليه مش مكتبة: التطبيق مابيشيلش عميل WebSocket (مفيش okhttp)، وزيادة اعتماد كامل عشان إطار واحد
 * معناه حزمة أكبر واعتماد جديد بيتحدّث لوحده. اللي هنا الجزء اللي بيتختبر على الـJVM من غير شبكة:
 * الترميز والفك. اللي في [WsLink]: الاتصال نفسه.
 *
 * قاعدتين من الـRFC مش اختيار: إطار العميل **لازم** يكون مقنّع (بيمنع وسيط إنه يقرا اللي بنبعته)،
 * وإطار السيرفر مابيجيش مقنّع (وبنفكّه لو جه مقنّع برضه، مش بنرفضه).
 */
class WsFrame(val opcode: Int, val payload: ByteArray) {

    fun text(): String = String(payload, Charsets.UTF_8)

    override fun toString(): String = "WsFrame(opcode=" + opcode + ", bytes=" + payload.size + ")"

    companion object {
        const val TEXT = 0x1
        const val BINARY = 0x2
        const val CLOSE = 0x8
        const val PING = 0x9
        const val PONG = 0xA

        private const val FIN = 0x80
        private const val MASK = 0x80

        /** سقف الإطار: اللي بيعدّي هنا مش أمر ولا نتيجة، فمش بنستقبله في الرام. */
        const val MAX_PAYLOAD = 1 shl 20

        fun text(s: String): WsFrame = WsFrame(TEXT, s.toByteArray(Charsets.UTF_8))

        fun ping(): WsFrame = WsFrame(PING, ByteArray(0))

        fun pong(payload: ByteArray): WsFrame = WsFrame(PONG, payload)

        fun close(): WsFrame = WsFrame(CLOSE, ByteArray(0))

        fun randomMask(): ByteArray {
            val m = ByteArray(4)
            SecureRandom().nextBytes(m)
            return m
        }

        /** إطار من العميل. [mask] بيتحدد في التستات عشان البايتات تبقى معروفة. */
        fun encode(frame: WsFrame, mask: ByteArray = randomMask()): ByteArray {
            require(mask.size == 4) { "mask لازم ٤ بايت" }
            val len = frame.payload.size
            val head = ByteArrayOutputStream(len + 14)
            head.write(FIN or (frame.opcode and 0x0F))
            when {
                len < 126 -> head.write(MASK or len)
                len < 65536 -> {
                    head.write(MASK or 126)
                    head.write((len ushr 8) and 0xFF)
                    head.write(len and 0xFF)
                }
                else -> {
                    head.write(MASK or 127)
                    for (i in 7 downTo 0) head.write(((len.toLong() ushr (8 * i)) and 0xFF).toInt())
                }
            }
            head.write(mask)
            val out = head.toByteArray()
            val all = ByteArray(out.size + len)
            System.arraycopy(out, 0, all, 0, out.size)
            for (i in 0 until len) {
                all[out.size + i] = (frame.payload[i].toInt() xor mask[i and 3].toInt()).toByte()
            }
            return all
        }

        /** إطار من السيرفر. بيرمي EOFException لو الاتصال قفل في نص إطار. */
        fun read(input: InputStream): WsFrame {
            val first = input.read()
            if (first < 0) throw EOFException("السوكت قفل")
            var fin = (first and FIN) != 0
            val opcode = first and 0x0F
            var payload = payloadOf(input)
            if (fin) return WsFrame(opcode, payload)
            /* إطار متقطّع: بنجمعه. مش بيحصل مع ردود صغيرة، ولو حصل بنقراه صح بدل ما نرميه. */
            val all = ByteArrayOutputStream(payload.size)
            all.write(payload)
            while (!fin) {
                val b0 = input.read()
                if (b0 < 0) throw EOFException("السوكت قفل في نص إطار")
                fin = (b0 and FIN) != 0
                payload = payloadOf(input)
                all.write(payload)
            }
            return WsFrame(opcode, all.toByteArray())
        }

        private fun payloadOf(input: InputStream): ByteArray {
            val b1 = input.read()
            if (b1 < 0) throw EOFException("السوكت قفل")
            val masked = (b1 and MASK) != 0
            var len = (b1 and 0x7F).toLong()
            if (len == 126L) {
                val hi = input.read()
                val lo = input.read()
                if (hi < 0 || lo < 0) throw EOFException("السوكت قفل في الطول")
                len = ((hi shl 8) or lo).toLong()
            } else if (len == 127L) {
                len = 0L
                for (i in 0 until 8) {
                    val b = input.read()
                    if (b < 0) throw EOFException("السوكت قفل في الطول")
                    len = (len shl 8) or b.toLong()
                }
            }
            if (len < 0L || len > MAX_PAYLOAD) throw IOException("إطار أكبر من المسموح: " + len)
            val mask = if (masked) readExactly(input, 4) else null
            val body = readExactly(input, len.toInt())
            if (mask != null) {
                for (i in body.indices) body[i] = (body[i].toInt() xor mask[i and 3].toInt()).toByte()
            }
            return body
        }

        private fun readExactly(input: InputStream, n: Int): ByteArray {
            val out = ByteArray(n)
            var off = 0
            while (off < n) {
                val r = input.read(out, off, n - off)
                if (r < 0) throw EOFException("السوكت قفل في نص الإطار")
                off += r
            }
            return out
        }
    }
}
