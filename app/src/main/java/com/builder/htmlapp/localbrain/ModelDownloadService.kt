package com.builder.htmlapp.localbrain

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.IBinder

/**
 * تنزيل الموديل في الخلفية: خدمة أمامية بتملك التنزيل بدل ثريد جوه الـActivity.
 *
 * ليه: الثريد القديم كان بيموت مع الـActivity. المستخدم يدوس «نزّل»، يقفل الشاشة أو يخرج من
 * التطبيق، والتنزيل يقف في نصه من غير ما حد يقول. الخدمة الأمامية بتفضل عايشة والشاشة مقفولة،
 * والـ.part اللي على القرص هو نفسه نقطة الاستكمال، فالتنزيل بيكمّل من [Range] مش من الأول.
 *
 * الاستكمال التلقائي: [ConnectivityManager] بتبلّغ الخدمة لما الشبكة ترجع، ووقتها بنبدأ من حجم
 * الـ.part الموجود. مفيش انتظار من المستخدم إنه يدوس تاني.
 *
 * التقدّم بيتحسب من [BrainInstall.haveBytes] و[BrainInstall.expectedBytes] — أرقام بايتات، مش
 * نسبة محسوبة في مكان تالت. لو المتوقّع مش معروف، الشريط بيبقى غير محدّد بدل نسبة وهمية.
 */
class ModelDownloadService : Service() {

    companion object {
        private const val CHANNEL = "nova-model-dl"
        private const val NOTIF_ID = 4711

        @Volatile
        private var running = false

        fun isRunning(): Boolean = running

        /** من الصفحة أو من أي مكان: ابدأ (أو كمّل) التنزيل. */
        fun start(ctx: Context) {
            val i = Intent(ctx, ModelDownloadService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
            } catch (_: Throwable) {}
        }
    }

    private var worker: Thread? = null
    private var netCallback: ConnectivityManager.NetworkCallback? = null
    private var lastPercent = -1

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!running) {
            running = true
            goForeground(0, "بنجهّز التنزيل")
            watchNetwork()
            maybeStart()
        }
        /* START_STICKY: لو النظام قتل الخدمة، بترجع والـ.part على القرص هو اللي بيكمّل. */
        return START_STICKY
    }

    /** الشبكة رجعت والتنزيل واقف: نكمّل من اللي نزل. */
    private fun watchNetwork() {
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    try {
                        if (worker?.isAlive != true) maybeStart()
                    } catch (_: Throwable) {}
                }
            }
            cm.registerNetworkCallback(req, cb)
            netCallback = cb
        } catch (_: Throwable) {
            /* مش قادر يراقب الشبكة: التنزيل بيكمّل على أي حال، بس من غير استكمال تلقائي. */
        }
    }

    /** نوع الشبكة دلوقتي بنفس منطق الجسر: wifi / mobile / none / unknown. */
    private fun netKind(): String {
        return try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val net = cm.activeNetwork ?: return BrainNetLine.NONE
            val caps = cm.getNetworkCapabilities(net) ?: return BrainNetLine.NONE
            BrainNetLine.kind(
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR),
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            )
        } catch (_: Throwable) { BrainNetLine.UNKNOWN }
    }

    /** نفس خيار المالك اللي مسار التنزيل التاني بيستخدمه — قاعدة واحدة في التطبيق كله. */
    private fun allowMobile(): Boolean = try {
        getSharedPreferences("nova_parts", Context.MODE_PRIVATE).getBoolean("allowMobile", false)
    } catch (_: Throwable) { false }

    /** الشبكة موجودة فعلًا؟ القراءة الفاشلة بترجع "متصل" — نحاول، وأي فشل بيبقى رسالة في الإشعار. */
    private fun online(): Boolean {
        return try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Throwable) {
            true
        }
    }

    /**
     * Start (or resume) the download. Called from onStartCommand and from the network callback, which
     * are two threads: the check for a live worker and the reservation of a new one happen inside one
     * lock, so two calls cannot open two downloads onto the same `.part`.
     */
    @Synchronized
    private fun maybeStart() {
        if (worker?.isAlive == true) return
        val install = try {
            GgufBrainInstall(this, GgufBrain.pinForJob(this))
        } catch (_: Throwable) {
            finish(false, "مش قادر أقرا إعدادات الموديل")
            return
        }
        val st = try { install.state() } catch (_: Throwable) { null }
        if (st != null && st.ready) {
            finish(true, "")
            return
        }
        /* نوع الشبكة: على الموبايل بنستنى الواي فاي (إلا لو المالك سمح)، وبنقولها صريحة في
           الإشعار بدل ما التنزيل يقف من غير كلمة. الوصول للواي فاي بيبلّغ [watchNetwork] فبيكمّل
           لوحده من الـ.part اللي على القرص — مفيش دوسة من فتحي. */
        val kind = netKind()
        /* العتبة: فوق ١٠٠ ميجا على الداتا = يستنى الواي فاي؛ لحد العتبة = ينزل عادي (فتحي، ٢٤ ديسمبر). */
        val sizeForRule = st?.expectedBytes ?: 0L
        if (!BrainNetLine.mayDownload(kind, allowMobile(), sizeForRule)) {
            goForeground(-1, if (kind == BrainNetLine.NONE) BrainNetLine.NO_NET else BrainNetLine.WAIT_WIFI)
            return
        }
        val partBytes = try { install.part().length() } catch (_: Throwable) { 0L }
        val expected = st?.expectedBytes ?: 0L
        /* القاعدة هي اللي بتقرر. قبل كده قرارها كان بيتحسب وبعدين بيتجاهل: التنزيل كان بيكمل
           إلا لو مفيش نت خالص. */
        if (!ModelDownloadRule.shouldStart(partBytes, expected, worker?.isAlive == true, online())) {
            val finished = expected > 0L && partBytes >= expected
            if (!finished) {
                goForeground(-1, if (!online()) "مستني النت يرجع" else "التنزيل مستني دوره")
                return
            }
        }
        run(install)
    }

    private fun run(install: GgufBrainInstall) {
        val t = Thread({
            var ok = false
            var why = ""
            try {
                install.download(
                    onProgress = { percent -> progress(percent) },
                    onDone = { state ->
                        ok = state.ready
                        if (!ok) why = state.label
                    }
                )
            } catch (th: Throwable) {
                why = "فشل قبل التنزيل: " + th.javaClass.simpleName + (th.message?.let { ": " + it } ?: "")
                try {
                    GgufBrain.prefs(this).edit().putBoolean("downloading", false).putString("error", why).apply()
                } catch (_: Throwable) {}
            } finally {
                try { GgufBrain.endJob() } catch (_: Throwable) {}
                finish(ok, why)
            }
        }, "nova-model-dl")
        worker = t
        t.start()
    }

    private fun progress(percent: Int) {
        if (percent == lastPercent) return
        lastPercent = percent
        goForeground(percent, "بنزّل الموديل")
        /* الصفحة بتقرا الحالة من statusJson، والنداء ده عشان اللي فاتح التطبيق يشوف فورًا. */
        NovaBrain.postGlobal("window.__onBrainProgress&&window.__onBrainProgress($percent)")
    }

    private fun finish(ok: Boolean, why: String) {
        running = false
        worker = null
        NovaBrain.postGlobal(
            "window.__onBrainDone&&window.__onBrainDone($ok,${NovaBrain.jsQuoteForService(if (ok) "" else why)})"
        )
        notifyDone(ok, why)
        try { stopForeground(true) } catch (_: Throwable) {}
        stopSelf()
    }

    private fun goForeground(percent: Int, stage: String) {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "تنزيل الموديل", NotificationManager.IMPORTANCE_LOW)
                )
            }
            @Suppress("DEPRECATION")
            val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL)
            else Notification.Builder(this)
            b.setContentTitle("موديل نوفا")
                .setContentText(if (percent > 0) "$stage $percent%" else stage)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
            if (percent > 0) b.setProgress(100, percent, false) else b.setProgress(0, 0, true)
            startForeground(NOTIF_ID, b.build())
        } catch (_: Throwable) {}
    }

    /** إشعار النهاية بيفضل، عشان السبب يبقى مقروء لو التنزيل فشل والتطبيق مقفول. */
    private fun notifyDone(ok: Boolean, why: String) {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "تنزيل الموديل", NotificationManager.IMPORTANCE_LOW)
                )
            }
            @Suppress("DEPRECATION")
            val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL)
            else Notification.Builder(this)
            b.setContentTitle("موديل نوفا")
                .setContentText(if (ok) "الموديل نزل واتفحص" else "التنزيل وقف: " + why)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setOngoing(false)
                .setAutoCancel(true)
            nm.notify(NOTIF_ID + 1, b.build())
        } catch (_: Throwable) {}
    }

    override fun onDestroy() {
        running = false
        try {
            netCallback?.let {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                cm.unregisterNetworkCallback(it)
            }
        } catch (_: Throwable) {}
        netCallback = null
        super.onDestroy()
    }
}
