package com.builder.htmlapp.engine.queue

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * مصافحة WebSocket (RFC 6455 §4) — الطلب اللي بنبعته، والرد اللي بنقبله.
 *
 * الجزء ده مابيعرفش سوكت ولا أندرويد، فبيتختبر على الـJVM بمتجهات الـRFC نفسها. القبول
 * (`Sec-WebSocket-Accept`) هو اللي بيمنع وسيط إنه يرد علينا بسوكت بتاعه.
 */
object WsHandshake {

    /** ثابت من الـRFC؛ الـaccept = base64(sha1(key + الثابت ده)). */
    const val GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"

    /** مفتاح جديد لكل اتصال: ١٦ بايت عشوائية بـbase64. */
    fun key(): String {
        val raw = ByteArray(16)
        SecureRandom().nextBytes(raw)
        return B64.encode(raw)
    }

    fun accept(key: String): String {
        val sha = MessageDigest.getInstance("SHA-1")
        return B64.encode(sha.digest((key.trim() + GUID).toByteArray(Charsets.US_ASCII)))
    }

    fun request(host: String, pathWithQuery: String, key: String, port: Int = 443): String {
        val path = if (pathWithQuery.startsWith("/")) pathWithQuery else "/" + pathWithQuery
        val hostLine = if (port == 443) host else host + ":" + port
        val sb = StringBuilder()
        sb.append("GET ").append(path).append(" HTTP/1.1\r\n")
        sb.append("Host: ").append(hostLine).append("\r\n")
        sb.append("Upgrade: websocket\r\n")
        sb.append("Connection: Upgrade\r\n")
        sb.append("Sec-WebSocket-Key: ").append(key).append("\r\n")
        sb.append("Sec-WebSocket-Version: 13\r\n")
        sb.append("User-Agent: nova-android\r\n")
        sb.append("\r\n")
        return sb.toString()
    }

    /** null = الرد سليم. غير كده سبب الرفض، بالحرف، عشان يتكتب في السجل. */
    fun verify(head: String, key: String): String? {
        val lines = head.split("\r\n")
        val status = lines.firstOrNull() ?: return "رد فاضي"
        if (!status.contains(" 101")) return "مش 101: " + status
        val h = HashMap<String, String>()
        for (i in 1 until lines.size) {
            val c = lines[i].indexOf(':')
            if (c > 0) h[lines[i].substring(0, c).trim().lowercase()] = lines[i].substring(c + 1).trim()
        }
        val got = h["sec-websocket-accept"] ?: return "مفيش sec-websocket-accept في الرد"
        if (got != accept(key)) return "sec-websocket-accept غلط"
        return null
    }
}

/**
 * base64 بإيدينا: `java.util.Base64` محتاج API 26 والحد الأدنى هنا 24، و`android.util.Base64`
 * مش موجود في تستات الـJVM. الشكل اللي محتاجينه واحد (مفتاح ١٦ بايت وSHA-1)، فالترميز عشرين سطر.
 */
internal object B64 {

    private const val T = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    fun encode(src: ByteArray): String {
        val sb = StringBuilder((src.size + 2) / 3 * 4)
        var i = 0
        while (i + 2 < src.size) {
            val n = ((src[i].toInt() and 0xFF) shl 16) or ((src[i + 1].toInt() and 0xFF) shl 8) or (src[i + 2].toInt() and 0xFF)
            sb.append(T[(n ushr 18) and 63]).append(T[(n ushr 12) and 63]).append(T[(n ushr 6) and 63]).append(T[n and 63])
            i += 3
        }
        when (src.size - i) {
            1 -> {
                val n = (src[i].toInt() and 0xFF) shl 16
                sb.append(T[(n ushr 18) and 63]).append(T[(n ushr 12) and 63]).append("==")
            }
            2 -> {
                val n = ((src[i].toInt() and 0xFF) shl 16) or ((src[i + 1].toInt() and 0xFF) shl 8)
                sb.append(T[(n ushr 18) and 63]).append(T[(n ushr 12) and 63]).append(T[(n ushr 6) and 63]).append('=')
            }
        }
        return sb.toString()
    }
}
