package com.builder.htmlapp.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.ApplicationInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/**
 * Everything this layer needs from Shizuku, as one small interface.
 *
 * Nova does not compile against the Shizuku SDK, for the same reason the bridge does not: the app has
 * to build and install with no JitPack dependency, and Shizuku is optional. So the calls go through
 * [ReflectShizukuApi], and everything above this interface is plain Kotlin that a JVM test can drive
 * with a fake - which is the only way to prove the failure codes without a phone in hand.
 */
internal interface ShizukuApi {
    /** "rikka.shizuku" (API 13) or "moe.shizuku.api" (API 11-12), or null when neither is present. */
    val apiPackage: String?

    fun pingBinder(): Boolean
    fun hasPermission(): Boolean
    fun version(): Int

    /** The uid the Shizuku server runs commands as (2000 shell, 0 root), or -1 when unknown. */
    fun serverUid(): Int

    /**
     * Asks Shizuku to fork the user service and connect it. Answers false when the request itself
     * could not be made; the outcome arrives on one of the two callbacks, at most once.
     */
    fun bindUserService(onConnected: (Any?) -> Unit, onDisconnected: (String) -> Unit): Boolean

    fun unbindUserService(remove: Boolean)

    /**
     * Asks Shizuku to show its permission dialog for this app. That only works when the app declares
     * the Shizuku provider; without it the call throws and this answers false, which is why the
     * caller has a sentence to show instead of a silent failure.
     */
    fun requestPermission(code: Int): Boolean

    /** Shizuku.newProcess: a Process running as the server uid, used by the app_process fallback. */
    fun newProcess(argv: Array<String>): Any?

    /** Wraps the binder Shizuku handed back, or null when there is no usable interface behind it. */
    fun asServiceHandle(binder: Any?): NovaServiceHandle?
}

/**
 * The real thing, over reflection, against whichever Shizuku API package this phone has.
 *
 * Two details are load-bearing and come straight from Shizuku's own contract:
 *  - bindUserService and unbindUserService are called on the main looper, because the SDK keeps its
 *    callback maps there and iterates them from that thread;
 *  - UserServiceArgs is built with a ComponentName whose class name is [NovaUserService], and the
 *    optional setters are applied by name, because API 12 has debug(boolean) where API 13 has
 *    debuggable(boolean) and unbindUserService gained a third argument.
 */
internal class ReflectShizukuApi(private val context: Context) : ShizukuApi {

    private class Found(val pkg: String, val cls: Class<*>, val argsClass: Class<*>)

    private val main = Handler(Looper.getMainLooper())
    private val found: Found? = resolve()
    private var connection: ServiceConnection? = null
    private var args: Any? = null

    override val apiPackage: String? get() = found?.pkg

    override fun pingBinder(): Boolean = static("pingBinder") as? Boolean ?: false

    override fun hasPermission(): Boolean = when (val value = static("checkSelfPermission")) {
        is Int -> value == 0
        is Boolean -> value
        else -> false
    }

    override fun version(): Int = static("getVersion") as? Int ?: -1

    override fun serverUid(): Int = static("getUid") as? Int ?: -1

    override fun bindUserService(onConnected: (Any?) -> Unit, onDisconnected: (String) -> Unit): Boolean {
        val api = found ?: return false
        val arguments = arguments() ?: return false
        val callback = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) = onConnected(binder)
            override fun onServiceDisconnected(name: ComponentName?) = onDisconnected(REASON_DISCONNECTED)
            override fun onNullBinding(name: ComponentName?) = onConnected(null)
            override fun onBindingDied(name: ComponentName?) = onDisconnected(REASON_BINDING_DIED)
        }
        connection = callback
        return try {
            main.post {
                try {
                    api.cls.getMethod("bindUserService", api.argsClass, ServiceConnection::class.java)
                        .invoke(null, arguments, callback)
                } catch (t: Throwable) {
                    onDisconnected(REASON_BIND_EXCEPTION + ":" + (t.message ?: t.javaClass.simpleName))
                }
            }
            true
        } catch (t: Throwable) {
            false
        }
    }

    override fun unbindUserService(remove: Boolean) {
        val api = found ?: return
        val arguments = args ?: return
        val callback = connection ?: return
        connection = null
        main.post {
            val withRemove = runCatching {
                api.cls.getMethod("unbindUserService", api.argsClass, ServiceConnection::class.java, BOOLEAN)
            }.getOrNull()
            if (withRemove != null) {
                runCatching { withRemove.invoke(null, arguments, callback, remove) }
            } else {
                runCatching {
                    api.cls.getMethod("unbindUserService", api.argsClass, ServiceConnection::class.java)
                        .invoke(null, arguments, callback)
                }
            }
        }
    }

    override fun requestPermission(code: Int): Boolean {
        val api = found ?: return false
        return try {
            api.cls.getMethod("requestPermission", INT).invoke(null, code)
            true
        } catch (t: Throwable) {
            false
        }
    }

    override fun newProcess(argv: Array<String>): Any? {
        val api = found ?: return null
        return try {
            api.cls.getMethod("newProcess", STRINGS, STRINGS, String::class.java).invoke(null, argv, null, null)
        } catch (t: Throwable) {
            null
        }
    }

    override fun asServiceHandle(binder: Any?): NovaServiceHandle? {
        val raw = binder as? IBinder ?: return null
        val service = try {
            INovaUserService.Stub.asInterface(raw)
        } catch (t: Throwable) {
            null
        } ?: return null
        return BinderServiceHandle(service)
    }

    private fun static(name: String): Any? {
        val api = found ?: return null
        return try {
            api.cls.getMethod(name).invoke(null)
        } catch (t: Throwable) {
            null
        }
    }

    /**
     * UserServiceArgs, built once. The setters are applied by name and failures are ignored: a
     * missing setter on this API version is not a reason to refuse the service.
     */
    private fun arguments(): Any? {
        val api = found ?: return null
        args?.let { return it }
        val built = try {
            val component = ComponentName(context.packageName, NovaUserService::class.java.name)
            val created = api.argsClass.getConstructor(ComponentName::class.java).newInstance(component)
            setter(api, created, "daemon", BOOLEAN, false)
            setter(api, created, "processNameSuffix", String::class.java, PROCESS_SUFFIX)
            setter(api, created, "version", INT, USER_SERVICE_VERSION)
            setter(api, created, "debuggable", BOOLEAN, debuggable())
            setter(api, created, "debug", BOOLEAN, debuggable())
            created
        } catch (t: Throwable) {
            null
        }
        args = built
        return built
    }

    private fun setter(api: Found, target: Any, name: String, type: Class<*>, value: Any) {
        try {
            api.argsClass.getMethod(name, type).invoke(target, value)
        } catch (t: Throwable) {
        }
    }

    private fun debuggable(): Boolean = try {
        (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    } catch (t: Throwable) {
        false
    }

    /** API 13 lives in rikka.shizuku, API 11-12 in moe.shizuku.api. The one with a user service wins. */
    private fun resolve(): Found? {
        for (pkg in CANDIDATES) {
            val cls = try {
                Class.forName(pkg + ".Shizuku")
            } catch (t: Throwable) {
                continue
            }
            val argsClass = try {
                Class.forName(pkg + ".UserServiceArgs")
            } catch (t: Throwable) {
                continue
            }
            val hasUserService = try {
                cls.getMethod("bindUserService", argsClass, ServiceConnection::class.java)
                true
            } catch (t: Throwable) {
                false
            }
            if (hasUserService) return Found(pkg, cls, argsClass)
        }
        return null
    }

    private class BinderServiceHandle(private val service: INovaUserService) : NovaServiceHandle {
        override fun exec(argv: Array<String>, env: Array<String>?, dir: String?, maxBytes: Int, timeoutMs: Int): String =
            service.exec(argv, env, dir, maxBytes, timeoutMs)

        override fun spawnDetached(argv: Array<String>, env: Array<String>?, dir: String?, logPath: String): Int =
            service.spawnDetached(argv, env, dir, logPath)

        override fun killProcess(pid: Int): Boolean = service.killProcess(pid)

        override fun uid(): Int = service.uid

        override fun cancel(): Int = service.cancel()
    }

    private companion object {
        val CANDIDATES = arrayOf("rikka.shizuku", "moe.shizuku.api")
        val BOOLEAN: Class<*> = Boolean::class.javaPrimitiveType!!
        val INT: Class<*> = Int::class.javaPrimitiveType!!
        val STRINGS: Class<*> = Array<String>::class.java

        const val USER_SERVICE_VERSION = 1
        const val PROCESS_SUFFIX = "nova-exec"
    }
}
