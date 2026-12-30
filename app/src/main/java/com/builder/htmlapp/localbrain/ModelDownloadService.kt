package com.builder.htmlapp.localbrain

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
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
        const val ACTION_CANCEL = "nova.model.CANCEL"
        private const val CHANNEL = "nova-model-dl"
        private const val EXTRA_USER_TAP = "userTap"
        private const val EXTRA_ENGINE = "engineKind"
        private const val SERVICE_PREFS = "nova_model_download_service"
        private const val NOTIF_ID = 4711

        @Volatile
        private var running = false
        @Volatile
        private var runningEngine = ""

        fun isRunning(): Boolean = running
        fun isRunningFor(kind: EngineKind): Boolean = running && runningEngine == kind.id

        /** من الصفحة أو من أي مكان: ابدأ (أو كمّل) التنزيل. */
        /**
         * [userTap] يعني الدوسة جاية من زرار المستخدم (الصفحة). أي مسار تاني — رجوع الشبكة،
         * إعادة تشغيل الخدمة، بدء تلقائي — بيبقى false، ومش بيقدر يأكد تأكيد الرام.
         */
        internal fun start(ctx: Context, userTap: Boolean = false, engine: EngineKind = EngineKind.GGUF) {
            if (running && runningEngine.isNotEmpty() && runningEngine != engine.id) {
                val message = "فيه تنزيل لموديل تاني شغال بالفعل. استنى لما يخلص."
                val callback = if (engine == EngineKind.LITERTLM) "__onLiteRtDone" else "__onBrainDone"
                try { NovaBrain.postGlobal("window.$callback&&window.$callback(false,${NovaBrain.jsQuoteForService(message)})") } catch (_: Throwable) {}
                return
            }
            val i = Intent(ctx, ModelDownloadService::class.java)
            i.putExtra(EXTRA_USER_TAP, userTap)
            i.putExtra(EXTRA_ENGINE, engine.id)
            try {
                if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
            } catch (t: Throwable) {
                val message = failureMessage("بدء خدمة تنزيل الموديل", t)
                if (engine == EngineKind.LITERTLM) {
                    ctx.getSharedPreferences("nova_brain_model", Context.MODE_PRIVATE).edit()
                        .putBoolean("downloading", false).putString("error", message).apply()
                    try { NovaBrain.postGlobal("window.__onLiteRtDone&&window.__onLiteRtDone(false,${NovaBrain.jsQuoteForService(message)})") } catch (_: Throwable) {}
                } else recordFailure(ctx, failureMessage("بدء خدمة تنزيل الموديل", t))
            }
        }

        internal fun cancel(ctx: Context) {
            val stored = ctx.getSharedPreferences(SERVICE_PREFS, Context.MODE_PRIVATE)
                .getString("activeEngine", EngineKind.GGUF.id)
            val engine = if (runningEngine.isNotEmpty()) runningEngine else stored
            val callback = if (engine == EngineKind.LITERTLM.id) "__onLiteRtDone" else "__onBrainDone"
            val i = Intent(ctx, ModelDownloadService::class.java).setAction(ACTION_CANCEL)
            try { ctx.startService(i) } catch (t: Throwable) {
                val message = failureMessage("إلغاء تنزيل الموديل", t)
                if (engine == EngineKind.LITERTLM.id) {
                    ctx.getSharedPreferences("nova_brain_model", Context.MODE_PRIVATE).edit().putString("error", message).apply()
                } else recordWarning(ctx, message)
                try { NovaBrain.postGlobal("window.$callback&&window.$callback(false,${NovaBrain.jsQuoteForService(message)})") }
                catch (notify: Throwable) { android.util.Log.e("NOVA_MODEL_DOWNLOAD", "could not report cancel failure", notify) }
            }
        }

        /** Keep service-start failures readable to the owner instead of swallowing the exception. */
        internal fun failureMessage(action: String, error: Throwable): String {
            val detail = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
            return "تعذر $action: $detail"
        }

        private fun recordFailure(ctx: Context, message: String) {
            try { GgufBrain.prefs(ctx).edit().putBoolean("downloading", false).putString("error", message).apply() }
            catch (t: Throwable) { android.util.Log.e("NOVA_MODEL_DOWNLOAD", "could not persist failure: $message", t) }
            try { NovaBrain.postGlobal("window.__onBrainDone&&window.__onBrainDone(false,${NovaBrain.jsQuoteForService(message)})") }
            catch (t: Throwable) { android.util.Log.e("NOVA_MODEL_DOWNLOAD", "could not notify page: $message", t) }
        }

        private fun recordWarning(ctx: Context, message: String) {
            try { GgufBrain.prefs(ctx).edit().putString("error", message).apply() }
            catch (t: Throwable) { android.util.Log.e("NOVA_MODEL_DOWNLOAD", "could not persist warning: $message", t) }
            android.util.Log.w("NOVA_MODEL_DOWNLOAD", message)
        }
    }

    private var worker: Thread? = null
    @Volatile private var activeEngine: EngineKind = EngineKind.GGUF
    /** آخر نداء جه من زرار المستخدم ولا من مسار تلقائي. */
    @Volatile private var lastCallWasUserTap = false
    @Volatile private var cancelRequested = false
    private var netCallback: ConnectivityManager.NetworkCallback? = null
    private var lastPercent = -1

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) return handleCancelIntent()
        val storedEngine = getSharedPreferences(SERVICE_PREFS, Context.MODE_PRIVATE)
            .getString("activeEngine", EngineKind.GGUF.id)
        activeEngine = EngineKind.of(intent?.getStringExtra(EXTRA_ENGINE) ?: storedEngine)
        runningEngine = activeEngine.id
        getSharedPreferences(SERVICE_PREFS, Context.MODE_PRIVATE).edit()
            .putString("activeEngine", activeEngine.id).apply()
        lastCallWasUserTap = intent?.getBooleanExtra(EXTRA_USER_TAP, false) == true
        if (!running) {
            running = true
            goForeground(0, "بنجهّز التنزيل")
            watchNetwork()
            maybeStart()
        } else {
            /* إعادة الدوسة تعيد تقييم سياسة الشبكة بعد تغيير السماح بالداتا. */
            if (worker?.isAlive != true) maybeStart()
        }
        /* START_STICKY: لو النظام قتل الخدمة، بترجع والـ.part على القرص هو اللي بيكمّل. */
        return START_STICKY
    }

    private fun handleCancelIntent(): Int {
        if (!running) {
            activeEngine = EngineKind.of(getSharedPreferences(SERVICE_PREFS, Context.MODE_PRIVATE)
                .getString("activeEngine", EngineKind.GGUF.id))
            runningEngine = activeEngine.id
        }
        cancelRequested = true
        worker?.interrupt()
        if (worker?.isAlive != true) {
            if (activeEngine == EngineKind.LITERTLM) finishLiteRt(false, "اتلغى") else finish(false, "اتلغى")
        }
        return START_NOT_STICKY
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
                    } catch (t: Throwable) {
                        recordWarning(this@ModelDownloadService, failureMessage("استكمال التنزيل بعد رجوع الشبكة", t))
                    }
                }
            }
            cm.registerNetworkCallback(req, cb)
            netCallback = cb
        } catch (t: Throwable) {
            /* التنزيل الحالي ممكن يكمل، لكن استكماله عند رجوع الشبكة لن يعمل؛ أظهر السبب في الحالة. */
            recordWarning(this, failureMessage("مراقبة رجوع الشبكة تلقائيًا", t))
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
    } catch (t: Throwable) {
        recordWarning(this, failureMessage("قراءة إعداد تنزيل بيانات الهاتف", t))
        false
    }

    /* التأكيد الصريح: مربوط بالموديل والطلب (RamConfirm)، مش فلاج عام. */
    private fun ramStored(): String = try {
        GgufBrain.prefs(this).getString("ramConfirm", "") ?: ""
    } catch (t: Throwable) {
        recordWarning(this, failureMessage("قراءة تأكيد الرام", t))
        ""
    }

    private fun ramStore(value: String?) {
        try {
            val e = GgufBrain.prefs(this).edit()
            if (value == null) e.remove("ramConfirm") else e.putString("ramConfirm", value)
            e.apply()
        } catch (_: Throwable) {}
    }

    /** الرسالة + اقتراح الموديل الأصغر بالحساب (مش باسم مخمّن). */
    /** كلام الرام بالأرقام — مش «حصل خطأ». */
    private fun ramText(verdict: String, need: Long, free: Long, total: Long): String {
        val mb = 1_048_576L
        return when (verdict) {
            BrainPins.RAM_NEVER ->
                "الموديل ده محتاج ${need / mb} ميجا رام، والجهاز كله ${total / mb} ميجا — " +
                    "مش هينفع على الجهاز ده، ومش هينزّل. نزّل موديل أصغر"
            BrainPins.RAM_SHORT ->
                "الرام المطلوبة ${need / mb} ميجا والمتاحة دلوقت ${free / mb} ميجا. " +
                    "الملف ينزل عادي، بس مش هيشتغل قبل ما الرام تفضى. لو عايز تنزّله برضه دوس «نزّل» تاني، " +
                    "أو نزّل موديل أصغر"
            BrainPins.RAM_UNKNOWN ->
                "احتياج الرام للموديل ده مش مقاس (تقدير مش قياس) — مقدرناش نتأكد إن الرام هتكفي، " +
                    "جرّب وشوف. التنزيل هيكمّل"
            else -> ""
        }
    }

    private fun ramWords(verdict: String, need: Long, free: Long, total: Long): String {
        val base = ramText(verdict, need, free, total)
        val pick = try {
            val cands = BrainPins.ALL.map { p ->
                val f = GgufBrain.modelFile(this, p)
                SmallerModel.Candidate(p.tier, p.label, p.bytes, if (f.isFile) BrainPins.needBytes(p, f) else null)
            }
            SmallerModel.line(SmallerModel.pick(free, cands))
        } catch (_: Throwable) { "" }
        return if (pick.isEmpty()) base else base + " · " + pick
    }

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
        if (activeEngine == EngineKind.LITERTLM) {
            maybeStartLiteRt()
            return
        }
        val install = try {
            GgufBrainInstall(this, GgufBrain.pinForJob(this))
        } catch (t: Throwable) {
            val why = failureMessage("قراءة إعدادات الموديل", t)
            recordWarning(this, why)
            finish(false, why)
            return
        }
        val st = try { install.stateForUi() } catch (t: Throwable) {
            val why = failureMessage("فحص ملف الموديل قبل التنزيل", t)
            recordFailure(this, why)
            finish(false, why)
            return
        }
        if (st != null && st.ready) {
            finish(true, "")
            return
        }
        /* نوع الشبكة: على الموبايل بنستنى الواي فاي (إلا لو المالك سمح)، وبنقولها صريحة في
           الإشعار بدل ما التنزيل يقف من غير كلمة. الوصول للواي فاي بيبلّغ [watchNetwork] فبيكمّل
           لوحده من الـ.part اللي على القرص — مفيش دوسة من فتحي. */
        val kind = netKind()
        if (kind == BrainNetLine.UNKNOWN) recordWarning(this, "مش قادر أحدد نوع الشبكة؛ راجع الاتصال قبل استكمال تنزيل الموديل.")
        /* العتبة: فوق ١٠٠ ميجا على الداتا = يستنى الواي فاي؛ لحد العتبة = ينزل عادي (فتحي، ٢٤ ديسمبر). */
        val sizeForRule = st?.expectedBytes ?: 0L
        if (!BrainNetLine.mayDownload(kind, allowMobile(), sizeForRule)) {
            goForeground(-1, if (kind == BrainNetLine.NONE) BrainNetLine.NO_NET else BrainNetLine.WAIT_WIFI)
            return
        }
        val partBytes = try { install.part().length() } catch (t: Throwable) {
            val why = failureMessage("قراءة ملف التنزيل الجزئي", t)
            recordFailure(this, why)
            finish(false, why)
            return
        }
        val expected = st?.expectedBytes ?: 0L
        /* بوابة الرام هنا، في الخدمة: الصفحة كانت بتقول «مش هينفع على الجهاز» والتنزيل بيمشي.
           الحكم من نفس مصدر الصفحة (BrainPins.ramVerdict) عشان ما يختلفوش. */
        val ramPin = try { GgufBrain.pinForJob(this) } catch (t: Throwable) {
            recordWarning(this, failureMessage("تحديد الموديل المطلوب", t)); null
        }
        val ramFree = try { AndroidProbes.availRamBytes(this) } catch (t: Throwable) {
            recordWarning(this, failureMessage("قياس الرام المتاحة", t)); 0L
        }
        val ramTotal = try { AndroidProbes.totalRamBytes(this) } catch (t: Throwable) {
            recordWarning(this, failureMessage("قياس إجمالي الرام", t)); 0L
        }
        val ramNeed = try {
            ramPin?.let { BrainPins.needBytes(it, GgufBrain.modelFile(this, it)) } ?: 0L
        } catch (t: Throwable) {
            recordWarning(this, failureMessage("حساب الرام المطلوبة للموديل", t)); 0L
        }
        val ram = if (ramPin == null) BrainPins.RAM_UNKNOWN else try {
            BrainPins.ramVerdict(ramPin, ramFree, ramTotal, GgufBrain.modelFile(this, ramPin))
        } catch (t: Throwable) {
            recordWarning(this, failureMessage("تقييم ملاءمة الرام", t)); BrainPins.RAM_UNKNOWN
        }
        /* never بتمنع دايمًا. short بتحتاج تأكيد مربوط بالموديل والطلب من فعل مستخدم. */
        if (ram == BrainPins.RAM_NEVER) {
            finish(false, ramWords(ram, ramNeed, ramFree, ramTotal))
            return
        }
        if (ram == BrainPins.RAM_SHORT) {
            val modelId = (ramPin?.tier ?: "unknown") + ":" + (ramPin?.model ?: "")
            /* القرار في ModelDownloadRule.serviceStart: نفس الدالة اللي التست بيدوس عليها،
               وفيها الفرق بين طلب جديد واستكمال مؤكَّد قبل كده. */
            val call = ModelDownloadRule.serviceStart(
                intentTap = lastCallWasUserTap,
                partBytes = partBytes,
                expectedBytes = expected,
                stored = ramStored(),
                modelId = modelId,
                ramVerdict = ram
            )
            call.store?.let { ramStore(it) }
            if (!call.go) {
                finish(false, ramWords(ram, ramNeed, ramFree, ramTotal))
                return
            }
        }
        if (!ModelDownloadRule.shouldStart(partBytes, expected, worker?.isAlive == true, online(), ram)) {
            /* الرفض بيوقف فعلًا: كان بيكمّل لما النت شغال، فالعامل أو اكتمال الملف أو حكم الرام
               ماكانوش بيمنعوا حاجة. */
            if (!online()) {
                goForeground(-1, "مستني النت يرجع")
            } else {
                finish(false, "التنزيل مش هيبدأ دلوقتي: " + when {
                    worker?.isAlive == true -> "فيه تنزيل شغال"
                    expected <= 0L -> "حجم الملف مش معروف"
                    ram == BrainPins.RAM_NEVER -> ramText(ram, ramNeed, ramFree, ramTotal)
                    else -> "الملف نازل خلاص"
                })
            }
            return
        }
        if (ram == BrainPins.RAM_SHORT || ram == BrainPins.RAM_UNKNOWN) {
            goForeground(-1, ramText(ram, ramNeed, ramFree, ramTotal))
        }
        run(install)
    }

    /** LiteRT-LM has its own pinned .litertlm file and its own install state. */
    @Synchronized
    private fun maybeStartLiteRt() {
        if (worker?.isAlive == true) return
        val install: BrainModelInstall = try { BrainModelInstall(this) } catch (t: Throwable) {
            finishLiteRt(false, failureMessage("قراءة إعدادات موديل LiteRT-LM", t)); return
        }
        val st: BrainInstall = try { install.stateForUi() } catch (t: Throwable) {
            finishLiteRt(false, failureMessage("فحص موديل LiteRT-LM", t)); return
        }
        if (st.ready) { finishLiteRt(true, ""); return }
        val kind = netKind()
        if (kind == BrainNetLine.UNKNOWN) android.util.Log.w("NOVA_MODEL_DOWNLOAD", "مش قادر أحدد نوع الشبكة قبل تنزيل LiteRT-LM.")
        if (!BrainNetLine.mayDownload(kind, allowMobile(), st.expectedBytes)) {
            goForeground(-1, if (kind == BrainNetLine.NONE) BrainNetLine.NO_NET else BrainNetLine.WAIT_WIFI)
            return
        }
        if (!online()) { goForeground(-1, "مستني النت يرجع"); return }
        runLiteRt(install)
    }

    private fun runLiteRt(install: BrainModelInstall) {
        cancelRequested = false
        val t = Thread({
            var ok = false
            var why = ""
            try {
                install.download(
                    token = "",
                    onProgress = { percent ->
                        if (percent != lastPercent) {
                            lastPercent = percent
                            goForeground(percent, "بنزّل موديل LiteRT-LM")
                            NovaBrain.postGlobal("window.__onLiteRtProgress&&window.__onLiteRtProgress($percent)")
                        }
                    },
                    onDone = { state ->
                        ok = state.ready
                        if (!ok) why = state.label
                    },
                    cancelled = { cancelRequested || Thread.currentThread().isInterrupted }
                )
            } catch (th: Throwable) {
                why = failureMessage("تنزيل موديل LiteRT-LM", th)
                try {
                    getSharedPreferences("nova_brain_model", Context.MODE_PRIVATE).edit()
                        .putBoolean("downloading", false).putString("error", why).apply()
                } catch (_: Throwable) {}
            } finally {
                finishLiteRt(ok, why)
            }
        }, "nova-litert-model-dl")
        worker = t
        t.start()
    }

    private fun finishLiteRt(ok: Boolean, why: String) {
        try {
            val edit = getSharedPreferences("nova_brain_model", Context.MODE_PRIVATE).edit()
                .putBoolean("downloading", false)
            if (ok) edit.remove("error") else if (why.isNotBlank()) edit.putString("error", why)
            edit.apply()
        } catch (_: Throwable) {}
        running = false
        runningEngine = ""
        worker = null
        try {
            getSharedPreferences(SERVICE_PREFS, Context.MODE_PRIVATE).edit().remove("activeEngine").apply()
        } catch (_: Throwable) {}
        try {
            NovaBrain.postGlobal("window.__onLiteRtDone&&window.__onLiteRtDone($ok,${NovaBrain.jsQuoteForService(if (ok) "" else why)})")
        } catch (t: Throwable) {
            android.util.Log.e("NOVA_MODEL_DOWNLOAD", "could not notify LiteRT-LM download result", t)
        }
        notifyDone(ok, if (ok) "" else why)
        try { stopForeground(true) } catch (_: Throwable) {}
        stopSelf()
    }

    private fun run(install: GgufBrainInstall) {
        cancelRequested = false
        val t = Thread({
            var ok = false
            var why = ""
            try {
                install.download(
                    onProgress = { percent -> progress(percent) },
                    onDone = { state ->
                        ok = state.ready
                        if (!ok) why = state.label
                    },
                    cancelled = { cancelRequested || Thread.currentThread().isInterrupted }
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
        /* الإيصال بيتمسح عند النجاح بس (RamConfirm.afterFinish): لو اتمسح عند البداية، إعادة
           تشغيل الخدمة أو رجوع الشبكة كانوا هيلاقوا مفيش إيصال فيقفلوا تنزيل مؤكَّد للأبد. */
        val receiptAfter = RamConfirm.afterFinish(ok, ramStored())
        if (receiptAfter.isEmpty()) ramStore(null)
        running = false
        runningEngine = ""
        worker = null
        try { getSharedPreferences(SERVICE_PREFS, Context.MODE_PRIVATE).edit().remove("activeEngine").apply() } catch (_: Throwable) {}
        try {
            NovaBrain.postGlobal(
                "window.__onBrainDone&&window.__onBrainDone($ok,${NovaBrain.jsQuoteForService(if (ok) "" else why)})"
            )
        } catch (t: Throwable) {
            android.util.Log.e("NOVA_MODEL_DOWNLOAD", "could not notify page: " + (why.ifEmpty { "download completed" }), t)
        }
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
            val cancelIntent = Intent(this, ModelDownloadService::class.java).setAction(ACTION_CANCEL)
            val cancelFlags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)
            val cancelPending = PendingIntent.getService(this, NOTIF_ID + 2, cancelIntent, cancelFlags)
            b.addAction(android.R.drawable.ic_menu_close_clear_cancel, "إلغاء", cancelPending)
            startForeground(NOTIF_ID, b.build())
        } catch (t: Throwable) {
            recordWarning(this, failureMessage("إظهار إشعار تنزيل الموديل", t))
        }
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
        } catch (t: Throwable) {
            android.util.Log.e("NOVA_MODEL_DOWNLOAD", failureMessage("إظهار نتيجة التنزيل", t), t)
        }
    }

    override fun onDestroy() {
        running = false
        runningEngine = ""
        try {
            netCallback?.let {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                cm.unregisterNetworkCallback(it)
            }
        } catch (t: Throwable) {
            android.util.Log.w("NOVA_MODEL_DOWNLOAD", failureMessage("إغلاق مراقب الشبكة", t), t)
        }
        netCallback = null
        super.onDestroy()
    }
}
