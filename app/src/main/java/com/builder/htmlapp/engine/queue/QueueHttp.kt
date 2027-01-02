package com.builder.htmlapp.engine.queue

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * الاتصال الحقيقي لـ[CommandQueueClient] على أندرويد: HttpURLConnection.
 *
 * الشكل اللي العميل بيطلبه `(method, url, body) -> (code, body)` — وده اللي بيتستبدل في التستات
 * بدالة مالهاش شبكة. أي فشل شبكة بيرجع (0, "") عشان العميل يقول «فشل» بدل ما يرمي.
 */
object QueueHttp {

    const val CONNECT_MS = 8_000
    const val READ_MS = 15_000

    fun transport(): (String, String, String?) -> Pair<Int, String> = { method, url, body -> call(method, url, body) }

    fun call(method: String, url: String, body: String?): Pair<Int, String> {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(url).openConnection() as HttpURLConnection
            conn.requestMethod = method
            conn.connectTimeout = CONNECT_MS
            conn.readTimeout = READ_MS
            conn.useCaches = false
            conn.setRequestProperty("Accept", "application/json")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = if (stream == null) "" else readAll(stream)
            code to text
        } catch (t: Throwable) {
            0 to ""
        } finally {
            try { conn?.disconnect() } catch (_: Throwable) {}
        }
    }

    private fun readAll(input: InputStream): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
        }
        try { input.close() } catch (_: Throwable) {}
        return String(out.toByteArray(), Charsets.UTF_8)
    }
}
