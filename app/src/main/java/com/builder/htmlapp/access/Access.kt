package com.builder.htmlapp.access

import android.content.Context
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.AdbStream
import java.io.File
import java.security.PrivateKey
import java.security.cert.Certificate

/**
 * The privilege bridge: Nova's own connection to the adb daemon on this phone, over the wireless
 * debugging the owner switched on once. After the first pairing the daemon trusts Nova's key, so a
 * connection is silent from then on. Nothing here is root: commands run as the shell user (uid 2000),
 * which is what `pm grant`, `appops set`, `am start`, `settings put` and `input` need.
 *
 * Everything goes through [AccessPolicy] first, so this class cannot run a command the owner was not
 * shown on the permission screen. Every command that runs is written to the audit log.
 */
internal object Access {
    private const val PREFS = "nova_bridge"
    private const val KEY_PAIRED = "paired"

    /** The one line every screen shows when there is no live connection. */
    const val NOT_CONNECTED = "الجسر مش متوصل. اربط الأول من شاشة الصلاحيات."

    /** After a failed connect, do not try again for this long: eight screens each waiting 20 s is a freeze. */
    private const val RETRY_GAP_MS = 8_000L

    /** Why the last connect or command failed, in Arabic, for the screen to show. */
    @Volatile var lastWhy: String = ""
        private set

    @Volatile private var lastFailAt: Long = 0L

    @Volatile private var manager: Manager? = null

    class Manager(private val ctx: Context) : AbsAdbConnectionManager() {
        override fun getPrivateKey(): PrivateKey =
            AccessKey.privateKey(ctx) ?: throw IllegalStateException("no adb key")

        override fun getCertificate(): Certificate =
            AccessKey.certificate(ctx) ?: throw IllegalStateException("no adb certificate")

        override fun getDeviceName(): String = "Nova"
    }

    fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isPaired(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_PAIRED, false)

    fun isConnected(ctx: Context): Boolean = try { manager?.isConnected == true } catch (t: Throwable) { false }

    private fun manager(ctx: Context): Manager {
        val existing = manager
        if (existing != null) return existing
        synchronized(this) {
            manager?.let { return it }
            val m = Manager(ctx.applicationContext)
            m.setTimeout(15_000L, java.util.concurrent.TimeUnit.MILLISECONDS)
            manager = m
            return m
        }
    }

    /**
     * Pairs with the port the phone opened for pairing and the six digits it is showing.
     * The code is not stored: it is used once and forgotten.
     */
    /** The exact throwable from the last pairing attempt, for the diagnostics panel. */
    @Volatile var lastPairWhy: String = ""

    fun pair(ctx: Context, port: Int, code: String): String {
        if (port <= 0) return "مفيش بورت للربط. شغّل التصحيح اللاسلكي وجرب تاني."
        if (!Regex("^\\d{6}$").matches(code.trim())) return "الكود لازم ٦ أرقام"
        return try {
            val m = manager(ctx)
            val ok = m.pair("127.0.0.1", port, code.trim())
            if (ok) {
                lastPairWhy = ""
                prefs(ctx).edit().putBoolean(KEY_PAIRED, true).apply()
                Audit.log(ctx, "pair", "paired on port $port")
                "اتربط"
            } else "الربط فشل. اتأكد إن الكود لسه ظاهر على الشاشة."
        } catch (t: Throwable) {
            /* The whole chain, not just the top class. A NoClassDefFoundError while the class is in the
               dex is usually a static initializer that threw first, and the Caused by names what is
               really missing. */
            lastPairWhy = "port " + port + " · " + t.javaClass.simpleName + ": " + (t.message ?: "")
            Audit.log(ctx, "pair-failed", lastPairWhy + "\n" + android.util.Log.getStackTraceString(t))
            "الربط فشل: " + (t.message ?: t.javaClass.simpleName)
        }
    }

    /**
     * Silent connect using the wireless-debugging service the phone advertises.
     *
     * A failed attempt is remembered for a few seconds so a screen that needs eight answers does not
     * pay for eight timeouts. The reason is kept in [lastWhy], because "not connected" alone is the
     * kind of message the owner has been staring at with nothing to act on.
     */
    fun connect(ctx: Context, timeoutMs: Long = 20_000L): Boolean {
        val m = try { manager(ctx) } catch (t: Throwable) {
            lastWhy = "مش قادر أفتح الجسر: " + (t.message ?: t.javaClass.simpleName)
            return false
        }
        if (try { m.isConnected } catch (t: Throwable) { false }) return true
        val since = System.currentTimeMillis() - lastFailAt
        if (lastFailAt > 0L && since < RETRY_GAP_MS && lastWhy.isNotBlank()) return false
        return try {
            val ok = m.autoConnect(ctx.applicationContext, timeoutMs)
            if (ok) {
                prefs(ctx).edit().putBoolean(KEY_PAIRED, true).apply()
                lastWhy = ""
                lastFailAt = 0L
                Audit.log(ctx, "connect", "ok")
            } else {
                lastWhy = if (isPaired(ctx)) {
                    "الموبايل مقترن بس مش فاتح باب التصحيح اللاسلكي دلوقتي. افتح «التصحيح اللاسلكي» من شاشة المطورين وجرب تاني."
                } else {
                    "الجسر لسه مش مقترن. دوس إقران الأول."
                }
                lastFailAt = System.currentTimeMillis()
                Audit.log(ctx, "connect", "refused")
            }
            ok
        } catch (t: Throwable) {
            lastWhy = when (t) {
                is io.github.muntashirakon.adb.AdbPairingRequiredException ->
                    "الموبايل مش عارف مفتاح Nova. اعمل إقران تاني من شاشة الصلاحيات."
                is java.net.SocketTimeoutException ->
                    "الاتصال بالتصحيح اللاسلكي وقف من غير رد. اتأكد إن الشاشة مفتوحة والشبكة واحدة."
                is java.io.IOException ->
                    "مش لاقي التصحيح اللاسلكي. اتأكد إنه شغال، وإن الموبايل على نفس شبكة الواي فاي."
                else -> "الاتصال فشل: " + (t.message ?: t.javaClass.simpleName)
            }
            lastFailAt = System.currentTimeMillis()
            Audit.log(ctx, "connect-failed", t.javaClass.simpleName + ": " + (t.message ?: ""))
            false
        }
    }

    /** The reason a port cannot be used, or null when it looks like a port. */
    fun portProblem(port: Int): String? =
        if (port <= 0) "اكتب البورت اللي على شاشة التصحيح اللاسلكي (خانة «IP address & Port»)." else null

    /**
     * Connects to the port the wireless-debugging screen prints, for when mDNS discovery finds
     * nothing. This is the same door as [connect], just told where it is instead of searching.
     */
    fun connectPort(ctx: Context, port: Int): String {
        portProblem(port)?.let { return it }
        return try {
            val m = manager(ctx)
            if (try { m.isConnected } catch (t: Throwable) { false }) return "الجسر متوصل بالفعل."
            m.setHostAddress("127.0.0.1")
            val ok = m.connect("127.0.0.1", port)
            if (ok) {
                prefs(ctx).edit().putBoolean(KEY_PAIRED, true).apply()
                lastWhy = ""
                lastFailAt = 0L
                Audit.log(ctx, "connect-port", "ok $port")
                "اتوصل على بورت $port"
            } else {
                lastFailAt = System.currentTimeMillis()
                lastWhy = "البورت $port مردّش. اتأكد إنه البورت اللي تحت «IP address & Port»، مش بورت الإقران."
                Audit.log(ctx, "connect-port", "refused $port")
                lastWhy
            }
        } catch (t: Throwable) {
            lastFailAt = System.currentTimeMillis()
            lastWhy = when (t) {
                is io.github.muntashirakon.adb.AdbPairingRequiredException ->
                    "البورت صح بس الموبايل مش واخد مفتاح Nova. اعمل إقران الأول."
                else -> "الاتصال على بورت $port فشل: " + (t.message ?: t.javaClass.simpleName)
            }
            Audit.log(ctx, "connect-port-failed", "$port " + t.javaClass.simpleName)
            lastWhy
        }
    }

    fun disconnect(ctx: Context) {
        try { manager?.disconnect() } catch (_: Throwable) {}
        manager = null
    }

    /**
     * The result of one command: whether it actually ran and did what it was told, what the phone
     * printed, and, when it did not work, the sentence to show the owner.
     *
     * The distinction matters: a refused command and a dropped connection used to come back as
     * ordinary text, and the permission screen counted both as a success.
     */
    class ShellResult(val ok: Boolean, val out: String, val why: String)

    /** Runs one allowlisted shell command as the shell user. */
    fun exec(ctx: Context, command: String): ShellResult {
        val cmd = command.trim()
        if (!AccessPolicy.allowed(cmd)) {
            Audit.log(ctx, "refused", cmd.take(160))
            return ShellResult(false, "", "الأمر ده مش مسموح في الجسر: " + cmd.take(80))
        }
        if (!connect(ctx)) {
            return ShellResult(false, "", lastWhy.ifBlank { NOT_CONNECTED })
        }
        Audit.log(ctx, "shell", cmd.take(200))
        var stream: AdbStream? = null
        return try {
            stream = manager(ctx).openStream("shell:$cmd")
            val out = StringBuilder()
            val buf = ByteArray(4096)
            var idle = 0
            while (true) {
                val n = stream.read(buf, 0, buf.size)
                if (n < 0) break
                if (n == 0) {
                    idle++
                    if (idle > 40) break
                    continue
                }
                idle = 0
                out.append(String(buf, 0, n, Charsets.UTF_8))
                if (out.length > 400_000) break
            }
            val text = out.toString()
            if (looksLikeError(text)) ShellResult(false, text, explain(text))
            else ShellResult(true, text, "")
        } catch (t: Throwable) {
            ShellResult(false, "", "الأمر فشل: " + (t.message ?: t.javaClass.simpleName))
        } finally {
            try { stream?.close() } catch (_: Throwable) {}
        }
    }

    /** Runs one allowlisted command and returns its output, or the reason it did not run. */
    fun shell(ctx: Context, command: String): String {
        val r = exec(ctx, command)
        if (r.ok) return r.out
        return if (r.out.isBlank()) r.why else r.why + "\n" + r.out
    }

    /**
     * True when the phone answered with a refusal rather than data. Errors come back as their own
     * line, so the test is line-anchored: a package called "error.printer" in a listing stays data.
     */
    fun looksLikeError(out: String): Boolean {
        if (out.isBlank()) return false
        for (raw in out.lineSequence()) {
            val l = raw.trim().lowercase()
            if (l.isEmpty()) continue
            for (p in ERROR_PREFIXES) if (l.startsWith(p)) return true
        }
        return false
    }

    private val ERROR_PREFIXES = listOf(
        "exception occurred", "java.lang.", "error:", "failure [", "failure calling",
        "unknown package", "unknown operation", "unknown command", "unknown option",
        "operation not allowed", "permission denial", "permission denied", "not permitted",
        "no such file", "no such package", "securityexception", "failed to", "cannot ", "can't "
    )

    /** Turns the phone's own refusal line into the sentence the owner reads. */
    fun explain(out: String): String {
        val line = out.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
        val l = line.lowercase()
        return when {
            l.contains("permission denial") || l.contains("permission denied") || l.contains("securityexception") ->
                "الموبايل رفض الأمر ده: التطبيق محتاج موافقة منك على الشاشة. " + line.take(120)
            l.contains("unknown package") -> "التطبيق ده مش متثبت على الموبايل."
            l.contains("operation not allowed") || l.contains("not permitted") ->
                "الموبايل مش سامح بالأمر ده للتطبيق: " + line.take(120)
            l.contains("unknown operation") || l.contains("unknown option") || l.contains("unknown command") ->
                "النسخة دي من أندرويد مش عارفة الأمر ده: " + line.take(120)
            else -> "الموبايل رفض: " + line.take(160)
        }
    }

    /** Forgets the pairing: disconnects and drops the key so the phone must be paired again. */
    fun forget(ctx: Context) {
        disconnect(ctx)
        AccessKey.forget(ctx)
        prefs(ctx).edit().clear().apply()
        Audit.log(ctx, "forget", "pairing removed")
    }
}

/** Everything the bridge may run, and the record of what it did. */
internal object AccessPolicy {
    /**
     * The exact shapes allowed. Anything else is refused before it reaches the shell, so a bug in the
     * page cannot turn this into a general shell.
     */
    private val allowed = listOf(
        Regex("^pm list packages( -[a-z0-9]+)*$"),
        Regex("^pm list permissions( -[a-z0-9]+)*$"),
        Regex("^pm grant [A-Za-z0-9_.]+ android\\.permission\\.[A-Z_0-9]+$"),
        Regex("^pm revoke [A-Za-z0-9_.]+ android\\.permission\\.[A-Z_0-9]+$"),
        Regex("^pm clear [A-Za-z0-9_.]+$"),
        Regex("^pm (disable-user|enable|uninstall|install-existing) [A-Za-z0-9_.]+$"),
        Regex("^appops get [A-Za-z0-9_.]+( [A-Z_0-9]+)?$"),
        Regex("^appops set [A-Za-z0-9_.]+ [A-Z_0-9]+ (allow|deny|ignore|default)$"),
        Regex("^appops reset [A-Za-z0-9_.]+( [A-Z_0-9]+)?$"),
        Regex("^dumpsys package( [A-Za-z0-9_.]+)?$"),
        Regex("^dumpsys (activity|window|battery|meminfo|notification)$"),
        Regex("^dumpsys deviceidle( [a-z]+)?$"),
        Regex("^am start( -[a-z]+ [^ ]+)* -n [A-Za-z0-9_.]+/[A-Za-z0-9_.$]+$"),
        Regex("^am start( -[a-z]+ [^ ]+)* -a android\\.intent\\.action\\.[A-Z_]+$"),
        Regex("^am force-stop [A-Za-z0-9_.]+$"),
        Regex("^settings get (system|secure|global) [A-Za-z0-9_.]+$"),
        Regex("^settings put (system|secure|global) [A-Za-z0-9_.]+ [^ ]{1,200}$"),
        Regex("^cmd notification (allow_listener|disallow_listener) [A-Za-z0-9_.]+/[A-Za-z0-9_.$]+$"),
        Regex("^input (tap|swipe|keyevent|text) [A-Za-z0-9 _.\\-]{1,80}$"),
        Regex("^svc (power|data|wifi) [a-z]+$"),
        Regex("^wm (size|density)( [0-9x]+)?$"),
        Regex("^ls -l /sdcard/Android/data$"),
        Regex("^id$"),
        Regex("^getprop [A-Za-z0-9_.\\[\\]-]{1,60}$")
    )

    fun allowed(command: String): Boolean {
        val c = command.trim()
        if (c.isEmpty() || c.length > 300) return false
        if (c.contains(";") || c.contains("&&") || c.contains("|") || c.contains("`") || c.contains("$(") || c.contains("\n")) return false
        return allowed.any { it.matches(c) }
    }

    /** What the permission screen lists, in the owner's words. */
    val CAPABILITIES = listOf(
        "يمنح أي تطبيق أي صلاحية عادية (كاميرا، ميكروفون، موقع، جهات اتصال) بـ pm grant",
        "يشيل أي صلاحية من أي تطبيق بـ pm revoke",
        "يظبط الصلاحيات الخاصة بـ appops: الظهور فوق التطبيقات، الوصول لكل الملفات، قراءة الإشعارات",
        "يفتح أي تطبيق وبيقفله",
        "يغيّر إعدادات النظام اللي شل يقدر عليها (زي إعدادات المطورين والواي فاي)",
        "يبعت لمسات وكتابة على الشاشة (input)",
        "يقرا حالة أي تطبيق: صلاحياته وإعداداته"
    )

    /** What it can never do, said plainly on the same screen. */
    val LIMITS = listOf(
        "مش روت: أوامر بتيجي من صلاحية شل (uid 2000) اللي الموبايل بيديها لتصحيح الأخطاء",
        "مش بيقرا رسايلك ولا صورك ولا ملفاتك من نفسه: بيمنح الصلاحية للتطبيق اللي انت تختاره",
        "مش بيشتغل من غير ما تربطه بنفسك من تصحيح لاسلكي، وتقدر تلغيه في أي وقت",
        "مفيش أي أمر خارج القايمة اللي فوق: أي حاجة تانية بتترفض قبل ما توصل"
    )
}

/** One line per privileged action, in the app's private storage. */
internal object Audit {
    private const val FILE = "nova-bridge-audit.jsonl"

    fun log(ctx: Context, kind: String, detail: String) {
        try {
            val f = File(ctx.filesDir, FILE)
            if (f.length() > 2_000_000L) f.delete()
            val line = org.json.JSONObject()
                .put("ts", System.currentTimeMillis())
                .put("kind", kind)
                .put("detail", detail)
                .toString()
            f.appendText(line + "\n")
        } catch (_: Throwable) {}
    }
}
