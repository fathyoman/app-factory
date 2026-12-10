package com.builder.htmlapp.access

import android.content.Context
import android.provider.Settings
import org.json.JSONObject
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * The bridge, measured instead of guessed.
 *
 * Pairing failed twice at the SPAKE step with nothing written down, so every stage is asked
 * separately here and each one answers for itself: is wireless debugging on, did mDNS find the
 * pairing port, does the socket reach it, does a TLS handshake complete, and what did the last real
 * pairing attempt in this app throw. The pairing secret never passes through here - SPAKE needs the
 * six digits, so the last attempt's own exception is the evidence instead.
 */
internal object BridgeProbe {

    fun json(ctx: Context): String {
        val o = JSONObject()
        try {
            o.put("ver", verName(ctx) + " (" + verCode(ctx) + ")")
            o.put("model", android.os.Build.MODEL)
            o.put("android", android.os.Build.VERSION.RELEASE + " (SDK " + android.os.Build.VERSION.SDK_INT + ")")
            o.put("wd", adbWifi(ctx))
            o.put("acc", com.builder.htmlapp.NovaAccessibilityService.instance != null)
            o.put("notif", notifListener(ctx))
            try {
                val freeMb = com.builder.htmlapp.localbrain.AndroidProbes.availRamBytes(ctx) / (1024 * 1024)
                val totMb = com.builder.htmlapp.localbrain.AndroidProbes.totalRamBytes(ctx) / (1024 * 1024)
                o.put("freeRamMb", freeMb)
                o.put("totalRamMb", totMb)
            } catch (_: Throwable) {}
            try { PairingPortDiscovery.start(ctx.applicationContext) } catch (_: Throwable) {}
            val port = PairingPortDiscovery.port
            o.put("port", port)
            val mhost = PairingPortDiscovery.host
            o.put("host", mhost)
            if (port <= 0) {
                o.put("reach", false)
                o.put("reachErr", "mDNS ما لقاش خدمة الإقران، فمفيش بورت")
            } else {
                val t0 = System.currentTimeMillis()
                var reach = false
                var err = ""
                try {
                    val s = Socket()
                    try {
                        s.connect(InetSocketAddress("127.0.0.1", port), 3000)
                        reach = true
                    } finally { try { s.close() } catch (_: Throwable) {} }
                } catch (t: Throwable) { err = name(t) }
                o.put("reach", reach)
                o.put("reachMs", System.currentTimeMillis() - t0)
                if (err.isNotEmpty()) o.put("reachErr", err)
                if (reach) o.put("tls", tls(port))
                /* The pairing service is advertised on the Wi-Fi address; loopback may not be the same
                   listener. Both are measured so the next run says which one answers. */
                if (mhost.isNotBlank() && mhost != "127.0.0.1") {
                    val t1 = System.currentTimeMillis()
                    var reach2 = false
                    var err2 = ""
                    try {
                        val s2 = Socket()
                        try {
                            s2.connect(InetSocketAddress(mhost, port), 3000)
                            reach2 = true
                        } finally { try { s2.close() } catch (_: Throwable) {} }
                    } catch (t: Throwable) { err2 = name(t) }
                    o.put("reachHost", reach2)
                    o.put("reachHostMs", System.currentTimeMillis() - t1)
                    if (err2.isNotEmpty()) o.put("reachHostErr", err2)
                    if (reach2) o.put("tlsHost", tls(mhost, port))
                }
            }
            o.put("cores", Runtime.getRuntime().availableProcessors())
            try { o.put("abis", android.os.Build.SUPPORTED_ABIS.joinToString(",")) } catch (_: Throwable) {}
            try {
                val st = android.os.StatFs(ctx.filesDir.absolutePath)
                o.put("totalDiskMb", (st.totalBytes / (1024 * 1024)))
                o.put("freeDiskMb", (st.availableBytes / (1024 * 1024)))
            } catch (_: Throwable) {}
            o.put("lastPair", Access.lastPairWhy)
            o.put("audit", auditTail(ctx))
        } catch (t: Throwable) {
            try { o.put("err", name(t)) } catch (_: Throwable) {}
        }
        return o.toString()
    }

    /** Trust-all on purpose: the pairing service is self-signed, so a completed handshake only proves it answers. */
    private fun tls(port: Int): JSONObject = tls("127.0.0.1", port)

    private fun tls(host: String, port: Int): JSONObject {
        val out = JSONObject()
        val t0 = System.currentTimeMillis()
        try {
            val tm = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
            val sc = SSLContext.getInstance("TLS")
            sc.init(null, arrayOf<TrustManager>(tm), java.security.SecureRandom())
            val s = sc.socketFactory.createSocket() as javax.net.ssl.SSLSocket
            s.connect(InetSocketAddress(host, port), 3000)
            s.soTimeout = 4000
            try {
                s.startHandshake()
                out.put("ok", true)
                try { out.put("proto", s.session.protocol) } catch (_: Throwable) {}
            } finally { try { s.close() } catch (_: Throwable) {} }
        } catch (t: Throwable) {
            out.put("ok", false)
            out.put("err", name(t))
        }
        out.put("ms", System.currentTimeMillis() - t0)
        return out
    }

    private fun adbWifi(ctx: Context): Boolean = try {
        Settings.Global.getInt(ctx.contentResolver, "adb_wifi_enabled", 0) == 1
    } catch (_: Throwable) { false }

    private fun notifListener(ctx: Context): Boolean = try {
        val s = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: ""
        s.contains(ctx.packageName)
    } catch (_: Throwable) { false }

    private fun verName(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"
    } catch (_: Throwable) { "?" }

    private fun verCode(ctx: Context): Long = try {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        if (android.os.Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
    } catch (_: Throwable) { -1L }

    /** The last few pairing lines the bridge wrote, so his failed tries are in the report. */
    private fun auditTail(ctx: Context): String = try {
        val f = File(ctx.filesDir, "nova-bridge-audit.jsonl")
        if (!f.isFile) "" else {
            val lines = f.readLines().takeLast(400).filter { it.contains("pair") }
            lines.takeLast(4).joinToString("\n")
        }
    } catch (_: Throwable) { "" }

    private fun name(t: Throwable): String {
        var e: Throwable? = t
        val sb = StringBuilder()
        var guard = 0
        while (e != null && guard < 3) {
            if (sb.isNotEmpty()) sb.append(" <- ")
            sb.append(e.javaClass.simpleName)
            val m = e.message
            if (!m.isNullOrBlank()) sb.append(": ").append(m.take(120))
            e = e.cause
            guard++
        }
        return sb.toString()
    }
}
