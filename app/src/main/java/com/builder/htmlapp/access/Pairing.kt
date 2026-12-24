package com.builder.htmlapp.access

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
internal object Pairing {

    @Volatile var stage: String = ""
    @Volatile var running: Boolean = false

    /** The reason the last run did not finish, in Arabic, for the screen to show. */
    @Volatile var why: String = ""

    private var worker: Thread? = null

    /**
     * Opens the pairing dialog for the owner and stops there. The code goes in through the
     * notification, so this never pairs on its own and never races the send mark.
     */
    fun clickPairRowOnly(ctx: Context): String {
        val svc = com.builder.htmlapp.NovaAccessibilityService.instance
            ?: return "صلاحية الوصول مقفولة، فمش هقدر أفتح شاشة الكود لوحدي. دوس على «إقران جهاز باستخدام رمز الإقران» بإيدك."
        PairingPortDiscovery.start(ctx.applicationContext)
        val t = Thread({
            sleep(1400)
            clickPairRow(svc)
        }, "nova-pair-click")
        t.isDaemon = true
        t.start()
        return "بندور على زر «إقران جهاز باستخدام رمز الإقران»…"
    }

    /** Starts the one-tap run. Returns the first line to show, in Arabic. */
    fun start(ctx: Context, onResult: (String) -> Unit): String {
        val svc = com.builder.htmlapp.NovaAccessibilityService.instance
        if (svc == null) {
            why = "صلاحية الوصول مقفولة، وهي اللي بتقرا الكود من شاشة الإقران. شغّلها وارجع دوس إقران."
            stage = "محتاج تشغّل صلاحية الوصول بتاعة Nova الأول، لأنها اللي بتقرا الكود من شاشة الإقران."
            return stage
        }
        if (running) return stage.ifBlank { "بيقرن…" }
        running = true
        why = ""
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
        if (clicked) {
            stage = "دوسنا على إقران جهاز باستخدام رمز الإقران، بنقرا الكود…"
        } else {
            stage = "افتح «إقران جهاز باستخدام رمز الإقران» من الشاشة اللي قدامك، وبنقرا الكود…"
            why = "مش لاقي زر «إقران جهاز باستخدام رمز الإقران» على الشاشة. افتحه بإيدك وسيبه مفتوح."
        }
        onResult(stage)

        val deadline = System.currentTimeMillis() + 45_000
        var paired = ""
        var result = ""
        var sawCode = false
        var sawPort = false
        var sawScreen = false
        while (System.currentTimeMillis() < deadline) {
            val text = readAllText(svc)
            if (text.isNotBlank()) sawScreen = true
            val found = PairingCodeWatcher.parse(text)
            val port = if (found != null && found.second > 0) found.second else PairingPortDiscovery.port
            if (found != null) sawCode = true
            if (port > 0) sawPort = true
            if (found != null && port > 0) {
                val target = PairingPortDiscovery.host
                stage = "لقينا الكود، بنقرن على بورت " + port + "…"
                why = ""
                onResult(stage)
                paired = Access.pair(ctx, target, port, found.first)
                if (paired != "اتربط") {
                    why = paired
                } else {
                    // The code is a one-time secret: the listener that read it goes off right here.
                    PairingCodeWatcher.disable(ctx)
                    stage = "اتربطنا. بنتصل…"
                    onResult(stage)
                    if (Access.connect(ctx, 15_000L)) {
                        val model = Access.shell(ctx, "getprop ro.product.model").trim()
                        result = if (model.isBlank()) "اتوصلنا والجسر شغال."
                        else "اتوصلنا. الموبايل: " + model
                        why = ""
                    } else {
                        result = "اتربطنا، بس الاتصال ماجاش: " + Access.lastWhy.ifBlank { "دوس «اتصل» تاني." }
                        why = result
                    }
                }
                break
            }
            if (found != null) {
                stage = "لقينا الكود بس البورت لسه…"
                why = "الكود اتقرا، بس مفيش بورت. البورت اللي تحت «IP address & Port» اكتبه في الإقران اليدوي."
            }
            sleep(600)
        }
        if (result.isNotBlank()) {
            stage = result
            onResult(stage)
            return
        }
        stage = when {
            paired == "اتربط" -> "اتربط. لسه بنوصل…"
            paired.isNotBlank() -> paired
            !sawScreen -> "صلاحية الوصول شغالة بس مش بتقرا الشاشة. اقفلها وشغّلها تاني من إعدادات الوصول."
            sawCode && !sawPort -> "الكود اتقرا، والبورت مش ظاهر. اكتبه من الشاشة تحت في الإقران اليدوي."
            !sawCode -> "مش لاقي الكود. سيب شاشة الإقران مفتوحة والكود ظاهر، واضغط إقران تاني."
            else -> "وقفنا من غير سبب واضح. جرّب الإقران اليدوي تحت."
        }
        if (why.isBlank()) why = stage
        onResult(stage)
    }

    /** Every visible word on the screen right now. */
    fun readAllText(svc: com.builder.htmlapp.NovaAccessibilityService): String {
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
        return text.toString()
    }

    /** Reads every visible window and returns the pairing code and port if the dialog is on screen. */
    fun readCode(svc: com.builder.htmlapp.NovaAccessibilityService): Pair<String, Int>? =
        PairingCodeWatcher.parse(readAllText(svc))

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
        /* وضع التعليم/المعاينة بيحترم هنا كمان: نفس الحارس اللي على الخدمة، مش نسخة تانية منه.
           في الوضعين دول نوفا بتعلّم مكان الزرار ومش بتدوس، فالإقران بيقف بدل ما يدوس من وراه. */
        val svc = com.builder.htmlapp.NovaAccessibilityService.instance
        if (svc != null) {
            val mode = com.builder.htmlapp.engine.GuideMode.from(
                svc.getSharedPreferences(com.builder.htmlapp.engine.GuideMode.KEY, 0).getString("mode", "")
            )
            if (!com.builder.htmlapp.engine.GuideMode.presses(mode)) return false
        }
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
internal object PairingPortDiscovery {

    private const val TYPE = "_adb-tls-pairing._tcp"

    @Volatile var port: Int = 0

    /** The address mDNS advertised. Pairing against loopback is not the same service as pairing here. */
    @Volatile var host: String = ""
    private var listener: NsdManager.DiscoveryListener? = null

    fun start(ctx: Context) {
        if (listener != null) return
        port = 0
        host = ""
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
                                try {
                                    val h = serviceInfo.host
                                    if (h != null) host = h.hostAddress ?: ""
                                } catch (_: Throwable) {}
                                Audit.log(ctx, "pair-port", "mDNS pairing port $port host $host")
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
