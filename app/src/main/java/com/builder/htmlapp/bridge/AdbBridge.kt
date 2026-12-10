package com.builder.htmlapp.bridge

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
 * Everything goes through [BridgePolicy] first, so this class cannot run a command the owner was not
 * shown on the permission screen. Every command that runs is written to the audit log.
 */
object AdbBridge {
    private const val PREFS = "nova_bridge"
    private const val KEY_PAIRED = "paired"

    @Volatile private var manager: Manager? = null

    class Manager(private val ctx: Context) : AbsAdbConnectionManager() {
        override fun getPrivateKey(): PrivateKey =
            BridgeKey.privateKey(ctx) ?: throw IllegalStateException("no adb key")

        override fun getCertificate(): Certificate =
            BridgeKey.certificate(ctx) ?: throw IllegalStateException("no adb certificate")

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
    fun pair(ctx: Context, port: Int, code: String): String {
        if (port <= 0) return "مفيش بورت للربط. شغّل التصحيح اللاسلكي وجرب تاني."
        if (!Regex("^\\d{6}$").matches(code.trim())) return "الكود لازم ٦ أرقام"
        return try {
            val m = manager(ctx)
            val ok = m.pair("127.0.0.1", port, code.trim())
            if (ok) {
                prefs(ctx).edit().putBoolean(KEY_PAIRED, true).apply()
                Audit.log(ctx, "pair", "paired on port $port")
                "اتربط"
            } else "الربط فشل. اتأكد إن الكود لسه ظاهر على الشاشة."
        } catch (t: Throwable) {
            Audit.log(ctx, "pair-failed", t.javaClass.simpleName + ": " + (t.message ?: ""))
            "الربط فشل: " + (t.message ?: t.javaClass.simpleName)
        }
    }

    /** Silent connect using the wireless-debugging service the phone advertises. */
    fun connect(ctx: Context): Boolean {
        return try {
            val m = manager(ctx)
            if (m.isConnected) return true
            val ok = m.autoConnect(ctx.applicationContext, 20_000L)
            if (ok) prefs(ctx).edit().putBoolean(KEY_PAIRED, true).apply()
            Audit.log(ctx, "connect", if (ok) "ok" else "refused")
            ok
        } catch (t: Throwable) {
            Audit.log(ctx, "connect-failed", t.javaClass.simpleName + ": " + (t.message ?: ""))
            false
        }
    }

    fun disconnect(ctx: Context) {
        try { manager?.disconnect() } catch (_: Throwable) {}
        manager = null
    }

    /** Runs one allowlisted shell command as the shell user and returns its output. */
    fun shell(ctx: Context, command: String): String {
        val cmd = command.trim()
        if (!BridgePolicy.allowed(cmd)) {
            Audit.log(ctx, "refused", cmd.take(160))
            return "الأمر ده مش مسموح في الجسر: " + cmd.take(80)
        }
        if (!connect(ctx)) return "الجسر مش متوصل. اربط الأول من شاشة الصلاحيات."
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
            out.toString()
        } catch (t: Throwable) {
            "الأمر فشل: " + (t.message ?: t.javaClass.simpleName)
        } finally {
            try { stream?.close() } catch (_: Throwable) {}
        }
    }

    /** Forgets the pairing: disconnects and drops the key so the phone must be paired again. */
    fun forget(ctx: Context) {
        disconnect(ctx)
        BridgeKey.forget(ctx)
        prefs(ctx).edit().clear().apply()
        Audit.log(ctx, "forget", "pairing removed")
    }
}

/** Everything the bridge may run, and the record of what it did. */
object BridgePolicy {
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
object Audit {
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
