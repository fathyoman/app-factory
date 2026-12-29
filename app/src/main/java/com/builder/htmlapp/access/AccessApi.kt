package com.builder.htmlapp.access

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.webkit.JavascriptInterface
import com.builder.htmlapp.engine.NovaCatalog
import com.builder.htmlapp.shizuku.ShizukuExec
import com.builder.htmlapp.engine.GateCategory
import com.builder.htmlapp.engine.GateEffect
import com.builder.htmlapp.engine.NovaGate
import com.builder.htmlapp.engine.PromiseLedger
import com.builder.htmlapp.engine.TextBody
import org.json.JSONArray
import org.json.JSONObject
import com.builder.htmlapp.NovaMemory
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * ============================ the access layer ============================
 *
 * One module, one job: get Nova a shell on its own phone, and answer honestly about what happened.
 * It owns the pairing, the connection, the permission screen's data, the command allowlist and the
 * audit log, and nothing above it needs to know how any of that works. The page talks to one object,
 * registered as `NovaBridge`, and gets answers, not guesses.
 *
 * The only unrooted door on Android 11+ is the adb daemon the owner already has: pair once over
 * wireless debugging, after which the daemon trusts Nova's key and every later connection is silent.
 * Commands then run as the shell user (uid 2000), which is what `pm grant`, `appops set`, `am start`
 * and `settings put` need. No root, no device-owner provisioning step.
 *
 * The shape the owner asked for, and the shape this must keep:
 *   open the screen -> the wireless-debugging page opens and the code notification is already in the
 *   top bar -> type the six digits there -> tap send -> connected. One page, no hunting, no waiting.
 *
 * Rules this module keeps, because breaking one of them is what made the old layer untrustworthy:
 *   - a result is reported from what the command actually did; a refusal and an unreachable bridge
 *     are failures, never grants;
 *   - nothing that talks to the phone runs on the page thread (start a job, poll for the answer);
 *   - every failure says what went wrong, in Arabic, on the screen: there is no log to read;
 *   - the connection never depends on mDNS alone: the port the owner types reaches connect as well
 *     as pair.
 * =========================================================================
 *
 * What the page can ask the bridge to do. Every call lands on [Access], which refuses anything
 * outside [AccessPolicy] before it reaches the shell, and writes what it did to the audit log.
 *
 * Anything that talks to the phone runs on a worker: the page's call into Java blocks the page, so a
 * connect that waits twenty seconds there is a frozen screen. Those calls start a job and the page
 * polls for the answer.
 */
class AccessApi(private val activity: Activity, private val trusted: TrustedCaller) {

    private val app get() = activity.applicationContext

    init {
        // The broker is the only door above the transport; it is told which app it works for once.
        Broker.attach(activity.applicationContext)
        // The wireless-debugging bridge first, Shizuku as the quiet second door. The router picks per
        // call, so a phone without Shizuku keeps working on the bridge with no wait and no command
        // left undone.
        Broker.use(Doors)
        // After a reboot the pairing is still there; the connection is not. One silent attempt here is
        // what makes opening the app enough.
        autoReconnect()
    }

    /** The last silent connect attempt, for the screen to show without asking again. */
    @Volatile private var autoNote: String = ""
    @Volatile private var autoTried: Boolean = false

    /**
     * One quiet connect when the app opens. No dialog and no screen: the answer is a line the bridge
     * screen can show when the owner looks, and the retry is cheap because [Access] remembers a recent
     * failure instead of waiting out the timeout again.
     */
    private fun autoReconnect() {
        if (autoTried) return
        autoTried = true
        if (!Access.isPaired(app)) return
        if (Access.isConnected(app)) {
            autoNote = "متوصل"
            return
        }
        val t = Thread({
            val ok = Access.connect(app, 12_000L)
            autoNote = if (ok) "اتوصلت لوحدها" else Access.lastWhy.ifBlank { "مش متوصل" }
        }, "nova-auto-connect")
        t.isDaemon = true
        t.start()
    }

    private class Job {
        @Volatile var done = false
        @Volatile var text = ""
    }

    private val jobs = ConcurrentHashMap<String, Job>()

    /** Starts slow work off the page thread and answers "pending" so the page keeps drawing. */
    private fun start(key: String, work: () -> String): String {
        val running = jobs[key]
        if (running != null && !running.done) return JSONObject().put("pending", true).toString()
        val job = Job()
        jobs[key] = job
        val t = Thread({
            job.text = try {
                work()
            } catch (x: Throwable) {
                "فشل: " + (x.message ?: x.javaClass.simpleName)
            }
            job.done = true
        }, "nova-bridge")
        t.isDaemon = true
        t.start()
        return JSONObject().put("pending", true).toString()
    }

    /** The answer to a started job, or pending while it is still running. */
    private fun poll(key: String): String {
        val job = jobs[key]
        val out = JSONObject()
        if (job == null || !job.done) return out.put("pending", true).toString()
        out.put("pending", false)
        out.put("done", true)
        out.put("text", job.text)
        return out.toString()
    }

    @JavascriptInterface
    fun statusJson(): String {
        if (!trusted.ok()) return ""
        val out = JSONObject()
        try {
            val connected = Access.isConnected(app)
            out.put("paired", Access.isPaired(app))
            out.put("connected", connected)
            out.put("codeReady", PairingCodeWatcher.code.isNotBlank())
            out.put("code", PairingCodeWatcher.code)
            out.put("pairPort", PairingCodeWatcher.port)
            out.put("uid", if (connected) Access.shell(app, "id").trim() else "")
            out.put("caps", JSONArray(AccessPolicy.CAPABILITIES))
            out.put("limits", JSONArray(AccessPolicy.LIMITS))
            out.put("why", Access.lastWhy)
            out.put("notif", PairingCodeWatcher.isEnabled(app))
            out.put("notifAllowed", PairingNotify.allowed(app))
            out.put("auto", autoNote)
            // Which door runs the commands right now, why, and what to do about it when it is the bridge.
            try { out.put("door", Doors.status()) } catch (_: Throwable) {}
        } catch (t: Throwable) {
            try { out.put("error", t.javaClass.simpleName + ": " + (t.message ?: "")) } catch (_: Throwable) {}
        }
        return out.toString()
    }

    /**
     * Asks for the Shizuku grant. Nova has no Shizuku provider, so the in-app request usually cannot
     * be made; the answer is then the sentence that tells the owner to open the Shizuku app and grant
     * Nova there, instead of a request that quietly does nothing.
     */
    @JavascriptInterface
    fun shizukuPermission(): String = if (trusted.ok()) Doors.requestPermission() else ""

    /** The door line on its own, for a screen that only wants that. */
    @JavascriptInterface
    fun doorJson(): String = if (trusted.ok()) Doors.status().toString() else ""

    /**
     * The owner's confirmation for one Labs action: the page asks him, then calls this, then runs it.
     * A destructive tool without this is refused natively, so the confirmation cannot be skipped by a
     * page bug.
     */
    @JavascriptInterface
    fun confirmLabs(id: String, arg: String, undo: Boolean): String {
        if (!trusted.ok()) return ""
        Labs.approve(id, arg, undo)
        return ""
    }

    /**
     * The capability register: one row per capability, what it needs, and how it stands on this phone
     * right now. The screen reads this instead of guessing, so "not available" becomes "needs root" or
     * "needs wireless debugging" with the step that fixes it.
     */
    @JavascriptInterface
    fun capabilitiesJson(): String {
        if (!trusted.ok()) return ""
        val live = CapabilityRegistry.DeviceState(
            sdkInt = Build.VERSION.SDK_INT,
            bridgePaired = Access.isPaired(app),
            bridgeConnected = Access.isConnected(app),
            shizukuReady = runCatching { ShizukuExec.attach(app); ShizukuExec.probe() == null }.getOrDefault(false),
            rootReady = RootShell.available(),
            accessibilityOn = com.builder.htmlapp.NovaAccessibilityService.instance != null
        )
        val arr = JSONArray()
        for (e in CapabilityRegistry.all()) {
            arr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("title", e.title)
                    .put("need", CapabilityRegistry.needName(e.need))
                    .put("doors", JSONArray(CapabilityRegistry.doors(e)))
                    .put("risk", e.risk)
                    .put("state", CapabilityRegistry.state(e, live).name.lowercase())
                    .put("stateLine", CapabilityRegistry.stateLine(CapabilityRegistry.state(e, live)))
                    .put("step", e.step)
            )
        }
        /* Publish the actual transport facts as well as the derived capability states.
           A shell capability can be READY through wireless debugging, Shizuku, or root;
           READY alone must never be described as proof that wireless debugging is connected. */
        val transports = JSONObject()
            .put("wireless_debugging", JSONObject()
                .put("paired", live.bridgePaired)
                .put("connected", live.bridgeConnected))
            .put("shizuku", JSONObject().put("ready", live.shizukuReady))
            .put("root", JSONObject().put("ready", live.rootReady))
            .put("accessibility", JSONObject().put("enabled", live.accessibilityOn))
        return JSONObject()
            .put("capabilities", arr)
            .put("summary", JSONObject(CapabilityRegistry.summary(live)))
            .put("transports", transports)
            .toString()
    }

    /** Opens the wireless-debugging screen, which is where the pairing code appears. */
    @JavascriptInterface
    fun openDevSettings() {
        if (!trusted.ok()) return
        try {
            activity.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Throwable) {}
    }

    /** Asks for notification access, which is how the pairing code is read without typing. */
    @JavascriptInterface
    fun openNotifAccess() {
        if (!trusted.ok()) return
        try {
            // The listener switches itself off once it has been used, so it is switched back on
            // before the screen opens; otherwise the notification arrives with nobody reading it.
            PairingCodeWatcher.enable(app)
            activity.startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Throwable) {}
    }

    /** Connects on the port the wireless-debugging screen prints, for when discovery finds nothing. */
    @JavascriptInterface
    fun connectPort(port: Int): String = if (trusted.ok()) Access.connectPort(app, port) else ""

    /** Starts a connect on the worker so the page never waits on it. */
    @JavascriptInterface
    fun connectStart(): String = if (!trusted.ok()) "" else start("connect") {
        if (Access.connect(app, 12_000L)) "اتوصل" else Access.lastWhy.ifBlank { Access.NOT_CONNECTED }
    }

    @JavascriptInterface
    fun connectPoll(): String = if (trusted.ok()) poll("connect") else ""

    @JavascriptInterface
    fun pairWith(code: String, port: Int): String {
        if (!trusted.ok()) return ""
        val out = Access.pair(app, port, code)
        if (out == "اتربط") PairingCodeWatcher.disable(app)
        return out
    }

    /** Opens the wireless-debugging page itself, and falls back to the developer options. */
    @JavascriptInterface
    fun openWirelessDebugging() {
        if (!trusted.ok()) return
        for (cls in listOf(
            "com.android.settings.Settings\$WirelessDebuggingActivity",
            "com.android.settings.development.WirelessDebuggingActivity",
            "com.android.settings.Settings\$DevelopmentSettingsDashboardActivity"
        )) {
            try {
                activity.startActivity(
                    Intent().setClassName("com.android.settings", cls)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                return
            } catch (_: Throwable) {
            }
        }
        openDevSettings()
    }

    /**
     * Posts the notification with the code field, which is the one step the owner asked to have on the
     * screen he lands on. Android 13 needs the notification grant for it to be visible at all.
     */
    @JavascriptInterface
    fun postPairNotification(): String {
        if (!trusted.ok()) return ""
        if (Build.VERSION.SDK_INT >= 33 && !PairingNotify.allowed(app)) {
            try {
                activity.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 4201)
            } catch (_: Throwable) {
            }
            return "سماح الإشعارات مطلوب عشان خانة الكود تظهر في الشريط فوق. وافق، وبعدها دوس إقران تاني."
        }
        PairingPortDiscovery.start(app)
        PairingCodeWatcher.enable(app)
        PairingNotify.post(app)
        return "الإشعار في الشريط فوق. افتحه، اكتب الكود السداسي، ودوس إرسال."
    }

    /**
     * The whole pairing step in one tap, in the shape the owner asked for: the wireless-debugging page
     * opens, the code notification is already in the top bar, and the send mark on it pairs.
     */
    @JavascriptInterface
    fun pairOneTap(): String {
        if (!trusted.ok()) return ""
        return try {
            val note = postPairNotification()
            // The whole run, not just the click: read the code off the screen, pair, connect and say
            // what happened. The notification stays as the manual fallback when accessibility is off.
            Pairing.start(app) { }
            openWirelessDebugging()
            note
        } catch (t: Throwable) {
            "مش قادر أبدأ: " + t.javaClass.simpleName
        }
    }

    /** اللي بيحصل دلوقتي في الإقران، عشان الصفحة تعرضه من غير ما تسأل تاني. */
    @JavascriptInterface
    fun pairStatusJson(): String {
        if (!trusted.ok()) return ""
        val out = JSONObject()
        try {
            out.put("stage", Pairing.stage)
            out.put("running", Pairing.running)
            out.put("port", PairingPortDiscovery.port)
            out.put("paired", Access.isPaired(app))
            out.put("connected", Access.isConnected(app))
            out.put("a11y", com.builder.htmlapp.NovaAccessibilityService.instance != null)
            out.put("why", Pairing.why)
            out.put("notif", PairingCodeWatcher.isEnabled(app))
        } catch (_: Throwable) {}
        return out.toString()
    }

    /** شاشة صلاحية الوصول، لو كانت مقفولة. */
    @JavascriptInterface
    fun openAccessibilitySettings() {
        if (!trusted.ok()) return
        try {
            activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Throwable) {}
    }

    /** Uses the code the watcher read from the notification, so nothing is typed. */
    @JavascriptInterface
    fun pairAuto(): String {
        if (!trusted.ok()) return ""
        val code = PairingCodeWatcher.code
        val port = PairingCodeWatcher.port
        if (code.isBlank() || port <= 0) {
            return if (!PairingCodeWatcher.isEnabled(app))
                "قراية الكود من الإشعار مقفولة. دوس «سماح بالإشعارات» الأول، أو اكتب الكود تحت."
            else
                "مفيش كود اتقرا لسه. سيب شاشة الإقران مفتوحة والكود ظاهر، أو اكتبه تحت."
        }
        val out = Access.pair(app, port, code)
        if (out == "اتربط") PairingCodeWatcher.disable(app)
        return out
    }

    @JavascriptInterface
    fun connectNow(): Boolean = if (trusted.ok()) Access.connect(app) else false

    @JavascriptInterface
    fun forget(): String {
        if (!trusted.ok()) return ""
        Access.forget(app)
        return "اتلغى الربط"
    }

    /** Every app on the phone, so the permission screen can list them. */
    @JavascriptInterface
    fun appsJson(): String {
        if (!trusted.ok()) return ""
        val arr = JSONArray()
        try {
            val pm = app.packageManager
            val self = app.packageName
            for (info in pm.getInstalledApplications(0)) {
                if (info.packageName == self) continue
                arr.put(
                    JSONObject()
                        .put("pkg", info.packageName)
                        .put("label", pm.getApplicationLabel(info).toString())
                        .put("system", (info.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0)
                )
            }
        } catch (_: Throwable) {}
        return arr.toString()
    }

    /**
     * One app's permissions. Starts the read on a worker and answers "pending": the page polls
     * [permsPoll]. Reading the special ops means one shell round trip each, and waiting for eight of
     * them on the page's own thread is what made this screen look dead.
     */
    @JavascriptInterface
    fun permsJson(pkg: String): String = if (trusted.ok()) start("perms:$pkg") { permsNow(pkg) } else ""

    @JavascriptInterface
    fun permsPoll(pkg: String): String = if (trusted.ok()) poll("perms:$pkg") else ""

    private fun permsNow(pkg: String): String {
        val out = JSONObject()
        val runtime = JSONArray()
        val ops = JSONArray()
        try {
            val pm = app.packageManager
            val info = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)
            val requested = info.requestedPermissions ?: emptyArray()
            for (p in requested) {
                val granted = pm.checkPermission(p, pkg) == PackageManager.PERMISSION_GRANTED
                val danger = try {
                    (pm.getPermissionInfo(p, 0).protectionLevel and 0xf) ==
                        android.content.pm.PermissionInfo.PROTECTION_DANGEROUS
                } catch (_: Throwable) { false }
                if (!danger && !granted) continue
                runtime.put(JSONObject().put("perm", p).put("label", arabicPerm(p)).put("granted", granted).put("danger", danger))
            }
            val connected = Access.isConnected(app) || Access.connect(app, 8_000L)
            for (op in OPS) {
                if (!connected) {
                    // Nothing is known about the op, and saying "not granted" would be a guess.
                    ops.put(JSONObject().put("op", op.first).put("label", op.second).put("granted", false).put("known", false))
                    continue
                }
                val r = Broker.run(Capability.GET_APPOP, mapOf("pkg" to pkg, "op" to op.first))
                val state = if (r.ok) r.out else ""
                val granted = state.contains("allow", ignoreCase = true) && !state.contains("deny", ignoreCase = true)
                ops.put(
                    JSONObject().put("op", op.first).put("label", op.second)
                        .put("granted", granted).put("known", r.ok)
                )
            }
            out.put("bridge", if (connected) "connected" else "down")
            if (!connected) out.put("error", Access.lastWhy.ifBlank { Access.NOT_CONNECTED })
        } catch (t: Throwable) {
            out.put("error", "مقدرتش أقرا صلاحيات التطبيق: " + (t.message ?: t.javaClass.simpleName))
        }
        out.put("runtime", runtime)
        out.put("ops", ops)
        return out.toString()
    }

    /**
     * Grants every dangerous permission the app declares, then the special ops. Starts on a worker
     * and answers "pending": the page polls [grantPoll].
     */
    @JavascriptInterface
    fun grantAll(pkg: String): String =
        if (!trusted.ok()) ""
        else NovaGate.gatedText(NovaCatalog.DEVICE_COMMAND, NovaGate.args("tool", "grant", "arg", pkg),
            TextBody { start("grant:$pkg") { grantNow(pkg) } })

    @JavascriptInterface
    fun grantPoll(pkg: String): String = if (trusted.ok()) poll("grant:$pkg") else ""

    /**
     * The report comes from what each command actually did. A refused command and a bridge that is
     * not connected are failures here, not grants: this screen used to count both as success.
     */
    private fun grantNow(pkg: String): String {
        val done = ArrayList<String>()
        val failed = ArrayList<Pair<String, String>>()
        try {
            val pm = app.packageManager
            val info = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)
            for (p in info.requestedPermissions ?: emptyArray()) {
                val danger = try {
                    (pm.getPermissionInfo(p, 0).protectionLevel and 0xf) ==
                        android.content.pm.PermissionInfo.PROTECTION_DANGEROUS
                } catch (_: Throwable) { false }
                if (!danger) continue
                if (pm.checkPermission(p, pkg) == PackageManager.PERMISSION_GRANTED) continue
                val r = Broker.run(Capability.GRANT_PERMISSION, mapOf("pkg" to pkg, "perm" to p))
                if (r.ok) done.add(arabicPerm(p)) else failed.add(arabicPerm(p) to r.why)
                // One refusal from a bridge that is not there is the answer for all of them.
                if (!r.ok && !Access.isConnected(app)) break
            }
            if (failed.isEmpty() || Access.isConnected(app)) {
                for (op in OPS) {
                    val r = Broker.run(Capability.SET_APPOP, mapOf("pkg" to pkg, "op" to op.first, "mode" to "allow"))
                    if (r.ok) done.add(op.second) else failed.add(op.second to r.why)
                    if (!r.ok && !Access.isConnected(app)) break
                }
            }
        } catch (t: Throwable) {
            return "فشل: " + (t.message ?: t.javaClass.simpleName)
        }
        jobs.remove("perms:$pkg")
        return GrantReport.line(done, failed)
    }

    @JavascriptInterface
    fun revoke(pkg: String, perm: String): String {
        if (!trusted.ok()) return ""
        // سحب صلاحية من تطبيق برضه فعل على الجهاز: بيعدي على البوابة زي المنح بالظبط.
        return NovaGate.gatedText(NovaCatalog.DEVICE_COMMAND, NovaGate.args("tool", "revoke", "arg", pkg, "perm", perm)) { revokeNow(pkg, perm) }
    }

    private fun revokeNow(pkg: String, perm: String): String {
        val r = if (perm.startsWith("op:")) {
            Broker.run(Capability.SET_APPOP, mapOf("pkg" to pkg, "op" to perm.removePrefix("op:"), "mode" to "deny"))
        } else {
            Broker.run(Capability.REVOKE_PERMISSION, mapOf("pkg" to pkg, "perm" to perm))
        }
        jobs.remove("perms:$pkg")
        return if (r.ok) "اتشالت" else "مقدرتش أشيلها: " + (r.why.ifBlank { r.out }).take(160)
    }

    /** The Labs grid: every tool, what it does in one Arabic line, and how it is undone. */
    @JavascriptInterface
    fun labsJson(): String = if (trusted.ok()) Labs.json() else ""

    /**
     * كل أداة في Labs بتلمس الجهاز (shell كـuid 2000)، فبتعدي على بوابة الموافقة زي أي فعل تاني:
     * التصنيف «أوامر»، والمورد اسم الأداة. مفيش تنفيذ قبل سماح، والجواب نص بيتعرض في الصفحة.
     */
    @JavascriptInterface
    fun labsRun(id: String, arg: String): String =
        if (!trusted.ok()) ""
        else NovaGate.gatedText(NovaCatalog.DEVICE_COMMAND, NovaGate.args("tool", id, "arg", arg),
            TextBody { Labs.run(app, id, arg) })

    @JavascriptInterface
    fun labsUndo(id: String, arg: String): String = if (trusted.ok()) Labs.undo(app, id, arg) else ""

    /**
     * قواعد البوابة الدايمة، للعرض والإلغاء من شاشة الصلاحيات. القراءة والإلغاء مش أفعال على
     * الجهاز، فمش بيعدّوا على البوابة: القاعدة بتحكم على الأفعال، مش على شاشة قواعدها.
     */
    @JavascriptInterface
    fun gateRules(): String {
        if (!trusted.ok()) return "[]"
        val g = NovaGate.gate() ?: return "[]"
        val arr = JSONArray()
        g.rules().forEachIndexed { i, r ->
            val o = JSONObject()
            o.put("i", i)
            o.put("cat", r.category.ar)
            o.put("res", r.resource)
            o.put("state", r.state.ar)
            o.put("args", r.args.entries.sortedBy { it.key }.joinToString("، ") { e ->
                val v = if (e.value.length > 60) e.value.take(60) + "…" else e.value
                e.key + " = " + v
            })
            arr.put(o)
        }
        return arr.toString()
    }

    /**
     * الوعود من الصفحة (٢٤ ديسمبر): نفس منطق أمر «promise» في NovaCommands، من غير مسار تليجرام.
     * بيرجّع نص عربي جاهز للعرض. لو المصدر مش موثوق بيرجّع فاضي، ومش بيرمي استثناء.
     */
    @JavascriptInterface
    fun promiseCommand(arg: String): String {
        if (!trusted.ok()) return ""
        return try {
            PromiseLedger.handle(File(app.filesDir, "promises.json"), arg, System.currentTimeMillis())
        } catch (e: Exception) {
            "مقدرتش أوصل لسجل الوعود."
        }
    }

    /** الذاكرة الدايمة من الصفحة: add / task / lesson / confirm / delete / clear. */
    @JavascriptInterface
    fun memoryCommand(arg: String): String {
        if (!trusted.ok()) return ""
        return try {
            NovaMemory.handle(app, arg)
        } catch (e: Exception) {
            "مقدرتش أوصل للذاكرة."
        }
    }

    /**
     * قرار البوابة قبل أي فعل خطير. بيرجّع {"state":...,"why":...} أو "" لو مفيش بوابة مركّبة
     * أو المدخل مش مفهوم. القرار بيتقال للصفحة، والتنفيذ لسه عندها.
     */
    @JavascriptInterface
    fun gateDecide(cat: String, resource: String, effect: String): String {
        if (!trusted.ok()) return ""
        val g = NovaGate.gate() ?: return ""
        return try {
            val c = GateCategory.values().firstOrNull { it.name.equals(cat.trim(), ignoreCase = true) } ?: return ""
            val e = GateEffect.values().firstOrNull { it.name.equals(effect.trim(), ignoreCase = true) } ?: return ""
            val d = g.decide(c, resource, e)
            JSONObject().put("state", d.state.name).put("why", d.why).toString()
        } catch (ex: Exception) {
            ""
        }
    }

    @JavascriptInterface
    fun gateRevoke(i: Int): String {
        if (!trusted.ok()) return ""
        val g = NovaGate.gate() ?: return "البوابة مش متركّبة"
        return if (g.revoke(i)) "اتشالت. المرة الجاية هتسأل تاني." else "مفيش قاعدة بالرقم ده"
    }

    companion object {
        /** The special permissions shell can switch, with the Arabic the screen shows. */
        val OPS = listOf(
            "SYSTEM_ALERT_WINDOW" to "الظهور فوق التطبيقات",
            "MANAGE_EXTERNAL_STORAGE" to "الوصول لكل الملفات",
            "WRITE_SETTINGS" to "تغيير إعدادات النظام",
            "REQUEST_INSTALL_PACKAGES" to "تثبيت تطبيقات",
            "GET_USAGE_STATS" to "معرفة التطبيقات المستخدمة",
            "READ_NOTIFICATION" to "قراءة الإشعارات",
            "PROJECT_MEDIA" to "تسجيل الشاشة",
            "FINE_LOCATION" to "الموقع الدقيق"
        )

        /** Plain Arabic for the runtime permissions people actually meet. */
        fun arabicPerm(p: String): String = when {
            p.endsWith("CAMERA") -> "الكاميرا"
            p.endsWith("RECORD_AUDIO") -> "الميكروفون"
            p.endsWith("READ_CONTACTS") -> "قراءة جهات الاتصال"
            p.endsWith("WRITE_CONTACTS") -> "تعديل جهات الاتصال"
            p.endsWith("READ_CALENDAR") -> "قراءة التقويم"
            p.endsWith("WRITE_CALENDAR") -> "تعديل التقويم"
            p.endsWith("ACCESS_FINE_LOCATION") -> "الموقع الدقيق"
            p.endsWith("ACCESS_COARSE_LOCATION") -> "الموقع التقريبي"
            p.endsWith("ACCESS_BACKGROUND_LOCATION") -> "الموقع في الخلفية"
            p.endsWith("READ_SMS") -> "قراءة الرسائل"
            p.endsWith("SEND_SMS") -> "إرسال رسائل"
            p.endsWith("READ_CALL_LOG") -> "قراءة سجل المكالمات"
            p.endsWith("CALL_PHONE") -> "إجراء مكالمات"
            p.endsWith("READ_MEDIA_IMAGES") || p.endsWith("READ_EXTERNAL_STORAGE") -> "قراءة الصور والملفات"
            p.endsWith("READ_MEDIA_VIDEO") -> "قراءة الفيديو"
            p.endsWith("READ_MEDIA_AUDIO") -> "قراءة الصوتيات"
            p.endsWith("WRITE_EXTERNAL_STORAGE") -> "الكتابة على التخزين"
            p.endsWith("POST_NOTIFICATIONS") -> "إرسال إشعارات"
            p.endsWith("BODY_SENSORS") -> "حساسات الجسم"
            p.endsWith("ACTIVITY_RECOGNITION") -> "تتبع النشاط"
            p.endsWith("BLUETOOTH_CONNECT") -> "الاتصال بالبلوتوث"
            else -> p.substringAfterLast('.')
        }
    }
}

/**
 * The one line the permission screen shows after a grant run. It never says "done" for something the
 * phone refused, and it names the first refusal with the phone's own reason.
 */
object GrantReport {
    fun line(done: List<String>, failed: List<Pair<String, String>>): String {
        if (done.isEmpty() && failed.isEmpty()) return "مفيش صلاحية محتاجة منح للتطبيق ده."
        if (failed.isEmpty()) return "اتمنح " + done.size + " صلاحية: " + done.take(4).joinToString("، ")
        val first = failed.first()
        val why = first.second.ifBlank { "من غير سبب من الموبايل" }
        val head = if (done.isEmpty()) "مفيش حاجة اتمنحت." else "اتمنح " + done.size + ": " + done.take(3).joinToString("، ") + "."
        val more = if (failed.size > 1) " (وفشل " + failed.size + " كمان)" else ""
        return head + " وفشل " + first.first + ": " + why + more
    }
}
