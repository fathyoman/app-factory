package com.builder.htmlapp.engine.queue

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.URI
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * السوكت اللي [SocketSource] بيشتغل عليه. واجهة صغيرة عن قصد: التستات بتدّي تنفيذ مزيف بدل
 * شبكة، والمسار الحقيقي [TlsWsLink].
 */
interface WsLink {
    fun connect()
    fun read(): WsFrame
    fun write(frame: WsFrame)
    fun close()
}

/**
 * wss:// على SSLSocket — المصافحة والتحقق من الشهادة، بعدين إطارات.
 *
 * التحقق من الاسم بيحصل بـ[HttpsURLConnection.getDefaultHostnameVerifier]، نفس اللي أي اتصال HTTPS
 * في التطبيق بيتحقق بيه: شهادة سليمة لاسم تاني مابتعديش.
 *
 * [readTimeoutMs] مش «وقت الانتظار بين الأوامر»: السيرفر بيبعت ping كل شوية، وسكوت ساكت أطول من
 * كده معناه اتصال ميت شكله مفتوح — فبنقفله ونرجع للبولينج.
 */
class TlsWsLink(
    private val url: String,
    private val readTimeoutMs: Int = 90_000,
    private val connectTimeoutMs: Int = 15_000
) : WsLink {

    private var socket: SSLSocket? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null

    override fun connect() {
        val uri = URI(url)
        val scheme = uri.scheme?.lowercase()
        if (scheme != "wss") throw IllegalArgumentException("عنوان السوكت لازم wss: " + url)
        val host = uri.host ?: throw IllegalArgumentException("مفيش host في العنوان")
        val port = if (uri.port > 0) uri.port else 443
        val path = (uri.rawPath ?: "/") + (uri.rawQuery?.let { "?" + it } ?: "")

        val raw = SSLSocketFactory.getDefault().createSocket() as SSLSocket
        raw.connect(InetSocketAddress(host, port), connectTimeoutMs)
        raw.soTimeout = readTimeoutMs
        try {
            raw.sslParameters = raw.sslParameters.apply { serverNames = listOf(SNIHostName(host)) }
        } catch (t: Throwable) {
            /* SNI مش مدعوم على كل جهاز قديم؛ المصافحة بتشتغل من غيره والتحقق من الاسم تحت. */
        }
        raw.startHandshake()
        val verifier = HttpsURLConnection.getDefaultHostnameVerifier()
        if (!verifier.verify(host, raw.session)) {
            try { raw.close() } catch (_: Throwable) {}
            throw IllegalStateException("شهادة السوكت مش للاسم " + host)
        }
        socket = raw
        output = raw.outputStream
        input = BufferedInputStream(raw.inputStream)
        val key = WsHandshake.key()
        output!!.write(WsHandshake.request(host, path, key, port).toByteArray(Charsets.UTF_8))
        output!!.flush()
        val head = readHead()
        val bad = WsHandshake.verify(head, key)
        if (bad != null) {
            try { raw.close() } catch (_: Throwable) {}
            socket = null
            throw IllegalStateException("المصافحة اترفضت: " + bad)
        }
    }

    override fun read(): WsFrame {
        val i = input ?: throw IllegalStateException("السوكت مش مفتوح")
        return WsFrame.read(i)
    }

    override fun write(frame: WsFrame) {
        val o = output ?: throw IllegalStateException("السوكت مش مفتوح")
        o.write(WsFrame.encode(frame))
        o.flush()
    }

    override fun close() {
        try { socket?.close() } catch (_: Throwable) {}
        socket = null
        input = null
        output = null
    }

    /** رأس الرد لحد السطر الفاضي. مش بنقرا جسم: بعد 101 كل اللي جاي إطارات. */
    private fun readHead(): String {
        val i = input ?: throw IllegalStateException("السوكت مش مفتوح")
        val out = ByteArrayOutputStream()
        var state = 0
        while (true) {
            val b = i.read()
            if (b < 0) throw IllegalStateException("السوكت قفل قبل ما المصافحة تخلص")
            out.write(b)
            state = when {
                b == '\r'.code && (state == 0 || state == 2) -> state + 1
                b == '\n'.code && (state == 1 || state == 3) -> state + 1
                else -> 0
            }
            if (state == 4) break
            if (out.size() > 8192) throw IllegalStateException("رد المصافحة أطول من المسموح")
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }
}
