package com.builder.htmlapp.bridge

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.view.accessibility.AccessibilityNodeInfo

/**
 * One-tap pairing. The owner taps إقران once: Nova finds the pairing port over mDNS, opens the
 * wireless-debugging screen, presses «إقران جهاز باستخدام رمز الإقران» for him through the
 * accessibility service Nova already uses to read and tap screens, then reads the six digits and the
 * port off that dialog and pairs. No typing, no port field.
 *
 * The code itself is the pairing secret, so nothing can read it out of the ADB service: it has to be
 * read off the screen, which is why this leans on the accessibility service that is already switched on
 * for Nova's tap-and-read features.
 */
object PairingAssistant {

    @Volatile var stage: String = ""
    @Volatile var running: Boolean = false

    private var worker: Thread? = null

    /** Starts the one-tap run. Returns the first line to show, in Arabic. */
    fun start(ctx: Context, onResult: (String) -> Unit): String {
        val svc = com.builder.htmlapp.NovaAccessibilityService.instance
            ?: return "محتاج تشغّل صلاحية الوصول بتاعة Nova الأول، لأنها اللي بتقرا الكود من شاشة الإقران."
        if (running) return stage.ifBlank { "بيقرن…" }
        running = true
        stage = "بندوّر على بورت الإقران…"
        PairingPortDiscovery.start(ctx.applicationContext)
        val t = Thread {
            try {
                run(ctx.applicationContext, svc, onResult)
            } catch (e: Throwable) {
                stage = "وقفنا: " + (e.message ?: e.javaClass.simpleName)
                onResult(stage)
            } finally {
                running = false
                PairingPortDiscovery.stop(ctx.applicationContext)
            }
        }
        t.isDaemon = true
        worker = t
        t.start()
        return stage
    }

    private fun run(ctx: Context, svc: com.builder.htmlapp.NovaAccessibilityService, onResult: (String) -> Unit) {
        // الشاشة اللي فيها زر الإقران. بندوس عليه لو لقيناه، لو مش موجود بنسيب المستخدم يدوس بنفسه.
        sleep(1400)
        val clicked = clickPairRow(svc)
        stage = if (clicked) "دوسنا على إقران جهاز باستخدام رمز الإقران، بنقرا الكود…"
                else "افتح «إقران جهاز باستخدام رمز الإقران» من الشاشة اللي قدامك، وبنقرا الكود…"
        onResult(stage)

        val deadline = System.currentTimeMillis() + 45_000
        var paired = ""
        while (System.currentTimeMillis() < deadline) {
            val found = readCode(svc)
            val port = if (found != null && found.second > 0) found.second else PairingPortDiscovery.port
            if (found != null && port > 0) {
                stage = "لقينا الكود، بنقرن على بورت $port…"
                onResult(stage)
                paired = AdbBridge.pair(ctx, port, found.first)
                break
            }
            if (found != null) { stage = "لقينا الكود بس البورت لسه…" }
            sleep(600)
        }
        stage = when {
            paired.isNotBlank() -> paired
            else -> "مش لقينا الكود. لو الشاشة مفتوحة والكود ظاهر، اضغط إقران تاني."
        }
        onResult(stage)
    }

    /** Reads every visible window and returns the pairing code and port if the dialog is on screen. */
    fun readCode(svc: com.builder.htmlapp.NovaAccessibilityService): Pair<String, Int>? {
        val text = StringBuilder()
        try {
            for (w in svc.windows) {
                val root = w.root ?: continue
                collect(root, text)
            }
        } catch (_: Throwable) {}
        if (text.isEmpty()) {
            try { svc.rootInActiveWindow?.let { collect(it, text) } } catch (_: Throwable) {}
        }
        return PairingCodeWatcher.parse(text.toString())
    }

    /** Presses the row that opens the pairing dialog, if it is on screen. */
    fun clickPairRow(svc: com.builder.htmlapp.NovaAccessibilityService): Boolean {
        return try {
            for (w in svc.windows) {
                val root = w.root ?: continue
                if (clickMatching(root)) return true
            }
            false
        } catch (_: Throwable) {
            false
        }
    }

    private fun clickMatching(node: AccessibilityNodeInfo?): Boolean {
        if (node == null) return false
        val label = ((node.text?.toString() ?: "") + " " + (node.contentDescription?.toString() ?: "")).lowercase()
        if (label.contains("pair device with pairing code") || label.contains("إقران جهاز باستخدام رمز") ||
            label.contains("إقران جهاز باستخدام رمز الإقران") || label.contains("pair using pairing code")) {
            var target: AccessibilityNodeInfo? = node
            var guard = 0
            while (target != null && guard < 6) {
                if (target.isClickable && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                target = target.parent
                guard++
            }
            if (node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        }
        for (i in 0 until node.childCount) {
            if (clickMatching(node.getChild(i))) return true
        }
        return false
    }

    private fun collect(node: AccessibilityNodeInfo?, out: StringBuilder) {
        if (node == null || out.length > 4000) return
        node.text?.let { out.append(it).append(' ') }
        node.contentDescription?.let { out.append(it).append(' ') }
        for (i in 0 until node.childCount) collect(node.getChild(i), out)
    }

    private fun sleep(ms: Long) {
        try { Thread.sleep(ms) } catch (_: InterruptedException) {}
    }
}

/**
 * The port the phone opened for pairing. It is advertised over mDNS while the pairing dialog is open,
 * and Android's NSD API reads it with no permission at all.
 */
object PairingPortDiscovery {

    private const val TYPE = "_adb-tls-pairing._tcp"

    @Volatile var port: Int = 0
    private var listener: NsdManager.DiscoveryListener? = null

    fun start(ctx: Context) {
        if (listener != null) return
        port = 0
        val nsd = ctx.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { listener = null }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onServiceFound(info: NsdServiceInfo) {
                try {
                    nsd.resolveService(info, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                        override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                            if (serviceInfo.port > 0) {
                                port = serviceInfo.port
                                Audit.log(ctx, "pair-port", "mDNS pairing port $port")
                            }
                        }
                    })
                } catch (_: Throwable) {}
            }
            override fun onServiceLost(info: NsdServiceInfo) {}
        }
        listener = l
        try { nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, l) } catch (_: Throwable) { listener = null }
    }

    fun stop(ctx: Context) {
        val l = listener ?: return
        listener = null
        try {
            val nsd = ctx.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
            nsd.stopServiceDiscovery(l)
        } catch (_: Throwable) {}
    }
}
