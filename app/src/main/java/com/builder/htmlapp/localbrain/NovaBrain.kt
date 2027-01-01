package com.builder.htmlapp.localbrain

import android.app.Activity
import android.content.Context
import android.app.ActivityManager
import android.os.Debug
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.webkit.JavascriptInterface
import android.webkit.WebView
import com.builder.htmlapp.access.TrustedCaller
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONObject

/**
 * The page's door to the on-device brain.
 *
 * Everything here is local: the model file, the engine, the numbers. Nothing in this class opens a
 * socket except the one download the owner taps, which goes to the pinned Hugging Face URL only.
 *
 * The page asks a question and gets either an answer with its timing, or a plain reason it could not
 * answer, so the router can decide to go to the cloud instead of pretending a small model knows.
 */
class NovaBrain(private val activity: Activity, private val web: WebView, private val trusted: TrustedCaller) {

    private val app get() = activity.applicationContext
    private val storageBridge = com.builder.htmlapp.storage.NovaStorageBridge(
        activity, { trusted.ok() },
        /* الموديل النشط: اللي هيتمسح لو حذفناه، فبيتعلّم في الشاشة ومابيتعرضش للمسح. */
        { try { if (EngineChoice.get(app) == EngineKind.LITERTLM) LocalBrain.modelFile(app).absolutePath else GgufBrain.modelFile(app, GgufBrain.pinForJob(app)).absolutePath } catch (_: Throwable) { "" } }
    )

    @JavascriptInterface
    fun storageScan(): String = if (!trusted.ok()) "" else storageBridge.scan()

    @JavascriptInterface
    fun storageDeleteCandidate(path: String, confirmed: Boolean): String =
        if (!trusted.ok()) "غير مصرح" else storageBridge.deleteCandidate(path, confirmed)

    @JavascriptInterface
    fun storageModels(): String = if (!trusted.ok()) "" else storageBridge.models()

    @JavascriptInterface
    fun storageDeleteModel(path: String, confirmed: Boolean): String =
        if (!trusted.ok()) "غير مصرح" else storageBridge.deleteModel(path, confirmed)

    /* معاملات التكرار المختارة من الإعدادات: بتتحمّل مرة عند إنشاء الجسر، وبعدها [GenParams.tuned]
       بيقراها وقت كل توليد. لو التخزين اتقرا غلط أو القيمة القديمة بقت خارج المدى، بيفضل الافتراضي. */
    private val genPrefs get() = app.getSharedPreferences("nova_gen", android.content.Context.MODE_PRIVATE)

    init {
        try {
            val p = genPrefs
            val pen = p.getFloat("repeatPenalty", GenTuning.DEFAULT_PENALTY.toFloat()).toDouble()
            val lastN = p.getInt("repeatLastN", GenTuning.DEFAULT_LAST_N)
            if (GenTuning.valid(pen, lastN) != null) GenTuning.reset() else GenTuning.apply(pen, lastN)
        } catch (_: Throwable) {
            GenTuning.reset()
        }
    }

    /* On-device work runs here, never on the page's thread.
     *
     * A JavaScript bridge call does not return until this Java method does, so anything slow in here
     * stops the page itself: its timers, its paint, and every message typed after it. So the page does
     * not wait for the work at all. It starts a job and polls it; the bridge calls answer immediately.
     *
     * One job at a time, one thread: a second question asked while the first is still running is told
     * the phone is busy rather than queued behind it or run beside it on the same model. Nothing is ever
     * cancelled or retried here, because a native generation cannot be interrupted and a second attempt
     * on a wedged engine would only wedge the next message too. A job that never finishes keeps the
     * bridge busy, and every later message is answered at once with that fact instead of hanging. */
    private val bridge = Executors.newSingleThreadExecutor { r ->
        Thread(r, "nova-brain-bridge").apply { isDaemon = true }
    }
    /* Model close/unmap can take seconds on a phone. Never run it on the WebView's
       synchronous JavascriptInterface thread. Keep this executor separate from inference jobs. */
    private val engineSwitchWorker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "nova-engine-switch").apply { isDaemon = true }
    }
    private val engineSwitchTask = EngineSwitchTask()
    private val statusProbeWorker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "nova-brain-status").apply { isDaemon = true }
    }
    private val statusSnapshot = AsyncSnapshotCache(
        executor = statusProbeWorker,
        ttlMillis = 1_000L,
        initial = """{"state":"CHECKING","engine":"NOT_LOADED","ready":false,"tiers":[]}""",
        clock = { System.currentTimeMillis() },
        build = { buildStatusJson() },
        onFailure = { t ->
            JSONObject().put("error", t.javaClass.simpleName + ": " + (t.message ?: "status probe failed")).toString()
        }
    )
    private val jobIds = AtomicInteger(0)
    private val jobLock = Any()
    private var jobId = 0
    private var jobKind = ""
    private var jobDone = true
    private var jobResult: String? = null
    private var jobStartedAt = 0L
    /** When the last load() was started, so the screen can show how long the load has been running. */
    private var loadStartedAt = 0L
    /** Moves when a job is retired, so its late result can never be read as the next answer. */
    private var jobGen = 0
    /**
     * آخر جلسة بعتتها الصفحة.
     *
     * الصفحة بتولّد رقم عشوائي كل مرة تتحمّل، وأي مهمة من جلسة قديمة بتتقاعد في الدفاتر فورًا
     * بدل ما الشات الجديد يستنى ٩٥ ثانية على شغل صفحة اتقفلت (٣١ ديسمبر).
     */
    private var pageSession = ""
    /**
     * Set when the page stopped waiting for the current job.
     *
     * Native work keeps running because it cannot be interrupted. Its late result is dropped, but the
     * worker slot remains occupied until it returns so another model call is not queued behind it.
     */
    private var jobAbandoned = false
    /** How many jobs the page walked away from, and how many were superseded. Read by the report. */
    private val abandonedJobs = AtomicInteger(0)
    private val supersededJobs = AtomicInteger(0)

    /**
     * What the page is waiting on, if anything: for the diagnostic line and for the busy answer. The
     * age is part of it, because "busy" for four minutes is a different fact from "busy" for two
     * seconds, and the log is the only place that difference is visible.
     */
    private fun running(): String = synchronized(jobLock) {
        val active = processNativeWorkSlot.isOccupied()
        if (jobDone && !active) "" else (jobKind.ifBlank { "local" }) + "@" +
            ((System.currentTimeMillis() -
                (if (jobDone && active) processNativeWorkSlot.startedAtMillis() else jobStartedAt)) / 1000L) + "s" +
            (if (jobAbandoned) "!abandoned" else "") +
            (if (jobDone && active) "!native-still-running" else "")
    }

    /**
     * Starts one job and returns at once: {"id":N,"kind":"..."} or {"busy":true,"kind":"..."}.
     *
     * [kind] is "books" (the walk, no model), "booksModel" (walk plus generation) or anything else for
     * a plain local reply. The page polls [jobPoll] with the id it was given.
     */
    @JavascriptInterface
    fun jobStart(kind: String, system: String, user: String): String {
        if (!trusted.ok()) return ""
        val k = kind.trim()
        val id: Int
        val gen: Int
        /* Every job carries its own claim token, declared out here so the worker and the rejection
           path release exactly this claim and nothing else. */
        val claim = Any()
        synchronized(jobLock) {
            if (!jobDone) {
                /* A job that has outlived its deadline is retired rather than waited on. Without this,
                   one wedged native call answered every later question with "busy" for the life of the
                   process, and the tier change queued behind it never ran either: that is the state a
                   phone was found in. The retired job keeps its own result, and its late answer is
                   dropped by the generation check below instead of being read by the next question. */
                val age = System.currentTimeMillis() - jobStartedAt
                /* A job the page abandoned is superseded at once: the page stopped waiting for it, so
                   it must not refuse the next question for the rest of the watchdog window. A job that
                   is merely old is retired by age, as before. */
                if (!jobAbandoned && age <= JOB_STALE_MS) {
                    /* Two different facts, so the page can say two different things: "wait a moment"
                       while the answer may still arrive, "close and reopen" once the job has outlived
                       every wait the page has. */
                    return "{\"busy\":true,\"kind\":" + JSONObject.quote(jobKind) +
                        ",\"age\":" + (age / 1000L) + ",\"wedged\":" + wedgedNow(age, LocalProgress.tokens(), engineLoading()) + "}"
                }
                jobGen++
                jobDone = true
                supersededJobs.incrementAndGet()
                jobResult = "{\"ok\":false,\"kind\":\"TIMEOUT\",\"reason\":" +
                    JSONObject.quote(
                        if (jobAbandoned) "the page stopped waiting for the previous answer"
                        else "the previous answer never finished"
                    ) + "}"
            }
            /* الـslot مبيتاخدش هنا: خيط الويب مايقفش مستني ١٥٠٠ مللي والواجهة تتجمّد. الـworker
               بياخده جوه خيط الـbridge، والرفض بقى «مستني دوره» بدل «مشغول» (٣١ ديسمبر). */
            id = jobIds.incrementAndGet()
            jobId = id
            jobKind = k
            /* عدّاد التوكنز بيرجع صفر مع كل مهمة: رقم مهمة قديمة ميتقريش على مهمة جديدة. */
            LocalProgress.reset(System.currentTimeMillis())
            jobAbandoned = false
            jobDone = false
            jobStartedAt = System.currentTimeMillis()
            jobResult = null
            gen = jobGen
        }
        try {
            bridge.execute {
                if (!processNativeWorkSlot.tryAcquireWithin(claim, JOB_QUEUE_WAIT_MS)) {
                    synchronized(jobLock) {
                        if (jobId == id && jobGen == gen) {
                            val age = (System.currentTimeMillis() - processNativeWorkSlot.startedAtMillis()).coerceAtLeast(0L)
                            jobResult = "{\"ok\":false,\"kind\":\"QUEUED\",\"age\":" + (age / 1000L) +
                                ",\"reason\":" + JSONObject.quote("the previous answer is still running; this one waited its turn and gave up") + "}"
                            jobDone = true
                        }
                    }
                    return@execute
                }
                /* المهمة اللي الصفحة سابتها وهي في الطابور مش بتولّد: بتفك الـslot وترجع، بدل ما
                   تاخد الدور وتولّد ردًا محدش مستنيه والمهمة الجديدة تستنى وراها (٣١ ديسمبر). */
                if (synchronized(jobLock) { jobId != id || jobGen != gen }) {
                    processNativeWorkSlot.release(claim)
                    return@execute
                }
                try {
                    val out = try {
                        when (k) {
                            "books" -> askBooksNow(user)
                            "booksModel" -> askBooksModelNow(user)
                            else -> askNow(system, user)
                        }
                    } catch (t: Throwable) {
                        "{\"ok\":false,\"reason\":" + JSONObject.quote(t.javaClass.simpleName + ": " + (t.message ?: "")) + "}"
                    }
                    /* A result is kept only for the job that is still current and has not been retired. */
                    synchronized(jobLock) { if (jobId == id && jobGen == gen) { jobResult = out; jobDone = true } }
                } finally {
                    processNativeWorkSlot.release(claim)
                }
            }
        } catch (t: java.util.concurrent.RejectedExecutionException) {
            processNativeWorkSlot.release(claim)
            synchronized(jobLock) {
                if (jobId == id && jobGen == gen) {
                    jobResult = "{\"ok\":false,\"kind\":\"BUSY\",\"reason\":" +
                        JSONObject.quote("local worker rejected the job") + "}"
                    jobDone = true
                }
            }
        }
        return "{\"id\":" + id + ",\"kind\":" + JSONObject.quote(k) + "}"
    }

    /**
     * رقم الجلسة اللي الصفحة الحالية شغالة بيه: {"session":"..."}.
     *
     * الصفحة بتناديه مرة واحدة كل تحميل. لو الرقم اتغيّر، أي مهمة شغالة بتتقاعد في الدفاتر فورًا
     * (الشغل النيتف بيكمّل لأنه مش قابل للمقاطعة، بس نتيجته بتروح لصفحة مالهاش وجود). ومهمة صفحة
     * حيّة مابتتقاعدش: الجلسة نفسها مابتتغيّرش وهي شغالة.
     */
    @JavascriptInterface
    fun jobSession(session: String): String {
        if (!trusted.ok()) return ""
        val s = session.trim()
        if (s.isEmpty()) return "{\"session\":\"\"}"
        var superseded = false
        synchronized(jobLock) {
            if (s == pageSession) return "{\"session\":" + JSONObject.quote(s) + ",\"same\":true}"
            pageSession = s
            if (!jobDone) {
                jobGen++
                jobDone = true
                jobAbandoned = true
                supersededJobs.incrementAndGet()
                jobResult = "{\"ok\":false,\"kind\":\"SUPERSEDED\",\"reason\":" +
                    JSONObject.quote("the page reloaded, so this answer belongs to a page that is gone") + "}"
                superseded = true
            }
        }
        /* القطع برّه القفل: `cancelProcess` ممكن تمسك لحد ما الديكود يقف، والقفل ده هو اللي
           الزرار مستني عليه. */
        if (superseded) {
            try { GgufBrain.cancelGeneration() } catch (_: Throwable) {}
            /* والمحرك الشغال نفسه: مع LiteRT-LM مفيش تذكرة، فده اللي بيقطع فعلًا. */
            try { currentManager()?.cancel() } catch (_: Throwable) {}
        }
        return "{\"session\":" + JSONObject.quote(s) + "}"
    }

    /**
     * {"pending":true} while it runs, the job's own JSON once it is done, {"gone":true} for an id that is
     * no longer current. Reading it again after it is done returns the same answer: polling twice cannot
     * run anything twice.
     */
    @JavascriptInterface
    fun jobPoll(id: Int): String {
        if (!trusted.ok()) return ""
        synchronized(jobLock) {
            if (id != jobId) return "{\"gone\":true}"
            if (!jobDone) {
                /* الحالة اللي الشات بيقراها: كام توكن، أول توكن بعد كام، والنص اللي وصل.
                   من غيرها الصفحة كانت بتعد الثواني بس ومش عارفة الفرق بين تحميل وكتابة. */
                return "{\"pending\":true," + LocalProgress.json(System.currentTimeMillis()) + "}"
            }
            return jobResult ?: "{\"ok\":false,\"reason\":" + JSONObject.quote("no result") + "}"
        }
    }

    /**
     * The page has stopped waiting for job [id]: it gave up at its own deadline, or the turn was
     * replaced by a newer one. Returns {"abandoned":true} when this was the current job.
     *
     * Nothing is interrupted here. A native generation cannot be cancelled, so the work runs to its
     * end on the bridge thread; what changes is that the app stops treating it as the answer somebody
     * is waiting for. Without this, one page-side timeout refused every later question for the rest of
     * the watchdog window, and the model was never even asked.
     */
    @JavascriptInterface
    fun jobAbandon(id: Int): String =
        if (!trusted.ok()) "" else "{\"abandoned\":" + abandonJob(id) + "}"

    private fun abandonJob(id: Int): Boolean {
        val stopped = synchronized(jobLock) {
            when {
                id != jobId || jobDone -> false
                else -> {
                    jobAbandoned = true
                    abandonedJobs.incrementAndGet()
                    /* Same move as retiring a stale job: the bookkeeping frees the slot and the
                       generation counter drops whatever this job produces later. */
                    jobGen++
                    jobDone = true
                    jobResult = "{\"ok\":false,\"kind\":\"ABANDONED\",\"reason\":" +
                        JSONObject.quote("the page stopped waiting for this answer") + "}"
                    true
                }
            }
        }
        /* «إيقاف» معناها إلغاء الطلب نفسه، والقطع برّه القفل: `cancelProcess` ممكن تمسك لحد ما
           الديكود يقف، والقفل ده هو اللي الزرار مستني عليه. التذكرة بتحرّك على الكوتلن،
           وLiteRT-LM بيتقطع من `cancelProcess` بتاعته. */
        if (stopped) {
            try { GgufBrain.cancelGeneration() } catch (_: Throwable) {}
            try { currentManager()?.cancel() } catch (_: Throwable) {}
        }
        return stopped
    }

    /** Which job is running, for the page's diagnostic strip. Empty when nothing runs. */
    @JavascriptInterface
    fun jobBusy(): String = if (!trusted.ok()) "" else JSONObject.quote(running())

    /**
     * The old blocking shape, kept for a page that has not been updated yet: it starts the same job and
     * waits for it here, but never longer than [deadlineMs]. A wedged job is not retried; it answers
     * BUSY from then on until it finishes.
     */
    private fun awaitJob(kind: String, system: String, user: String, deadlineMs: Long): String {
        val started = jobStart(kind, system, user)
        val o = try { JSONObject(started) } catch (_: Throwable) { null }
        if (o == null) return started
        if (o.optBoolean("busy")) {
            return "{\"ok\":false,\"kind\":\"BUSY\",\"stage\":" + JSONObject.quote(kind) +
                ",\"reason\":" + JSONObject.quote("the phone is still working on the previous reply") + "}"
        }
        val id = o.optInt("id")
        val until = System.currentTimeMillis() + deadlineMs
        while (System.currentTimeMillis() < until) {
            val p = jobPoll(id)
            /* Read the flag, do not search the text: a reply is free to contain the word "pending",
               and a string match would then hand back a half-finished answer. */
            val pj = try { JSONObject(p) } catch (_: Throwable) { null }
            if (pj == null) { if (p.isNotEmpty()) return p } else if (!pj.optBoolean("pending")) return p
            try { Thread.sleep(50) } catch (_: InterruptedException) { break }
        }
        /* Giving up here is the same event as the page giving up: the job is abandoned, so it cannot
           hold the slot against the next question. */
        abandonJob(id)
        return "{\"ok\":false,\"kind\":\"TIMEOUT\",\"stage\":" + JSONObject.quote(kind) +
            ",\"reason\":" + JSONObject.quote("the phone did not answer within " + (deadlineMs / 1000) + "s") + "}"
    }

    private fun post(js: String) {
        try { web.post { web.evaluateJavascript(js, null) } } catch (_: Throwable) {}
    }

    /** Which model this phone gets, what it costs to download, and how far along it is. */
    /**
     * تجربة تحميل حقيقية: بتبدأ load() على العامل وترجع فورًا. الحالة بعدها بتتقرا من statusJson
     * (LOADING → READY أو ERROR مع lastError)، فمفيش بروتوكول جديد ومفيش انتظار في خيط الويب.
     * السبب: المحرك بيتحمّل أول ما حد يطلب رد محلي. تليفون ما طلبش ولا مرة، حالته NOT_LOADED
     * وده مش عطل — بس كمان مش دليل إنه شغال. الزرار ده بيحوّل الشك إلى قياس.
     */
    @JavascriptInterface
    fun loadTest(): String {
        if (!trusted.ok()) return ""
        val out = JSONObject()
        return try {
            val pin = GgufBrain.pinForJob(app)
            val mgr = engineManager()
            val running = GgufBrain.chosen(app)
            val freeRam = AndroidProbes.availRamBytes(app)
            out.put("tier", pin.tier)
            out.put("runTier", running.tier)
            out.put("runTierLabel", running.label)
            out.put("needRamMb", BrainPins.needBytes(pin, GgufBrain.modelFile(app, pin)) / (1024 * 1024))
            out.put("availRamMb", freeRam / (1024 * 1024))
            out.put("ramFits", BrainPins.ramFits(pin, freeRam, GgufBrain.modelFile(app, pin)))
            out.put("state", mgr.state.name)
            /* الحالة الأول: محرك شغال أو بيحمّل = مفيش load() خالص. النداء في الحالة دي هو اللي كان
               بيرجع «فيه موديل شغال» ويرمي استثناء في وش اللي بيدوس، بدل ما يقول الحقيقة. */
            if (mgr.state == BrainState.READY || mgr.state == BrainState.LOADING) {
                out.put("started", false)
                out.put("why", if (mgr.isReady) "already_ready" else "already_loading")
                out.put("message", if (mgr.isReady)
                    "المحرك شغال بالفعل على " + running.label + " — مفيش داعي نحمّله تاني."
                else
                    "المحرك بيحمّل دلوقتي (" + running.label + ") — استنى شوية وجرّب تاني.")
                return out.toString()
            }
            /* محرك تاني ماسك المكان الوحيد للموديل التقيل: الرفض بيتقال كجملة، مش كاستثناء خام. */
            val holder = HeavyModelSlot.process.holderLabel()
            if (HeavyModelSlot.process.isHeld()) {
                out.put("started", false)
                out.put("why", "busy")
                out.put("message", HeavyModelSlot.busyMessage(holder ?: "موديل تاني"))
                return out.toString()
            }
            /* الرفض من غير سبب ظاهر كان بيخلّي الشاشة تقول «ما بدأش» للأبد. هنا بنقول السبب. */
            loadStartedAt = System.currentTimeMillis()
            bridge.execute {
                try { mgr.load() } catch (_: Throwable) {}
            }
            out.put("started", true)
            out.toString()
        } catch (t: Throwable) {
            try { out.put("started", false).put("why", t.javaClass.simpleName + ": " + (t.message ?: "")) } catch (_: Throwable) {}
            out.toString()
        }
    }

    /**
     * عقوبة التكرار من الإعدادات. بتتحقق هنا قبل ما تتحفظ، وبترجّع القيمة اللي اتطبقت فعلًا —
     * الشاشة بتعرض رد الجسر مش اللي اتضغط عليه.
     */
    @JavascriptInterface
    fun setGen(json: String): String {
        if (!trusted.ok()) return ""
        val out = JSONObject()
        return try {
            val o = JSONObject(json ?: "{}")
            val pen = if (o.has("repeatPenalty")) o.getDouble("repeatPenalty") else GenTuning.penalty
            val lastN = if (o.has("repeatLastN")) o.getInt("repeatLastN") else GenTuning.lastN
            val why = GenTuning.valid(pen, lastN)
            if (why != null) {
                out.put("ok", false).put("why", why)
            } else {
                GenTuning.apply(pen, lastN)
                try {
                    genPrefs.edit().putFloat("repeatPenalty", pen.toFloat()).putInt("repeatLastN", lastN).apply()
                } catch (_: Throwable) { }
                out.put("ok", true)
            }
            out.put("repeatPenalty", GenTuning.penalty)
            out.put("repeatLastN", GenTuning.lastN)
            out.toString()
        } catch (t: Throwable) {
            try {
                out.put("ok", false).put("why", t.javaClass.simpleName + ": " + (t.message ?: ""))
                out.put("repeatPenalty", GenTuning.penalty).put("repeatLastN", GenTuning.lastN)
            } catch (_: Throwable) { }
            out.toString()
        }
    }

    /** المحرك المختار للرد المحلي: gguf (llama.cpp) أو litertlm (LiteRT-LM). */
    @JavascriptInterface
    fun engineKind(): String {
        if (!trusted.ok()) return ""
        return EngineChoice.get(app).id
    }

    /**
     * Starts a switch and returns immediately to JavaScript. Native model close/unmap is not a
     * UI operation: doing it inline here blocks the WebView's only input/render thread.
     */
    @JavascriptInterface
    fun setEngineKind(id: String): Boolean {
        if (!trusted.ok()) return false
        val kind = EngineKind.of(id)
        return engineSwitchTask.start(
            kind = kind,
            executor = engineSwitchWorker,
            stop = {
                GgufBrain.unload()
                LocalBrain.unload()
            },
            save = { EngineChoice.set(app, it) },
            onComplete = { ok, reason ->
                statusSnapshot.invalidate()
                val message = JSONObject.quote(reason ?: "")
                post("window.__onNovaEngineSwitch && window.__onNovaEngineSwitch(" + ok + "," + message + ");")
            }
        )
    }

    /** Status for the UI while a native engine is being released and replaced. */
    @JavascriptInterface
    fun engineSwitchStatus(): String {
        if (!trusted.ok()) return ""
        return JSONObject()
            .put("switching", engineSwitchTask.running)
            .put("engineKind", EngineChoice.get(app).id)
            .put("error", engineSwitchTask.lastError ?: "")
            .toString()
    }

    /** نوع الشبكة الشغالة دلوقتي: wifi / mobile / none / unknown. الصفحة مابتعرفهوش من غير الجسر. */
    @JavascriptInterface
    fun netKind(): String = if (!trusted.ok()) "" else netKindName()

    /** نفس القاعدة اللي مسار التنزيل التاني في التطبيق بيمشي عليها (nova_parts/allowMobile). */
    @JavascriptInterface
    fun allowMobileDownload(): Boolean {
        if (!trusted.ok()) return false
        return allowMobileForDownload()
    }

    @JavascriptInterface
    fun setAllowMobileDownload(on: Boolean): Boolean {
        if (!trusted.ok()) return false
        return try {
            app.getSharedPreferences("nova_parts", Context.MODE_PRIVATE).edit()
                .putBoolean("allowMobile", on).commit()
        } catch (t: Throwable) { false }
    }

    private fun allowMobileForDownload(): Boolean = try {
        app.getSharedPreferences("nova_parts", Context.MODE_PRIVATE).getBoolean("allowMobile", false)
    } catch (t: Throwable) { false }

    private fun netKindName(): String {
        return try {
            val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val n = cm.activeNetwork ?: return BrainNetLine.NONE
            val caps = cm.getNetworkCapabilities(n) ?: return BrainNetLine.NONE
            BrainNetLine.kind(
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR),
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            )
        } catch (t: Throwable) { BrainNetLine.UNKNOWN }
    }

    @JavascriptInterface
    fun statusJson(): String {
        if (!trusted.ok()) return ""
        return statusSnapshot.get()
    }

    /**
     * Real memory snapshot for Nova's own process and the system. Android does not expose a
     * trustworthy per-app RAM leaderboard to ordinary apps, so this deliberately never guesses
     * which other apps are consuming memory.
     */
    @JavascriptInterface
    fun memorySnapshotJson(): String {
        if (!trusted.ok()) return ""
        val out = JSONObject()
        return try {
            val am = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val system = ActivityManager.MemoryInfo()
            am.getMemoryInfo(system)
            val own = Debug.MemoryInfo()
            Debug.getMemoryInfo(own)
            val rt = Runtime.getRuntime()
            out.put("ok", true)
            out.put("totalRamMb", system.totalMem / (1024L * 1024L))
            out.put("availableRamMb", system.availMem / (1024L * 1024L))
            out.put("thresholdMb", system.threshold / (1024L * 1024L))
            out.put("lowMemory", system.lowMemory)
            out.put("novaPssMb", own.totalPss / 1024)
            out.put("novaJavaHeapUsedMb", (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L))
            out.put("novaNativeHeapMb", Debug.getNativeHeapAllocatedSize() / (1024L * 1024L))
            out.put("perAppRamAvailable", false)
            out.put("note", "أندرويد لا يتيح للتطبيق العادي قياس رام كل التطبيقات بدقة أو إغلاقها بالقوة.")
            out.toString()
        } catch (t: Throwable) {
            out.put("ok", false)
            out.put("error", t.javaClass.simpleName + ": " + (t.message ?: ""))
            out.toString()
        }
    }

    /**
     * Reclaims memory owned by Nova only. Never interrupts an active generation or claims that
     * memory belonging to other apps was freed.
     */
    @JavascriptInterface
    fun releaseIdleMemory(): String {
        if (!trusted.ok()) return ""
        if (running().isNotEmpty() || processNativeWorkSlot.isOccupied()) {
            return JSONObject().put("ok", false).put("busy", true)
                .put("reason", "فيه عملية محلية شغالة؛ مش هقفل المحرك أثناء استخدامها.").toString()
        }
        return try {
            Thread({
                try {
                    GgufBrain.unload()
                    LocalBrain.unload()
                    System.gc()
                } catch (t: Throwable) {
                    android.util.Log.e("NovaMemory", "releaseIdleMemory failed", t)
                } finally {
                    statusSnapshot.invalidate()
                }
            }, "nova-memory-release").apply { isDaemon = true; start() }
            JSONObject().put("ok", true).put("started", true)
                .put("scope", "nova-process-only")
                .put("message", "بدأت نوفا تحرير ذاكرة المحركات غير المستخدمة.").toString()
        } catch (t: Throwable) {
            JSONObject().put("ok", false).put("error", t.javaClass.simpleName + ": " + (t.message ?: "")).toString()
        }
    }

    /** Expensive status work; called only by the dedicated status worker. */
    private fun buildStatusJson(): String {
        val out = JSONObject()
        try {
            /* The tier the button acts on: exactly what download() will fetch. The tier that runs is
               reported beside it, so the screen and the button can never disagree. */
            val pin = GgufBrain.pinForJob(app)
            val running = GgufBrain.chosen(app)
            /* The live pick, recomputed rather than read from the held job pin, so the line explains
               a tier that changed under the owner instead of hiding it. */
            val choice = GgufBrain.pick(app)
            val install = GgufBrainInstall(app, pin).state()
            val mgr = currentManager()
            val file = GgufBrain.modelFile(app, pin)
            out.put("model", Build.MODEL ?: "")
            out.put("sdk", Build.VERSION.SDK_INT)
            val totalRam = AndroidProbes.totalRamBytes(app)
            out.put("totalMemMb", totalRam / (1024 * 1024))
            val freeRam = AndroidProbes.availRamBytes(app)
            val freeDisk = AndroidProbes.freeBytes(GgufBrain.modelFile(app, pin).parentFile ?: app.filesDir)
            out.put("tier", pin.tier)
            out.put("tierLabel", pin.label)
            out.put("tierModel", pin.model)
            /* What is running right now, which is the tier whose file is on disk. */
            out.put("runTier", running.tier)
            out.put("runTierLabel", running.label)
            out.put("runTierModel", running.model)
            out.put("runSizeLabel", running.sizeLabel())
            out.put("tierReason", choice.reason)
            out.put("tierInstalled", choice.installed)
            choice.wanted?.let {
                out.put("tierWanted", it.tier)
                out.put("tierWantedModel", it.model)
            }
            out.put("availRamMb", freeRam / (1024 * 1024))
            out.put("freeDiskMb", freeDisk / (1024 * 1024))
            out.put("needDiskMb", pin.needDiskBytes() / (1024 * 1024))
            out.put("needDiskLabel", pin.diskLabel())
            /* رقم الرام اللي في الواجهة لازم يطابق سياسة mmap الفعلية، مش رقم الجدول الثابت. */
            out.put("needRamLabel", BrainPins.sizeLabel(BrainPins.needBytes(pin, file)))
            out.put("ramFits", BrainPins.ramFits(pin, freeRam, GgufBrain.modelFile(app, pin)))
            out.put("diskFits", BrainPins.diskFits(pin, freeDisk))
            out.put("slow", BrainPins.slowOnThisPhone(pin, freeRam, freeDisk))
            out.put("ramVerdict", BrainPins.ramVerdict(pin, freeRam, totalRam, GgufBrain.modelFile(app, pin)))
            val tiers = org.json.JSONArray()
            for (t in BrainPins.ALL) {
                tiers.put(
                    JSONObject()
                        .put("tier", t.tier)
                        .put("label", t.label)
                        .put("model", t.model)
                        .put("sizeLabel", t.sizeLabel())
                        .put("ramLabel", BrainPins.sizeLabel(BrainPins.needBytes(t, GgufBrain.modelFile(app, t))))
                        .put("diskLabel", t.diskLabel())
                        .put("bytes", t.bytes)
                        .put("ramFits", BrainPins.ramFits(t, freeRam, GgufBrain.modelFile(app, t)))
                        .put("diskFits", BrainPins.diskFits(t, freeDisk))
                        .put("slow", BrainPins.slowOnThisPhone(t, freeRam, freeDisk))
                        .put("ramVerdict", BrainPins.ramVerdict(t, freeRam, totalRam, GgufBrain.modelFile(app, t)))
                        .put("installed", GgufBrain.isInstalled(app, t))
                )
            }
            out.put("tiers", tiers)
            out.put("tierAuto", GgufBrain.tierOverride(app) == null)
            /* الموديل الكتالوجي، لو فيه: الشاشة بتعرف بيه اللي شغال واللي منزّل من غير ما تسأل ٥٧ مرة. */
            GgufBrain.catalogPin(app)?.let { cp ->
                out.put("catalog", JSONObject()
                    .put("id", CatalogPin.idOf(cp))
                    .put("label", cp.label)
                    .put("tier", cp.tier)
                    .put("installed", GgufBrain.isInstalled(app, cp))
                    .put("chosen", GgufBrain.tierOverride(app) == cp.tier)
                    .put("bytes", cp.bytes)
                    .put("needDiskLabel", cp.diskLabel())
                    .put("sizeLabel", cp.sizeLabel()))
            }
            out.put("fileName", pin.file)
            out.put("expectedBytes", pin.bytes)
            out.put("sizeLabel", pin.sizeLabel())
            out.put("sha8", pin.shortHash())
            out.put("state", install.state.name)
            out.put("percent", install.percent)
            out.put("haveBytes", install.haveBytes)
            out.put("reason", install.reason)
            out.put("storedError", GgufBrain.prefs(app).getString("error", "") ?: "")
            out.put("fileBytes", if (file.isFile) file.length() else 0L)
            /* مفيش manager = مفيش محرك محمّل. بنقولها كده بدل ما نبني واحد جديد لمجرد القراءة. */
            out.put("engine", (mgr?.state ?: BrainState.NOT_LOADED).name)
            /* كم ثانية والمحرك بيحمّل: الشاشة بتعرض المرحلة دي بدل «BUSY» بلا رقم. */
            out.put("loadingMs", if (mgr?.state == BrainState.LOADING)
                (System.currentTimeMillis() - loadStartedAt).coerceAtLeast(0L) else 0L)
            /* المحرك المختار نفسه — الشاشة لازم تقول أي محرك بيخدم، مش بس حالته. */
            val chosenEngine = EngineChoice.get(app)
            out.put("engineKind", chosenEngine.id)
            out.put("engineKindLabel", chosenEngine.label)
            /* الملف اللي المحرك المختار بيقراه — مش ملف المحرك التاني. الشاشة كانت بتقرا حالة
               ملف GGUF وهي بتتكلم عن محرك ممكن يكون LiteRT-LM. */
            if (chosenEngine == EngineKind.LITERTLM) {
                val lf = LocalBrain.modelFile(app)
                out.put("engineFile", lf.name)
                out.put("engineFileBytes", if (lf.isFile) lf.length() else 0L)
                out.put("engineExpectedBytes", BrainModelPin.BYTES)
            } else {
                out.put("engineFile", pin.file)
                out.put("engineFileBytes", if (file.isFile) file.length() else 0L)
                out.put("engineExpectedBytes", pin.bytes)
            }
            /* الـbackend اللي بيشتغل فعلًا دلوقتي، من المحرك نفسه مش من إعداد. "none" معناها
               مفيش موديل محمّل، مش GPU — والفرق بينهم هو اللي الشاشة لازم تقوله. */
            out.put("backendInUse", mgr?.backendInUse() ?: "none")
            out.put("lastError", mgr?.lastError ?: "")
            /* القيم الشغالة فعلًا، عشان الشاشة تعرضها بدل ما تفترض إن اللي اتضغط هو اللي اشتغل. */
            out.put("genPenalty", GenTuning.penalty)
            out.put("genLastN", GenTuning.lastN)
            out.put("ready", install.ready)
            /* نوع الشبكة والسطر الصريح: قبل كده الصفحة مكانتش شايفة النوع خالص، فمكانتش قادرة
               تقول «مستني الواي فاي» ولا «بيكمّل من ٤٢٪». (شرط بوابة الأب، ٢٦ ديسمبر) */
            val netKindNow = netKindName()
            val allowMobileNow = allowMobileForDownload()
            out.put("netKind", netKindNow)
            out.put("allowMobile", allowMobileNow)
            out.put("netLine", BrainNetLine.line(
                netKindNow,
                allowMobileNow,
                install.percent,
                install.ready,
                install.state == BrainModelState.DOWNLOADING,
                if (install.state == BrainModelState.FAILED) install.reason else "",
                install.expectedBytes
            ))
            out.put("engineReady", mgr?.isReady == true)
            val eng = mgr?.lastReplyMetrics
            if (eng != null) {
                out.put("lastMs", eng.totalMs)
                out.put("firstMs", eng.firstChunkMs)
            }
            out.put("pssMb", (mgr?.lastReplyMetrics?.memory?.pssKb ?: mgr?.lastLoadMetrics?.after?.pssKb ?: 0L) / 1024)
            out.put("lastModelLoadMs", mgr?.lastLoadMetrics?.loadMs ?: -1L)
            /* ٣١ ديسمبر: التحميل مش المفروض يتكرر في نفس الجلسة. الرقم ده بيقول كم مرة اتبنى
               المحرك من الأول، عشان «المحرك LOADING» يبقى مقيس مش مُخمّن. */
            out.put("brainReloads", GgufBrain.reloadCount())
            /* سطر قرار التير: مطلوب/شغال/خطوة/سبب — من غير أي نص مستخدم. */
            out.put("tierLine", GgufBrain.tierLine())
            /* «المحرك علّق» حالة مختلفة عن «فيه موديل تاني شغال»: هنا العامل بتاعنا ما رجعش،
               والحجز لسه محجوز. الرقمين بيقولوا أنهي مدير ولسه محجوز من إمتى. */
            /* ٣١ ديسمبر: الحقل ده كان بيحمل جملة كاملة للمستخدم جوه statusJson، والقاعدة إن الـstatus
               من غير نص مستخدم. بقى ١/٠: فيه عامل معلّق ولا لأ، والصفحة هي اللي بتصيغ الكلام. */
            out.put("engineHung", if (GgufBrain.hungMessage() != null) 1 else 0)
            out.put("retiringManager", GgufBrain.retiringManager()?.id ?: -1)
            out.put("slotHeldMs", HeavyModelSlot.process.heldMs())
            /* How many processes of this app are running. A second copy holding the microphone is
               invisible from the page, so the report states the number instead of guessing. */
            try {
                val am = app.getSystemService(android.content.Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
                val names = am?.runningAppProcesses?.map { it.processName } ?: emptyList()
                out.put("appProcesses", InstanceCount.of(names, app.packageName))
            } catch (_: Throwable) { out.put("appProcesses", 0) }
            /* What the last reply cost, straight from the engine's own counters: the rate is
               evaluated tokens over the generation clock, and a trim shows up here as a number. */
            for ((k, v) in BrainStatsFields.of(mgr?.lastReplyMetrics)) out.put(k, v)
            out.put("nCtx", GgufEngine.N_CTX)
            /* The context ceiling this phone allows right now, from its own available memory. When that
               reading fails the ceiling is the smallest one and the report says so, instead of showing
               a number nothing measured. */
            val availRam = AndroidProbes.availRamBytes(app)
            out.put("ctxCeil", ContextBudget.ceiling(availRam))
            if (availRam <= 0L) out.put("ctxCeilNote", "memory could not be read: the smallest context is used")
            val batchThreads = GgufEngine.defaultThreads()
            out.put("threads", batchThreads)
            /* Two numbers now, and the decode one is what the reply speed follows: a report showing
               only the batch count read as the decode count. */
            out.put("threadsDecode", GgufEngine.decodeThreadsFor(batchThreads))
            out.put("mmap", true)
        } catch (t: Throwable) {
            try { out.put("error", t.javaClass.simpleName + ": " + (t.message ?: "")) } catch (_: Throwable) {}
        }
        return out.toString()
    }

    @JavascriptInterface
    /**
     * Whether the model can answer. The file being complete and verified is the answer to that: the
     * engine loads on the first question (LocalBrainManager.generate calls load()), so requiring a
     * loaded engine here meant the page never asked, and the engine therefore never loaded. His log
     * showed state READY, ready false, a perfect file and an empty error - that deadlock.
     */
    fun ready(): Boolean = if (trusted.ok()) try {
        /* الملف اللي بيتقرا هو ملف المحرك المختار: قراية GGUF مهما كان المحرك كانت بتقول «مش منزّل»
           على ملف Gemma موجود، والمسار المحلي بيتقفل بلا سبب. */
        EngineReady.forKind(
            EngineChoice.get(app),
            ggufReady = { GgufBrainInstall(app, GgufBrain.chosen(app)).state().ready },
            litertlmReady = { BrainModelInstall(app).state().ready }
        )
    } catch (t: Throwable) {
        false
    } else false

    /**
     * The one tap. Downloads the pinned file, resuming a part file when there is one.
     *
     * The thread body is guarded: anything thrown before the installer starts used to kill the thread
     * silently, which looked on the phone like a button that does nothing. Now the reason is stored
     * where the state line reads it and the page is told, so a failure always has words.
     */
    @JavascriptInterface
    fun download() {
        if (!trusted.ok()) return
        /* التنزيل بقى في خدمة أمامية، مش ثريد جوه الـActivity: الثريد كان بيموت مع الشاشة
           المقفولة أو خروج التطبيق، فيقف التنزيل في نصه من غير ما حد يقول. الخدمة بتكمّل من
           الـ.part بـRange، وبترجع لوحدها لما الشبكة ترجع. الحالة زي ما هي في statusJson. */
        /* من هنا: دوسة المستخدم على زرار التنزيل. المسارات التلقائية بتنادي start(ctx) بلا userTap. */
        ModelDownloadService.start(app, userTap = true)
        statusSnapshot.invalidate()
    }

    /** إلغاء تنزيل الموديل الجاري مع الاحتفاظ بملف .part للاستكمال لاحقًا. */
    @JavascriptInterface
    fun cancelDownload() {
        if (!trusted.ok()) return
        ModelDownloadService.cancel(app)
        statusSnapshot.invalidate()
    }

    /** Retrieval only: does the question reach the corpus, and how many passages come back. */
    @JavascriptInterface
    fun booksProbe(question: String): String = if (trusted.ok()) try {
        com.builder.htmlapp.brain.BrainAnswer.probe(app, question)
    } catch (t: Throwable) {
        "{\"ok\":false,\"reason\":\"" + t.javaClass.simpleName + "\"}"
    } else ""

    /**
     * The downloader without the download: one range request to the pinned URL, so the report carries
     * the HTTP status and the host the CDN sent us to. Nothing is written to disk.
     */
    @JavascriptInterface
    fun downloadProbe(): String {
        if (!trusted.ok()) return ""
        if (com.builder.htmlapp.net.NovaNet.isOffline(app)) {
            return "{\"ok\":false,\"reason\":\"" + com.builder.htmlapp.net.NovaNet.refuse("فحص التنزيل") + "\"}"
        }
        return try {
            val pin = GgufBrain.pinForJob(app)
            val url = pin.url()
            val started = System.currentTimeMillis()
            val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            c.instanceFollowRedirects = true
            c.connectTimeout = 15000
            c.readTimeout = 15000
            c.setRequestProperty("Range", "bytes=0-0")
            val code = c.responseCode
            val host = c.url.host ?: ""
            val len = c.contentLengthLong
            try { c.disconnect() } catch (_: Throwable) {}
            val out = JSONObject()
            out.put("ok", true)
            out.put("status", code)
            out.put("host", host)
            out.put("bytes", len)
            out.put("ms", System.currentTimeMillis() - started)
            out.put("file", pin.file)
            out.put("expected", pin.bytes)
            out.toString()
        } catch (t: Throwable) {
            val out = JSONObject()
            try {
                out.put("ok", false)
                out.put("reason", t.javaClass.simpleName + ": " + (t.message ?: ""))
            } catch (_: Throwable) {}
            out.toString()
        }
    }

    @JavascriptInterface
    fun deleteModel() {
        if (!trusted.ok()) return
        Thread {
            val pin = GgufBrain.pinForJob(app)
            GgufBrain.unload()
            val state = try {
                GgufBrainInstall(app, pin).delete()
            } finally {
                GgufBrain.endJob()
                statusSnapshot.invalidate()
            }
            post("window.__onBrainDone&&window.__onBrainDone(${state.ready},\"\")")
        }.start()
    }

    /**
     * اختيار موديل من الكتالوج. البيانات جاية من الصفحة (id/label/repo/revision/file/bytes/sha256/ram/disk)،
     * والتحقق كله في [CatalogPin]: نسخة كوميت كامل، بصمة كاملة، وملف gguf في جذر المستودع.
     *
     * الرد JSON فيه `ok` و`why`، والشاشة بتعرض السبب زي ما هو — مفيش رفض ساكت.
     */
    @JavascriptInterface
    fun catalogSelect(json: String): String {
        if (!trusted.ok()) return "{\"ok\":false,\"why\":\"الجسر مش متوثّق\"}"
        val why = GgufBrain.selectCatalog(app, json)
        if (why.isEmpty()) statusSnapshot.invalidate()
        val out = JSONObject()
        try {
            out.put("ok", why.isEmpty())
            out.put("why", why)
            val pin = GgufBrain.catalogPin(app)
            if (pin != null) out.put("id", CatalogPin.idOf(pin)).put("tier", pin.tier)
        } catch (_: Throwable) {}
        if (why.isEmpty()) {
            /* الاختيار بيغيّر اللي بيشتغل، فالمحرك القديم بيتقفل — على خيط لوحده عشان الدوسة
               ماتستناش تحميل موديل شغّال. */
            Thread({ try { GgufBrain.unload() } finally { statusSnapshot.invalidate() } }, "nova-catalog-select").apply { isDaemon = true }.start()
        }
        return out.toString()
    }

    /**
     * حالة موديل واحد من الكتالوج على الجهاز: منزّل ولا لأ، وبكام بايت.
     *
     * فحص الحجم ورأس GGUF خفيف ومناسب لكل صف في القايمة؛ البصمة الكاملة SHA-256 بتتقري مرة واحدة
     * بعد التنزيل، مش مع كل رسم للشاشة. الملف اللي حجمه صحيح لكن رأسه تالف لا يظهر «منزّل».
     */
    @JavascriptInterface
    fun catalogCheck(json: String): String {
        if (!trusted.ok()) return ""
        val out = JSONObject()
        try {
            when (val r = CatalogPin.parse(json)) {
                is CatalogPin.Parsed.Bad -> out.put("ok", false).put("why", r.why)
                is CatalogPin.Parsed.Ok -> {
                    val f = GgufBrain.modelFile(app, r.pin)
                    val onDisk = if (f.isFile) f.length() else 0L
                    out.put("ok", true)
                    out.put("why", "")
                    out.put("id", CatalogPin.idOf(r.pin))
                    out.put("file", r.pin.file)
                    out.put("bytesOnDisk", onDisk)
                    val fileCheck = GgufCheck.check(f, r.pin)
                    out.put("installed", fileCheck.ok)
                    out.put("why", if (f.isFile && !fileCheck.ok) fileCheck.reason else "")
                    out.put("chosen", GgufBrain.tierOverride(app) == r.pin.tier)
                }
            }
        } catch (t: Throwable) {
            try { out.put("ok", false).put("why", t.javaClass.simpleName) } catch (_: Throwable) {}
        }
        return out.toString()
    }

    /**
     * تقدير الرام لموديل كتالوجي **من رأس ملفه على الجهاز**.
     *
     * الكتالوج بيدّي رقم تقديري من الجدول. ده بيقرا الملف اللي نزل فعلًا ويحسب من حقوله:
     * طبقات، رؤوس، طول متجه، وطول سياق. الرد بيقول إنه تقدير من الملف، ومابيدّعيش إنه قياس
     * على الجهاز. لو الملف مش موجود: `ok:false` بالسبب — الشاشة بتفضل على رقم الجدول.
     */
    @JavascriptInterface
    fun catalogRam(json: String): String {
        if (!trusted.ok()) return ""
        val out = JSONObject()
        try {
            val pin = when (val r = CatalogPin.parse(json)) {
                is CatalogPin.Parsed.Bad -> {
                    out.put("ok", false).put("why", r.why)
                    return out.toString()
                }
                is CatalogPin.Parsed.Ok -> r.pin
            }
            val f = GgufBrain.modelFile(app, pin)
            if (!f.isFile || f.length() != pin.bytes) {
                out.put("ok", false).put("why", "الملف مش على الجهاز كامل")
                return out.toString()
            }
            val meta = GgufMeta.read(f)
            if (meta == null) {
                out.put("ok", false).put("why", "مش قادر أقرا رأس GGUF من الملف")
                return out.toString()
            }
            val wantedContext = BrainPins.engineContext(pin)
            val context = if (meta.contextTrain > 0) minOf(wantedContext, meta.contextTrain) else wantedContext
            val freeRam = AndroidProbes.availRamBytes(app)
            val totalRam = AndroidProbes.totalRamBytes(app)
            /* Qwen3.5 hybrid uses its pinned 8 full-attention layers; other GGUFs use the
               parsed KV estimate. In both cases mmap weights are file-backed, not a hard
               requirement to fit the entire model file in currently-free RAM. */
            val mappedNeed = GgufRam.pinnedMmapRequirement(pin, context)
                ?: GgufRam.mmapRequirement(meta, context)
                ?: GgufRam.estimate(meta)?.totalBytes
            if (mappedNeed == null || mappedNeed <= 0L) {
                out.put("ok", false).put("why", "مش قادر أحسب ذاكرة التشغيل من رأس الملف")
                return out.toString()
            }
            val kv = GgufRam.kvBytes(meta, context)
            val verdict = when {
                totalRam > 0L && mappedNeed >= totalRam -> BrainPins.RAM_NEVER
                freeRam > 0L && mappedNeed > freeRam -> BrainPins.RAM_SHORT
                freeRam > 0L -> BrainPins.RAM_FITS
                else -> BrainPins.RAM_UNKNOWN
            }
            out.put("ok", true)
            out.put("why", "")
            out.put("arch", meta.arch)
            out.put("blocks", meta.blocks)
            out.put("contextTokens", context)
            out.put("weightsBytes", meta.fileBytes)
            out.put("kvBytes", kv)
            out.put("totalBytes", mappedNeed)
            out.put("verdict", verdict)
            out.put("line",
                "محتاج حوالي " + BrainPins.sizeLabel(mappedNeed) + " رام تشغيل مع mmap على سياق " +
                    context + " توكن — ده تقدير لذاكرة التشغيل، مش حجم ملف الأوزان. ملف الموديل " +
                    BrainPins.sizeLabel(meta.fileBytes) + " بيتقرأ من التخزين، والأداء ممكن يبطأ مع ضغط الذاكرة.")
            out.put("fromHeader", true)
        } catch (t: Throwable) {
            try { out.put("ok", false).put("why", t.javaClass.simpleName) } catch (_: Throwable) {}
        }
        return out.toString()
    }

    /**
     * حذف موديل الكتالوج المختار.
     *
     * لو كان هو الشغال، الاختيار بيتشال والمحرك بيرجع لتاني واحد متاح على الجهاز، والرد بيقول
     * اسمه — عشان فتحي يعرف إيه اللي هيشتغل بدل اللي مسحه.
     */
    @JavascriptInterface
    fun catalogDelete(): String {
        if (!trusted.ok()) return "{\"ok\":false,\"why\":\"الجسر مش متوثّق\"}"
        val out = JSONObject()
        try {
            val (gone, next) = GgufBrain.deleteCatalog(app)
            statusSnapshot.invalidate()
            out.put("ok", gone)
            out.put("next", next)
            out.put("why", if (gone) "" else "الملف ماقاتلش يتمسح")
        } catch (t: Throwable) {
            try { out.put("ok", false).put("why", t.javaClass.simpleName + ": " + (t.message ?: "")) } catch (_: Throwable) {}
        }
        return out.toString()
    }

    /** "auto", "1.7b" or "0.6b". Changing it unloads the old tier so the next question reloads. */
    @JavascriptInterface
    fun setTier(tier: String) {
        if (!trusted.ok()) return
        /* Its own thread, not the job queue: this is the one action that changes which model runs, and
           it must not be able to wait behind a generation. It queued behind a stuck job once, and the
           owner's choice then never reached the engine for the life of the process. */
        val selected = if (tier == "auto") null else tier.trim().lowercase()
        if (selected != null && BrainPins.byTier(selected, GgufBrain.pins(app)) == null) return
        /* The choice is saved BEFORE the slower unload starts. The page refreshes the row 250 ms
           after the tap and reads the saved tier back; saving after the unload let the old tier win
           that read, and the switch snapped back to it as if the tap had not happened. */
        GgufBrain.setTierOverride(app, selected)
        statusSnapshot.invalidate()
        Thread({ try { GgufBrain.unload() } finally { statusSnapshot.invalidate() } }, "nova-brain-tier").apply { isDaemon = true }.start()
    }

    @JavascriptInterface
    fun unload() {
        if (!trusted.ok()) return
        statusSnapshot.invalidate()
        /* Same reason as setTier: a control action is not a job and never queues behind one. */
        Thread({ try { GgufBrain.unload() } finally { statusSnapshot.invalidate() } }, "nova-brain-unload").apply { isDaemon = true }.start()
    }

    /** The timings of the last generation, so the panel can report first-token time and rate. */
    @Volatile private var lastGen: com.builder.htmlapp.localbrain.ReplyMetrics? = null

    /**
     * Answers from the phone. Blocking on purpose: the page is waiting for this reply and the caller
     * already shows "بيفكر". A failure comes back as {ok:false, reason} and never as an empty answer.
     */
    @JavascriptInterface
    fun ask(system: String, user: String): String =
        if (!trusted.ok()) "" else awaitJob("ask", system, user, GEN_DEADLINE_MS)

    /** The generation itself. Runs on the bridge thread, never on the page's thread. */
    /**
     * المحرك اللي بيخدم الرد دلوقتي: اللي فتحي اختاره، والافتراضي llama.cpp.
     * الاتنين بيرجّعوا [LocalBrainManager]، فالمسار اللي فوق ما بيفرقش — الفرق في المصنع.
     */
    private fun engineManager(): LocalBrainManager =
        if (EngineChoice.get(app) == EngineKind.LITERTLM) LocalBrain.manager(app)
        else GgufBrain.manager(app)

    /**
     * The engine that is running right now, or null - read-only.
     *
     * The status line must never build or switch a manager: `engineManager()` reads the live tier, and
     * that read can flip the tier and unload the running engine, which is how the screen came to say
     * NOT_LOADED while a generation was still answering (31 December).
     */
    private fun currentManager(): LocalBrainManager? =
        try {
            if (EngineChoice.get(app) == EngineKind.LITERTLM) LocalBrain.current() else GgufBrain.current()
        } catch (_: Throwable) { null }

    /** A load in progress, so "still running" is not read as "stuck". */
    private fun engineLoading(): Boolean =
        /* ٣١ ديسمبر (مراجعة): القراءة مايتعملش فيها مدير جديد ولا عدّاد تحميل بيتزوّد —
           بنقرا المدير اللي موجود فعلًا. */
        try {
            val m = if (EngineChoice.get(app) == EngineKind.LITERTLM) LocalBrain.current() else GgufBrain.current()
            m?.state == BrainState.LOADING
        } catch (_: Throwable) { false }

    private fun askNow(system: String, user: String): String {
        val out = JSONObject()
        val started = System.currentTimeMillis()
        try {
            val pin = GgufBrain.chosen(app)
            /* تذكرة الجيل بتتفتح هنا، قبل التوليد: أي إلغاء قديم مابيلغيش الرد ده. */
            GgufBrain.beginGeneration()
            /* عامل علّق: الرسالة بتظهر للمستخدم فورًا، والحجز فاضل مكانه — ممنوع الرفض الصامت
               وممنوع نبدأ تحميل أو استدلال تاني وهو ممكن يكون لسه شغال (بيان، ٣١ ديسمبر). */
            GgufBrain.hungMessage()?.let { msg ->
                out.put("ok", false)
                out.put("reason", msg)
                out.put("kind", FailureKind.ENGINE.name)
                out.put("tier", pin.tier)
                out.put("hung", true)
                return out.toString()
            }
            val mgr = engineManager()
            when (val r = mgr.generate(system.ifBlank { null }, user)) {
                is GenResult.Ok -> {
                    lastGen = r.metrics
                    val text = r.text.trim()
                    out.put("ok", text.isNotEmpty())
                    out.put("text", text)
                    out.put("ms", r.metrics.totalMs)
                    out.put("tier", pin.tier)
                    out.put("unknown", text.isEmpty() || isUnsure(text))
                    if (text.isEmpty()) out.put("reason", "reply was empty")
                }
                is GenResult.Failed -> {
                    out.put("ok", false)
                    out.put("reason", r.reason)
                    out.put("kind", r.kind.name)
                    out.put("tier", pin.tier)
                }
            }
        } catch (t: Throwable) {
            try {
                out.put("ok", false)
                /* المحرك بيتلغي لما التير يتغيّر تحت الشغل. الرد لازم يقول كده بكلام، مش استثناء خام
                   يسيب المستخدم مستني ردًا مستحيل (٣١ ديسمبر). */
                if (t.javaClass.simpleName.contains("Cancelled")) {
                    out.put("ok", false)
                    out.put("kind", "CANCELLED")
                    out.put("reason", "اتلغى الرد لأن الموديل اتغيّر وهو شغال — اسأل تاني")
                } else {
                    out.put("reason", t.javaClass.simpleName + ": " + (t.message ?: ""))
                }
            } catch (_: Throwable) {}
        }
        try { out.put("elapsedMs", System.currentTimeMillis() - started) } catch (_: Throwable) {}
        /* Said in words when the answer comes from a different tier than the one he picked, because
           that is the difference he would otherwise have to read a log to find. */
        try {
            val ran = GgufBrain.chosen(app).tier
            val stored = GgufBrain.tierOverride(app)
            if (stored != null && stored != ran) {
                out.put(
                    "tierNote",
                    "شغلت الموديل " + ran + " مش " + stored + "، لأنه هو اللي موجود على الموبايل وبيقدر يشتغل في الرام الحالية."
                )
            }
        } catch (_: Throwable) {}
        return out.toString()
    }

    /**
     * Answer strictly out of the books. The walk decides whether the books cover the question; if
     * they do not, the model is never called and the app says so plainly.
     */
    @JavascriptInterface
    fun askBooks(question: String): String =
        if (!trusted.ok()) "" else awaitJob("books", "", question, WALK_DEADLINE_MS)

    private fun askBooksNow(question: String): String = try {
        lastGen = null
        /* The passages are the answer: the walk found the words, so the owner reads them. No model
           runs on this path, so a generation cannot fail here and the books cannot come back empty. */
        com.builder.htmlapp.brain.BrainAnswer.answer(app, question)
    } catch (t: Throwable) {
        "{\"ok\":false,\"reason\":\"" + t.javaClass.simpleName + ": " +
            (t.message ?: "").replace("\\", " ").replace("\"", " ") + "\"}"
    }

    /**
     * The same question, answered by the on-device model instead of the passage text.
     *
     * This is the optional mode, called by name from the page: the books path never depends on a
     * generation, so a model that is slow, out of context or not installed cannot make the main
     * answer fail.
     */
    @JavascriptInterface
    fun askBooksModel(question: String): String =
        if (!trusted.ok()) "" else awaitJob("booksModel", "", question, GEN_DEADLINE_MS)

    private fun askBooksModelNow(question: String): String = try {
        lastGen = null
        val s = com.builder.htmlapp.brain.BrainAnswer.answer(
            ctx = app,
            question = question,
            generate = { system, user ->
                GgufBrain.beginGeneration()
                when (val r = engineManager().generate(system.ifBlank { null }, user)) {
                    is GenResult.Ok -> { lastGen = r.metrics; r.text }
                    is GenResult.Failed -> throw IllegalStateException(r.reason)
                }
            },
            useModel = true
        )
        mergeGen(s)
    } catch (t: Throwable) {
        "{\"ok\":false,\"reason\":\"" + t.javaClass.simpleName + ": " +
            (t.message ?: "").replace("\\", " ").replace("\"", " ") + "\"}"
    }

    /**
     * The walk's own JSON, plus the timings of the generation behind it. Token counts are not exposed
     * by the runtime, so the rate is characters per second - a measured number, not a guess.
     */
    private fun mergeGen(s: String): String = try {
        val o = JSONObject(s)
        lastGen?.let { m ->
            o.put("firstMs", m.firstChunkMs)
            o.put("totalMs", m.totalMs)
            o.put("chunks", m.chunks)
            o.put("chars", m.chars)
            o.put("charsPerSec", m.charsPerSec ?: 0.0)
        }
        o.toString()
    } catch (_: Throwable) { s }

    /** Short device and brain facts for the debug strip: the tier is picked from these numbers. */
    @JavascriptInterface
    fun facts(): String = if (trusted.ok()) try {
        val pin = GgufBrain.chosen(app)
        val mgr = engineManager()
        val totalGb = String.format(java.util.Locale.US, "%.1f", AndroidProbes.totalRamBytes(app) / 1_073_741_824.0)
        val availRam = AndroidProbes.availRamBytes(app)
        "dev=${Build.MODEL} ram=${totalGb}G free=${availRam / (1024 * 1024)}M" +
            " ov=${GgufBrain.tierOverride(app) ?: "auto"} tier=${pin.tier} held=${GgufBrain.pinForJob(app).tier}" +
            " ctxCeil=${ContextBudget.ceiling(availRam)}${ContextBudget.diagNote(availRam)}" +
            " brain=${mgr.state.name}#${mgr.id} job=${running().ifEmpty { "-" }}" +
            " aband=${abandonedJobs.get()},superseded=${supersededJobs.get()}" +
            " tiers=${tierFacts()}" +
            (mgr.lastReplyMetrics?.let { " last=${it.totalMs}ms" } ?: "")
    } catch (t: Throwable) {
        "dev=? brain=?"
    } else ""

    /**
     * What is on disk for each tier, and whether it is certainly complete: the one line that tells a
     * stale pin from a missing file from a file that is there but not whole. Bytes on disk first,
     * then "+c" when the header walk accepted it, "-part" when the bytes are there but the file is not
     * whole. A tier with nothing on disk reads 0.
     */
    private fun tierFacts(): String = try {
        BrainPins.ALL.joinToString(",") { p ->
            val f = GgufBrain.modelFile(app, p)
            val have = if (f.isFile) f.length() else 0L
            val mark = when {
                have <= 0L -> ""
                GgufCheck.complete(f, p) -> "+c"
                else -> "-part"
            }
            p.tier + ":" + have + mark
        }
    } catch (t: Throwable) {
        "?"
    }

    private fun isUnsure(text: String): Boolean {
        val t = text.trim()
        if (t.length < 3) return true
        return UNSURE.any { t.startsWith(it) }
    }

    /* ===== المساحة: أرقام حقيقية من الملفات نفسها، وتنضيف المؤقت (٢٦ ديسمبر) =====
     *
     * فتحي: «التطبيق ٦ جيجا — الستة دول بتوع إيه». الشاشة بقت تاخد الأرقام من هنا: كل مجلد
     * وحجمه من `File.length()`، والفاضي من `StatFs`. والتنضيف بيمسح المؤقت بس، وبعد ما يحسب
     * اللي هيتحرر ويقوله قبل ما يدوس. */

    private fun modelsDir(): File = File(app.getExternalFilesDir(null) ?: app.filesDir, StoragePlan.MODELS)
    private fun knowledgeDir(): File = File(app.filesDir, StoragePlan.KNOWLEDGE)
    private fun embedDir(): File = File(app.filesDir, StoragePlan.EMBED)
    private fun avatarDir(): File = File(app.filesDir, StoragePlan.AVATAR)
    private fun sufiRoots(): List<File> = com.builder.htmlapp.sufi.SufiPackInstaller.roots(app)
    private fun stagedApk(): File = File(File(app.cacheDir, "apk-gate"), "staged.apk")

    /** فيه تنزيل موديل شغال دلوقت؟ ساعتها `.part` بتاعه مابيتلمسش. */
    private fun modelDownloading(): Boolean = try {
        /* العلم اللي بينزّل فعلًا هو بتاع GGUF في `nova_gguf_brain`، وLiteRT-LM في `nova_brain_model`.
           قراية `BrainModelInstall.state()` هنا كانت بتقرا وتعمل بصمة على ملف Qwen القديم (٩٧٧ ميجا)
           في كل مرة تفتح فيها شاشة المساحة، فالصفحة كانت تتجمّد ٧–٢٠ ثانية. المطلوب هنا علم التنزيل
           بس، والقراية دي رخيصة. */
        DownloadFlags.running(
            ModelDownloadService.isRunning(),
            GgufBrain.prefs(app).getBoolean("downloading", false),
            BrainModelInstall.downloadingFlag(app)
        )
    } catch (_: Throwable) { false }

    /** الأجزاء بتتمسح بس لما القاعدة تكون اتجمّعت فعلًا (`salma.db` موجودة). */
    private fun storageTemps(downloading: Boolean): List<File> = StoragePlan.temps(
        models = modelsDir(),
        knowledge = knowledgeDir(),
        cache = app.cacheDir,
        files = app.filesDir,
        stagedApk = stagedApk(),
        downloading = downloading,
        dbAssembled = File(knowledgeDir(), "salma.db").isFile,
        sufiRoots = sufiRoots(),
        sufiReady = try { com.builder.htmlapp.sufi.SufiPackInstaller.isReady(app) } catch (_: Throwable) { false },
        sufiInstalling = try { com.builder.htmlapp.sufi.SufiPackInstaller.isInstalling() } catch (_: Throwable) { true }
    )

    /** المؤقتات مجمّعة بالجزء — الشاشة بتعرض كل جزء بحجمه وزراره. */
    private fun storageParts(downloading: Boolean): LinkedHashMap<String, List<File>> = StoragePlan.groupParts(
        temps = storageTemps(downloading),
        models = modelsDir(),
        cache = app.cacheDir,
        sufiRoots = sufiRoots(),
        stagedApk = stagedApk()
    )

    @JavascriptInterface
    fun storageJson(): String {
        if (!trusted.ok()) return ""
        return try {
            val downloading = modelDownloading()
            val sizes = StoragePlan.sizes(
                modelsDir(), knowledgeDir(), embedDir(), avatarDir(), sufiRoots(), app.cacheDir,
                File(app.cacheDir, "apk-gate"), app.filesDir
            )
            val temps = storageTemps(downloading)
            val free = AndroidProbes.freeBytes(modelsDir())
            val extra = JSONObject()
                .put("downloading", downloading)
                .put("freeMb", if (free < 0L) -1L else free / (1024 * 1024))
                .put("tempBytes", StoragePlan.tempBytes(temps))
                .put("tempCount", temps.size)
                .put("parts", partsJson(temps))
            StoragePlan.json(sizes, extra).toString()
        } catch (t: Throwable) {
            "{\"error\":" + jsQuote(t.message ?: "فشل قراءة المساحة") + "}"
        }
    }

    @JavascriptInterface
    fun storageClean(): String {
        if (!trusted.ok()) return ""
        return try {
            val temps = storageTemps(modelDownloading())
            val (freed, kept) = StoragePlan.clean(temps)
            JSONObject()
                .put("ok", true)
                .put("freed", freed)
                .put("kept", org.json.JSONArray(kept))
                .toString()
        } catch (t: Throwable) {
            "{\"ok\":false,\"why\":" + jsQuote(t.message ?: "فشل التنضيف") + "}"
        }
    }

    /** حجم وعدد ملفات كل جزء — نفس التجميع اللي المسح بيستخدمه، فالأرقام ماتكدبش. */
    private fun partsJson(temps: List<File>): JSONObject {
        val groups = StoragePlan.groupParts(temps, modelsDir(), app.cacheDir, sufiRoots(), stagedApk())
        val o = JSONObject()
        for (k in StoragePlan.PART_KEYS) {
            val fs = groups[k] ?: emptyList<File>()
            o.put(k, JSONObject().put("bytes", StoragePlan.tempBytes(fs)).put("count", fs.size))
        }
        return o
    }

    /**
     * مسح جزء واحد بس (كاش / بقايا موديلات / لوجات قديمة / APK قديم / نسخ المكتبة).
     * مفتاح غلط = مفيش مسح. النشط والمكتبة الشغالة مش من ضمن الأجزاء أصلاً.
     */
    @JavascriptInterface
    fun storageDeletePart(key: String): String {
        if (!trusted.ok()) return ""
        val k = key.trim()
        if (!StoragePlan.PART_KEYS.contains(k)) {
            return JSONObject().put("ok", false).put("why", "جزء غير معروف").toString()
        }
        return try {
            val groups = storageParts(modelDownloading())
            val files = groups[k] ?: emptyList<File>()
            if (files.isEmpty()) {
                return JSONObject().put("ok", true).put("key", k).put("freed", 0L)
                    .put("count", 0).put("kept", org.json.JSONArray()).toString()
            }
            val (freed, kept) = StoragePlan.clean(files)
            JSONObject().put("ok", true).put("key", k).put("freed", freed)
                .put("count", files.size).put("kept", org.json.JSONArray(kept)).toString()
        } catch (t: Throwable) {
            "{\"ok\":false,\"why\":" + jsQuote(t.message ?: "فشل مسح الجزء") + "}"
        }
    }

    companion object {
        /**
         * الـWebView الحالية، عشان خدمة التنزيل تبلّغ الصفحة وهي مش جوه الـActivity. مرجع ضعيف
         * بطبيعته: لما الصفحة تروح، النداء بيبقى لا شيء بدل ما يمسك Activity ميتة.
         */
        @Volatile
        private var liveWeb: java.lang.ref.WeakReference<WebView>? = null

        @JvmStatic
        fun attachWeb(w: WebView?) {
            liveWeb = if (w == null) null else java.lang.ref.WeakReference(w)
        }

        @JvmStatic
        fun postGlobal(js: String) {
            try {
                val w = liveWeb?.get() ?: return
                w.post { try { w.evaluateJavascript(js, null) } catch (_: Throwable) {} }
            } catch (_: Throwable) {}
        }

        @JvmStatic
        fun jsQuoteForService(s: String): String = jsQuote(s)

        /** Shared across activity recreation because LocalBrain's native engine is process-wide. */
        private val processNativeWorkSlot = LocalJobSlot()

        /**
         * How long the old blocking shape may wait before it answers without the phone's brain.
         *
         * The walk is a local SQLite lookup: on the shipped corpus (20,568 passages) a full text scan
         * takes about 100 ms on a desktop, so eight seconds is already a broken walk. A generation is
         * real CPU work on a small phone, so it gets a minute and a quarter. Neither is a cancellation:
         * the job keeps running, and the next question is told the phone is busy.
         */
        /**
         * How long the walk gets before the app itself gives up on it. A walk that has not answered
         * in 25 s is not going to: it is retrieval over a local database, and the slow part of a
         * books answer was never the walk. The page waits a little longer than this
         * (BRAIN_WALK_MS, 30 s) so the app always answers first and the page never abandons a job
         * the app still believes in.
         */
        const val WALK_DEADLINE_MS = 25_000L
        const val GEN_DEADLINE_MS = 75_000L

        /**
         * How long a job may hold the one slot before the next question retires it. Above the answer
         * deadline the page uses, so a slow answer that is still wanted is not thrown away, and far
         * below the minutes a wedged engine can sit there.
         */
        const val JOB_STALE_MS = 95_000L
        /**
         * كم الـworker يستنى الـslot قبل ما يرد «مستني دوره».
         *
         * التوليد اللي جوّه النيتف مابيتقطعش، فالانتظار ده مش تجميد للواجهة: الـworker بيستنى
         * على خيط الـbridge والصفحة بتـpoll زي ما هي (٣١ ديسمبر).
         */
        const val JOB_QUEUE_WAIT_MS = 45_000L

        /**
         * A job older than this has outlived every wait the page has, so a refusal to start the next
         * one is no longer "wait a moment": the honest answer is that the app is stuck and needs to be
         * closed and reopened.
         */
        const val WEDGE_MS = 90_000L

        /**
         * مهمة عدّت المدة دي من غير ولا توكن واحد مش "بتفكر": إما الموديل بيتحمّل (وده مش توليد)
         * أو النداء الأصلي واقف. ٩٠ ثانية كانت بتخلي الرد ده يظهر بعد ما المستخدم يكون قفل
         * التطبيق، فالعتبة بقت على أول توكن مش على المهمة كلها.
         */
        const val FIRST_TOKEN_MS = 25_000L

        /** The exact phrases the prompt asks for when the phone's model does not know. */
        val UNSURE = listOf("مش متأكد", "مش عارف", "معرفش", "I don't know", "I am not sure")

        private fun jsQuote(s: String): String {
            val b = StringBuilder("\"")
            for (c in s) {
                when (c) {
                    '"' -> b.append("\\\"")
                    '\\' -> b.append("\\\\")
                    '\n' -> b.append("\\n")
                    '\r' -> b.append("\\r")
                    '\t' -> b.append("\\t")
                    else -> if (c < ' ') b.append("\\u%04x".format(c.code)) else b.append(c)
                }
            }
            return b.append("\"").toString()
        }
    }
}

/**
 * Whether "still running" has become "stuck".
 *
 * Loading the model into RAM produces no tokens either, so a slow load read exactly like a wedged
 * call and the page told the owner to close and reopen the app while it was only loading. A load is
 * never stuck: only a call that has outlived every wait the page has, or one that has produced no
 * token for FIRST_TOKEN_MS, is.
 */
internal fun wedgedNow(ageMs: Long, tokens: Int, loading: Boolean): Boolean {
    if (loading) return false
    return ageMs >= NovaBrain.WEDGE_MS || (ageMs >= NovaBrain.FIRST_TOKEN_MS && tokens == 0)
}
