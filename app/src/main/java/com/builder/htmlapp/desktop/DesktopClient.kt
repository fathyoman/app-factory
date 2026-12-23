package com.builder.htmlapp.desktop

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * عميل برنامج الكمبيوتر — كل حاجة على الشبكة المحلية، مفيش أي عنوان على النت.
 *
 * البروتوكول: HTTP + JSON، وكل طلب بعد الإقران بيتوقّع بـHMAC-SHA256 على نص قانوني ثابت.
 * أي عملية ليها أثر مابتنفذش هنا: بترجع `pending` ومعاها `approval_id`، والموافقة قرار
 * المستخدم على الموبايل — التطبيق مابيوافقش بدل حد.
 */
class DesktopClient(private val base: String) {

    data class Identity(val clientId: String, val clientSecret: String, val deviceId: String, val deviceName: String)

    data class Response(val code: Int, val body: String) {
        val ok: Boolean get() = code in 200..299
    }

    /** النتيجة بعد فك الـsealed: الهوية اللي بتتخزن على الموبايل بس. */
    fun pair(code: String, clientName: String, deviceId: String): Identity {
        val key = DesktopProtocol.pairKey(code, deviceId)
        val clientNonce = randomHex(16)
        val proof = DesktopProtocol.pairProof(key, clientNonce)
        val body = """{"code":${q(DesktopProtocol.normalizeCode(code))},"clientName":${q(clientName)},"clientNonce":${q(clientNonce)},"proof":${q(proof)}}"""
        val r = send("POST", "/v1/pair", body.toByteArray(Charsets.UTF_8), null)
        if (!r.ok) throw IOException("pair failed: " + r.code + " " + r.body)
        val sealed = JSONObjectLite(r.body).obj("sealed") ?: throw IOException("pair response has no sealed")
        val plain = DesktopProtocol.openSealed(
            key,
            sealed.str("nonce") ?: "", sealed.str("ct") ?: "", sealed.str("tag") ?: "", clientNonce
        )
        val j = JSONObjectLite(plain)
        return Identity(
            clientId = j.str("clientId") ?: throw IOException("no clientId"),
            clientSecret = j.str("clientSecret") ?: throw IOException("no clientSecret"),
            deviceId = j.str("deviceId") ?: deviceId,
            deviceName = j.str("deviceName") ?: ""
        )
    }

    /** الطلبات اللي قبل الإقران: /v1/pairing/info من غير توكن. */
    fun unsignedGet(path: String): Response = send("GET", path, ByteArray(0), null)

    /** أي طلب بعد الإقران: التوقيع بيتحسب على الجسم نفسه اللي بيتبعت. */
    fun signed(identity: Identity, method: String, pathWithQuery: String, body: String = ""): Response {
        val bytes = body.toByteArray(Charsets.UTF_8)
        return send(method, pathWithQuery, bytes, identity)
    }

    private fun send(method: String, pathWithQuery: String, body: ByteArray, identity: Identity?): Response {
        val url = java.net.URI(base + pathWithQuery)
        val host = url.host ?: throw IOException("bad address")
        val port = if (url.port > 0) url.port else 80
        val target = (if (url.rawPath.isNullOrEmpty()) "/" else url.rawPath) + (url.rawQuery?.let { "?" + it } ?: "")
        val headers = HashMap<String, String>()
        if (identity != null) {
            val ts = System.currentTimeMillis()
            val nonce = randomHex(16)
            val sig = DesktopProtocol.sign(identity.clientSecret, method, target, ts, nonce, body)
            headers["x-nova-client"] = identity.clientId
            headers["x-nova-ts"] = ts.toString()
            headers["x-nova-nonce"] = nonce
            headers["x-nova-sig"] = sig
        }
        val r = DesktopHttp.request(host, port, method, target, headers, body)
        return Response(r.code, r.body)
    }

    private fun q(s: String): String = JSONObjectLite.quote(s)

    companion object {
        fun randomHex(bytes: Int): String {
            val b = ByteArray(bytes)
            java.security.SecureRandom().nextBytes(b)
            return b.joinToString("") { "%02x".format(it) }
        }

        /** الشبكة المحلية بس: عناوين خاصة وloopback. أي عنوان عام بيترفض قبل ما يتبعت. */
        fun isLanHost(host: String): Boolean {
            val h = host.trim().lowercase()
            if (h == "localhost" || h == "::1") return true
            val parts = h.split('.')
            if (parts.size != 4) return false
            val n = parts.map { it.toIntOrNull() ?: return false }
            if (n.any { it < 0 || it > 255 }) return false
            if (n[0] == 10) return true
            if (n[0] == 127) return true
            if (n[0] == 192 && n[1] == 168) return true
            if (n[0] == 172 && n[1] in 16..31) return true
            if (n[0] == 169 && n[1] == 254) return true
            return false
        }
    }
}

/** قارئ JSON صغير: المكتبة القياسية على أندرويد فيها org.json، والاختبار على JVM مالوش. */
class JSONObjectLite(text: String) {
    private val raw = text.trim()

    fun str(key: String): String? {
        val m = Regex("\"" + Regex.escape(key) + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").find(raw) ?: return null
        return unescape(m.groupValues[1])
    }

    fun obj(key: String): JSONObjectLite? {
        val at = raw.indexOf("\"" + key + "\"")
        if (at < 0) return null
        val open = raw.indexOf('{', at)
        if (open < 0) return null
        var depth = 0
        for (i in open until raw.length) {
            when (raw[i]) {
                '{' -> depth++
                '}' -> { depth--; if (depth == 0) return JSONObjectLite(raw.substring(open, i + 1)) }
            }
        }
        return null
    }

    companion object {
        fun quote(s: String): String {
            val b = StringBuilder("\"")
            for (c in s) when (c) {
                '"' -> b.append("\\\"")
                '\\' -> b.append("\\\\")
                '\n' -> b.append("\\n")
                '\r' -> b.append("\\r")
                '\t' -> b.append("\\t")
                else -> if (c < ' ') b.append(String.format("\\u%04x", c.code)) else b.append(c)
            }
            return b.append('"').toString()
        }

        private fun unescape(s: String): String {
            val b = StringBuilder()
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '\\' && i + 1 < s.length) {
                    when (s[i + 1]) {
                        'n' -> b.append('\n'); 'r' -> b.append('\r'); 't' -> b.append('\t')
                        '"' -> b.append('"'); '\\' -> b.append('\\'); '/' -> b.append('/')
                        'u' -> { if (i + 5 < s.length) { b.append(s.substring(i + 2, i + 6).toInt(16).toChar()); i += 4 } }
                        else -> b.append(s[i + 1])
                    }
                    i += 2
                } else { b.append(c); i++ }
            }
            return b.toString()
        }
    }
}
