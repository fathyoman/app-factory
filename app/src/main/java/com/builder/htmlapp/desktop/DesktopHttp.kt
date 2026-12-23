package com.builder.htmlapp.desktop

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.Socket

/**
 * HTTP/1.1 صغير على socket عادي، بدل HttpURLConnection.
 *
 * السبب: التطبيق قافل الـcleartext (`usesCleartextTraffic=false` + network_security_config
 * بيسمح بـloopback بس)، وده بيتفرض على مكتبات النظام وWebView. البرنامج بيتكلم HTTP على
 * الشبكة المحلية، وإحنا مش عايزين نفتح cleartext لكل التطبيق عشان مكالمة واحدة.
 * socket عادي مش خاضع للسياسة دي، فبنكتب الطلب بإيدينا — والحماية هنا من توقيع HMAC على
 * كل طلب، مش من TLS. العنوان نفسه بيتفحص إنه على الشبكة المحلية قبل أي اتصال.
 */
internal object DesktopHttp {

    data class Response(val code: Int, val headers: Map<String, String>, val body: String)

    fun request(
        host: String, port: Int, method: String, pathWithQuery: String,
        headers: Map<String, String> = emptyMap(), body: ByteArray = ByteArray(0),
        connectMs: Int = 8000, readMs: Int = 20000
    ): Response {
        require(DesktopClient.isLanHost(host)) { "host is not on the local network" }
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(host, port), connectMs)
            socket.soTimeout = readMs
            val out = socket.getOutputStream()
            val sb = StringBuilder()
            sb.append(method.uppercase()).append(' ').append(pathWithQuery).append(" HTTP/1.1\r\n")
            sb.append("Host: ").append(host).append(':').append(port).append("\r\n")
            sb.append("Connection: close\r\n")
            for ((k, v) in headers) sb.append(k).append(": ").append(v).append("\r\n")
            if (body.isNotEmpty() || method.uppercase() != "GET") {
                sb.append("Content-Length: ").append(body.size).append("\r\n")
                sb.append("Content-Type: application/json\r\n")
            }
            sb.append("\r\n")
            out.write(sb.toString().toByteArray(Charsets.UTF_8))
            if (body.isNotEmpty()) out.write(body)
            out.flush()

            val input = BufferedInputStream(socket.getInputStream())
            val head = readHead(input)
            val lines = head.split("\r\n")
            val status = lines.firstOrNull()?.split(' ')?.getOrNull(1)?.toIntOrNull() ?: 0
            val hs = HashMap<String, String>()
            for (i in 1 until lines.size) {
                val c = lines[i].indexOf(':')
                if (c > 0) hs[lines[i].substring(0, c).trim().lowercase()] = lines[i].substring(c + 1).trim()
            }
            val length = hs["content-length"]?.toIntOrNull()
            val bytes = if (length != null) readExactly(input, length) else readAll(input)
            return Response(status, hs, String(bytes, Charsets.UTF_8))
        } finally {
            try { socket.close() } catch (_: Throwable) {}
        }
    }

    private fun readHead(input: BufferedInputStream): String {
        val out = ByteArrayOutputStream()
        var state = 0
        while (true) {
            val b = input.read()
            if (b < 0) break
            out.write(b)
            state = when {
                state == 0 && b == '\r'.code -> 1
                state == 1 && b == '\n'.code -> 2
                state == 2 && b == '\r'.code -> 3
                state == 3 && b == '\n'.code -> return String(out.toByteArray(), Charsets.ISO_8859_1).dropLast(4)
                else -> if (b == '\r'.code) 1 else 0
            }
        }
        return String(out.toByteArray(), Charsets.ISO_8859_1)
    }

    private fun readExactly(input: BufferedInputStream, n: Int): ByteArray {
        val buf = ByteArray(n)
        var off = 0
        while (off < n) {
            val r = input.read(buf, off, n - off)
            if (r < 0) break
            off += r
        }
        return if (off == n) buf else buf.copyOf(off)
    }

    private fun readAll(input: BufferedInputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val r = input.read(buf)
            if (r < 0) break
            out.write(buf, 0, r)
        }
        return out.toByteArray()
    }
}
