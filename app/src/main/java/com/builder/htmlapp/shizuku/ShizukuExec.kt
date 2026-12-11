package com.builder.htmlapp.shizuku

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * The one place Nova tools run a command through Shizuku.
 *
 * A tool asks for argv, not a shell string, and gets back an [ExecOutcome] that says whether it ran,
 * what the phone printed, which door it went through, how long it took, and - when it did not run -
 * the [FailureCode] that names the cause. Nothing above this object talks to Shizuku, and nothing
 * above it decides between the user service and the bootstrap: that order lives in [NovaExecEngine].
 *
 * It is deliberately thin. There is no command allowlist here, because the allowlist belongs to the
 * capability layer that builds the command ([com.builder.htmlapp.access.ShizukuBackend] runs every
 * command through [com.builder.htmlapp.access.AccessPolicy] first). This object only executes what it
 * is given, which is why it must stay `internal`: it is a mechanism, not a door.
 */
internal object ShizukuExec {

    /** Output cap for a normal call: well below the binder limit, enough for a package listing. */
    const val DEFAULT_MAX_BYTES = 64_000

    /** Deadline for a normal call. Longer calls belong on spawnDetached. */
    const val DEFAULT_TIMEOUT_MS = 30_000

    private val lock = Any()

    @Volatile private var engine: NovaExecEngine? = null

    /** Idempotent: the first caller with a context builds the engine, later ones keep it. */
    fun attach(context: Context) {
        if (engine != null) return
        synchronized(lock) {
            if (engine != null) return
            val app = context.applicationContext ?: context
            val api = ReflectShizukuApi(app)
            val built = NovaExecEngine(api)
            built.bootstrapFactory = { NovaCompatRunner.start(app, api) }
            engine = built
        }
    }

    /** True when Shizuku is present, running, granted and new enough. Does not bind. */
    fun canRun(): Boolean = engine?.canRun() ?: false

    /** The first thing that would stop a call right now, or null when nothing would. Never binds. */
    fun probe(): ExecFailure = engine?.probe() ?: ExecFailure(FailureCode.NOT_ATTACHED)

    /**
     * Tries the in-app permission request. Nova has no Shizuku provider in its manifest, so this
     * normally answers false; the caller shows [permissionHint] instead of failing silently.
     */
    fun requestPermission(): Boolean = engine?.requestPermission() ?: false

    /** What the owner has to do when the grant is missing, in his own words. */
    fun permissionHint(): String = PERMISSION_HINT

    const val PERMISSION_HINT: String =
        "نوفا محتاجة إذن الشيزوكو. افتح تطبيق الشيزوكو، دوس على نوفا، ووافق على الصلاحية. " +
            "لحد ما تعمل كده كل الأوامر بتتنفذ من جسر التصحيح اللاسلكي." 

    fun exec(
        argv: Array<String>,
        env: Array<String>? = null,
        dir: String? = null,
        maxBytes: Int = DEFAULT_MAX_BYTES,
        timeoutMs: Int = DEFAULT_TIMEOUT_MS,
    ): ExecOutcome {
        val running = engine ?: return notAttached()
        return running.exec(argv, env, dir, maxBytes, timeoutMs)
    }

    fun spawnDetached(
        argv: Array<String>,
        env: Array<String>? = null,
        dir: String? = null,
        logPath: String,
    ): SpawnOutcome {
        val running = engine ?: return SpawnOutcome(-1, ExecFailure(FailureCode.NOT_ATTACHED), ExecPath.NONE, 0L)
        return running.spawnDetached(argv, env, dir, logPath)
    }

    fun killProcess(pid: Int): Boolean = engine?.killProcess(pid) ?: false

    fun uid(): Int = engine?.uid() ?: -1

    fun cancel(): Int = engine?.cancel() ?: 0

    fun status(): NovaExecEngine.Status? = engine?.status()

    /** Forces the next call to bind again, for after Shizuku itself was restarted. */
    fun reset() {
        engine?.reset()
    }

    /**
     * The diagnostics line, in the shape the probe printed: state, the path that was used, the failure
     * code, and how long each step took. No command, no argument and no output is in here.
     */
    fun statusJson(): String {
        val json = JSONObject()
        val status = status()
        if (status == null) {
            return json.put("attached", false).put("failure", FailureCode.NOT_ATTACHED.code).toString()
        }
        json.put("attached", true)
        json.put("state", status.state.name.lowercase())
        json.put("path", status.path.name.lowercase())
        json.put("uid", status.uid)
        json.put("api", status.apiPackage ?: "")
        json.put("version", status.version)
        json.put("execs", status.execCount)
        json.put("cancels", status.cancelCount)
        json.put("lastExecMs", status.lastExecMs)
        json.put("bindMs", status.bindMs)
        json.put("bootstrapMs", status.bootstrapMs)
        status.lastFailure?.let { json.put("failure", it.code.code).put("why", it.code.why).put("detail", it.detail) }
        status.bindFailure?.let { json.put("bindFailure", it.code.code) }
        status.bootstrapFailure?.let { json.put("bootstrapFailure", it.code.code) }
        val steps = JSONArray()
        for (step in status.steps) steps.put(step.toJson())
        json.put("steps", steps)
        return json.toString()
    }

    private fun notAttached(): ExecOutcome =
        ExecOutcome(false, ExecOutput.LAUNCH_FAILED, false, "", ExecFailure(FailureCode.NOT_ATTACHED), ExecPath.NONE, 0L)
}
