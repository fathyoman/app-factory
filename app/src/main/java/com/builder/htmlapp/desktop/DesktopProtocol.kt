package com.builder.htmlapp.desktop

import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * بروتوكول Nova Desktop Agent (v1) — الجزء الحسابي بس، بلا أندرويد وبلا شبكة.
 *
 * كل حاجة هنا اتنقلت من `desktop/nova/crypto.py` بالحرف، ومتحققة على السيرفر الحقيقي:
 * الإقران HKDF-SHA256، والتوقيع على طلب قانوني بستة أسطر، وفك الـsealed box (SHA-256 keystream
 * + HMAC، encrypt-then-MAC). مفيش AES في المكتبة القياسية، فالمفتاح المشترك والتوقيع هما الحماية.
 */
object DesktopProtocol {

    private const val PAIR_INFO = "nova-desktop-pair-v1"
    private const val MAC_LABEL = "nova-seal-mac"

    /** الكود بيتقرا من شاشة فيها شرطة، والمفتاح بيتحسب من الحروف والأرقام بس. */
    fun normalizeCode(code: String?): String =
        (code ?: "").uppercase().filter { it.isLetterOrDigit() }

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    private fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    private fun sha256Hex(data: ByteArray): String = sha256(data).joinToString("") { "%02x".format(it) }

    /** HKDF-SHA256(ikm = code, salt = deviceId, info = "nova-desktop-pair-v1") → ٣٢ بايت. */
    fun pairKey(code: String?, deviceId: String): ByteArray {
        val prk = hmac(deviceId.toByteArray(Charsets.UTF_8), normalizeCode(code).toByteArray(Charsets.UTF_8))
        return hmac(prk, (PAIR_INFO + "\u0001").toByteArray(Charsets.UTF_8))
    }

    /** إثبات الإقران: HMAC(pairKey, "pair:" + clientNonce) بالنص الست عشري. */
    fun pairProof(key: ByteArray, clientNonce: String): String =
        hmac(key, ("pair:" + clientNonce).toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    /**
     * النص الموقّع: METHOD / PATH / QUERY / TS / NONCE / SHA256(BODY)، بفاصل سطر جديد.
     * ترتيب الأسطر هو العقد كله — أي تغيير فيه بيرفض كل طلب بـ401.
     */
    fun canonical(method: String, pathWithQuery: String, ts: Long, nonce: String, body: ByteArray): String {
        val cut = pathWithQuery.indexOf('?')
        val path = if (cut >= 0) pathWithQuery.substring(0, cut) else pathWithQuery
        val query = if (cut >= 0) pathWithQuery.substring(cut + 1) else ""
        return listOf(method.uppercase(), path, query, ts.toString(), nonce, sha256Hex(body))
            .joinToString("\n")
    }

    fun sign(secretHex: String, method: String, pathWithQuery: String, ts: Long, nonce: String, body: ByteArray): String =
        hmac(hexToBytes(secretHex), canonical(method, pathWithQuery, ts, nonce, body).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /** فك الـsealed: بيتحقق من الـtag الأول (encrypt-then-MAC)، وبعدين يفك. */
    fun openSealed(key: ByteArray, nonceB64: String, ctB64: String, tagB64: String, aad: String): String {
        val nonce = b64decode(nonceB64)
        val ct = b64decode(ctB64)
        val tag = b64decode(tagB64)
        val macKey = hmac(key, MAC_LABEL.toByteArray(Charsets.UTF_8))
        val expected = hmac(macKey, nonce + aad.toByteArray(Charsets.UTF_8) + ct)
        if (!MessageDigest.isEqual(expected, tag)) throw IllegalStateException("sealed payload failed authentication")
        return String(xorKeystream(key, nonce, ct), Charsets.UTF_8)
    }

    private fun xorKeystream(key: ByteArray, nonce: ByteArray, data: ByteArray): ByteArray {
        val out = ByteArray(data.size)
        var counter = 0
        var off = 0
        while (off < data.size) {
            val block = sha256(key + nonce + byteArrayOf(
                (counter ushr 24).toByte(), (counter ushr 16).toByte(), (counter ushr 8).toByte(), counter.toByte()
            ))
            val take = minOf(block.size, data.size - off)
            for (i in 0 until take) out[off + i] = (data[off + i].toInt() xor block[i].toInt()).toByte()
            off += take
            counter++
        }
        return out
    }

    // ---- base64 بلا java.util.Base64: متاح من API 26، والتطبيق minSdk 24 ----
    private const val B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    fun b64decode(s: String): ByteArray {
        val clean = s.trim().filter { it in B64 || it == '=' }
        val out = java.io.ByteArrayOutputStream()
        var buffer = 0
        var bits = 0
        for (c in clean) {
            if (c == '=') break
            buffer = (buffer shl 6) or B64.indexOf(c)
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buffer shr bits) and 0xFF)
            }
        }
        return out.toByteArray()
    }

    fun hexToBytes(hex: String): ByteArray {
        val clean = hex.trim()
        require(clean.length % 2 == 0) { "hex length" }
        return ByteArray(clean.length / 2) { i ->
            ((Character.digit(clean[i * 2], 16) shl 4) or Character.digit(clean[i * 2 + 1], 16)).toByte()
        }
    }
}
