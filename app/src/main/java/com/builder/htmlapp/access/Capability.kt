package com.builder.htmlapp.access

import android.content.Context

/**
 * What the broker can be asked to do. A closed set on purpose: a request outside it fails closed, so
 * a bug in the page can never turn into an arbitrary command.
 *
 * This is the interface the app codes against. Which process actually carries it out is the backend's
 * business, and the backend is swappable: adb shell today (the only unrooted door on Android 11+),
 * device owner or root later, and nothing at all when neither is there.
 */
enum class Capability {
    GRANT_PERMISSION,
    REVOKE_PERMISSION,
    GET_APPOP,
    SET_APPOP,
    RESET_APPOP,
    FREEZE_APP,
    UNFREEZE_APP,
    UNINSTALL_APP,
    INSTALL_EXISTING,
    CLEAR_DATA,
    FORCE_STOP,
    START_ACTIVITY,
    DUMP_PACKAGE,
    LIST_PACKAGES,
    READ_SETTING,
    WRITE_SETTING,
    READ_PROP,
    NETWORK_TOGGLE,
    /** The Labs grid: a fixed, allowlisted read or switch. Never a general shell. */
    SHELL
}

/** What one call did: whether it really happened, what the phone printed, and why not. */
class CapResult(val ok: Boolean, val out: String, val why: String)

/** One transport. Nothing above this line knows which one is behind it. */
interface Backend {
    val name: String
    fun available(): Set<Capability>
    fun run(capability: Capability, args: Map<String, String>): CapResult
}

/**
 * The door. Callers ask for a capability with named arguments; they never build a command string.
 * An unknown capability, a backend that is not there, or a backend that throws all answer the same
 * way: a failure with an Arabic reason. The app degrades, it does not break.
 */
internal object Broker {

    @Volatile private var ctx: Context? = null

    @Volatile private var backend: Backend = AdbShellBackend

    fun attach(context: Context) {
        ctx = context.applicationContext
    }

    fun name(): String = backend.name

    fun available(): Set<Capability> = try {
        if (ctx == null) emptySet() else backend.available()
    } catch (_: Throwable) {
        emptySet()
    }

    /** The line the screen shows when a capability is not on offer from the live backend. */
    fun unavailableLine(capability: Capability): String = when (backend.name) {
        "adb-shell" -> "الطريق الشغال دلوقتي هو شل التصحيح اللاسلكي، ومش بيدّي: " + capability.name +
            ". اربط الجسر الأول من شاشة الصلاحيات."
        else -> "الطريق الشغال دلوقتي (" + backend.name + ") مش بيدّي: " + capability.name
    }

    fun run(capability: Capability, args: Map<String, String> = emptyMap()): CapResult {
        val c = ctx ?: return CapResult(false, "", "الجسر لسه ما اتربطش بالتطبيق.")
        val b = backend
        return try {
            if (capability !in b.available()) CapResult(false, "", unavailableLine(capability))
            else b.run(capability, args)
        } catch (t: Throwable) {
            CapResult(false, "", "الأمر فشل: " + (t.message ?: t.javaClass.simpleName))
        }
    }

    /** For a future device-owner or root backend; the callers above do not change. */
    fun use(next: Backend) {
        backend = next
    }

    fun context(): Context? = ctx
}

/**
 * The adb-shell backend. It runs the phone's own `adbd` as the shell user (uid 2000), which is what
 * `pm grant`, `appops set`, `am start` and `settings put` need. Every command it builds still goes
 * through [AccessPolicy], so a capability can only produce a command the owner was shown.
 */
internal object AdbShellBackend : Backend {

    override val name: String = "adb-shell"

    override fun available(): Set<Capability> {
        val ctx = Broker.context() ?: return emptySet()
        // The capability set is the whole enum: adb shell is what all of it is written against.
        // Whether it can run right now is the connection's question, answered per call.
        return if (Access.isConnected(ctx) || Access.isPaired(ctx)) Capability.values().toSet() else emptySet()
    }

    override fun run(capability: Capability, args: Map<String, String>): CapResult {
        val ctx = Broker.context() ?: return CapResult(false, "", "الجسر لسه ما اتربطش بالتطبيق.")
        val cmd = capabilityCommand(capability, args)
        if (cmd.isBlank()) return CapResult(false, "", "الأمر ناقص بيانات، فمش هنفّذه.")
        val r = Access.exec(ctx, cmd)
        return CapResult(r.ok, r.out, r.why)
    }
}

/**
 * The command a capability means, in one place.
 *
 * It used to live inside [AdbShellBackend], which was fine while there was one transport. There are
 * two now (adb shell and Shizuku), and two copies of this mapping would drift into two different
 * meanings for the same capability. Every transport builds its command here, and every transport
 * still passes the result through [AccessPolicy] before running it.
 */
internal fun capabilityCommand(capability: Capability, args: Map<String, String>): String {
    val pkg = args["pkg"].orEmpty()
    val perm = args["perm"].orEmpty()
    val op = args["op"].orEmpty()
    return when (capability) {
        Capability.GRANT_PERMISSION -> "pm grant $pkg $perm"
        Capability.REVOKE_PERMISSION -> "pm revoke $pkg $perm"
        Capability.GET_APPOP -> if (op.isBlank()) "appops get $pkg" else "appops get $pkg $op"
        Capability.SET_APPOP -> "appops set $pkg $op " + (args["mode"] ?: "allow")
        Capability.RESET_APPOP -> if (op.isBlank()) "appops reset $pkg" else "appops reset $pkg $op"
        Capability.FREEZE_APP -> "pm disable-user $pkg"
        Capability.UNFREEZE_APP -> "pm enable $pkg"
        Capability.UNINSTALL_APP -> "pm uninstall $pkg"
        Capability.INSTALL_EXISTING -> "pm install-existing $pkg"
        Capability.CLEAR_DATA -> "pm clear $pkg"
        Capability.FORCE_STOP -> "am force-stop $pkg"
        Capability.START_ACTIVITY -> "am start -n $pkg"
        Capability.DUMP_PACKAGE -> if (pkg.isBlank()) "dumpsys package" else "dumpsys package $pkg"
        Capability.LIST_PACKAGES -> "pm list packages -3"
        Capability.READ_SETTING -> "settings get ${args["ns"].orEmpty()} ${args["key"].orEmpty()}"
        Capability.WRITE_SETTING -> "settings put ${args["ns"].orEmpty()} ${args["key"].orEmpty()} ${args["value"].orEmpty()}"
        Capability.READ_PROP -> "getprop ${args["key"].orEmpty()}"
        Capability.NETWORK_TOGGLE -> "svc ${args["what"].orEmpty()} ${args["state"].orEmpty()}"
        Capability.SHELL -> args["cmd"].orEmpty()
    }
}
