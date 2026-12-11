package com.builder.htmlapp.shizuku

import org.json.JSONObject

/**
 * Why privileged execution is not running, one code per cause.
 *
 * A single "الشيزوكو مش شغال" sentence hides the four different fixes behind it: install Shizuku, start
 * it, grant Nova, update it. Each cause gets its own code, so the diagnostics line and the screen can
 * say which one it is, and so a test can assert that two causes never collapse into one another.
 */
internal enum class FailureCode(val code: String, val why: String) {
    /** No Shizuku API classes on the classpath: not installed, or an old client with no user service. */
    SHIZUKU_MISSING("shizuku_missing", "الشيزوكو مش متسطّب، أو نسخة قديمة مش فيها خدمة التنفيذ."),

    /** Installed but the server is not running right now. */
    SHIZUKU_NOT_RUNNING("shizuku_not_running", "الشيزوكو متسطّب بس مش شغال دلوقتي. افتحه وسيبه شغال وجرب تاني."),

    /** Running, but Nova was never granted. */
    PERMISSION_DENIED("shizuku_permission_denied", "نوفا مش واخد إذن من الشيزوكو. افتح الشيزوكو ووافق لنوفا."),

    /** A server too old to fork a user service. */
    VERSION_UNSUPPORTED("shizuku_version_unsupported", "نسخة الشيزوكو قديمة ومش بتدعم خدمة التنفيذ. حدّثه."),

    /** The server answered, but not with a version this code could read. */
    VERSION_CHECK_FAILED("shizuku_version_check_failed", "مش قادر أقرا نسخة الشيزوكو."),

    /** bindUserService was asked and nothing came back in time. */
    BIND_TIMEOUT("bind_timeout", "الشيزوكو مردّش على طلب الخدمة في الوقت المحدد."),

    /** The bind call itself failed, or the SDK refused the arguments. */
    BIND_EXCEPTION("bind_exception", "طلب الخدمة من الشيزوكو فشل قبل ما يبدأ."),

    /** The server bound, then handed over no binder. */
    NULL_BINDER("null_binder", "الشيزوكو رجّع خدمة فاضية من غير قناة."),

    /** The server dropped the service after it had been connected. */
    SERVICE_DISCONNECTED("service_disconnected", "الشيزوكو فصل خدمة التنفيذ."),

    /** The binding died underneath the connection. */
    BINDING_DIED("binding_died", "قناة الخدمة ماتت بعد ما اتوصلت."),

    /** The service binder is there but does not answer. */
    DEAD_BINDER("dead_binder", "خدمة التنفيذ مش بترد."),

    /** The app_process fallback could not be started. */
    BOOTSTRAP_FAILED("bootstrap_failed", "مسار الاحتياطي (app_process) مشتغلش."),

    /** The fallback started, but not with the uid Shizuku runs commands as. */
    BOOTSTRAP_IDENTITY("bootstrap_identity_mismatch", "الاحتياطي اشتغل بصلاحية غير اللي الشيزوكو بيديها، فاتقفل."),

    /** The fallback process died while the app was using it. */
    BOOTSTRAP_DIED("bootstrap_died", "مسار الاحتياطي فصل."),

    /** The command never started. */
    EXEC_LAUNCH_FAILED("exec_launch_failed", "الأمر مشتغلش خالص."),

    /** The command was killed at its deadline. */
    EXEC_TIMEOUT("exec_timeout", "الأمر عدّى الوقت المحدد واتقفل هو وكل اللي طلع منه."),

    /** Both paths are closed: no user service and no fallback. */
    NO_TRANSPORT("no_transport", "مفيش طريق تنفيذ متاح دلوقتي."),

    /** The layer was never given the application context, so it cannot even ask Shizuku. */
    NOT_ATTACHED("not_attached", "طبقة التنفيذ لسه ما اتربطتش بالتطبيق.");

    companion object {
        fun of(code: String): FailureCode? = values().firstOrNull { it.code == code }
    }
}

/**
 * One failure, with the cause it belongs to, the detail that identifies it on this phone, and when it
 * happened. Only connection facts live here: never a command line, an argument, or output, so the
 * diagnostics report can be pasted anywhere without carrying what Nova ran.
 */
internal class ExecFailure(
    val code: FailureCode,
    val detail: String = "",
    val atMillis: Long = System.currentTimeMillis(),
) {
    fun toJson(): JSONObject = JSONObject()
        .put("code", code.code)
        .put("why", code.why)
        .put("detail", detail)
        .put("at", atMillis)

    fun line(): String = code.code + (if (detail.isBlank()) "" else ": " + detail)

    companion object {
        /** Maps a binder or reflection error onto the cause it actually is. */
        fun fromThrowable(fallback: FailureCode, error: Throwable): ExecFailure {
            val name = error.javaClass.name
            val message = error.message ?: ""
            val code = when {
                name.contains("DeadObject") || message.contains("binder") && message.contains("dead") -> FailureCode.DEAD_BINDER
                name.contains("SecurityException") || message.contains("permission", ignoreCase = true) -> FailureCode.PERMISSION_DENIED
                name.contains("RemoteException") -> FailureCode.DEAD_BINDER
                else -> fallback
            }
            return ExecFailure(code, name.substringAfterLast('.') + (if (message.isBlank()) "" else ": " + message.take(200)))
        }

        /** The reasons the ServiceConnection callbacks report, as codes. */
        fun fromReason(reason: String): ExecFailure = when {
            reason == REASON_NULL_BINDER -> ExecFailure(FailureCode.NULL_BINDER)
            reason == REASON_DISCONNECTED -> ExecFailure(FailureCode.SERVICE_DISCONNECTED)
            reason == REASON_BINDING_DIED -> ExecFailure(FailureCode.BINDING_DIED)
            reason.startsWith(REASON_BIND_EXCEPTION) ->
                ExecFailure(FailureCode.BIND_EXCEPTION, reason.removePrefix(REASON_BIND_EXCEPTION).trimStart(':'))
            reason.isEmpty() -> ExecFailure(FailureCode.NULL_BINDER, "the bind answered with nothing")
            else -> ExecFailure(FailureCode.BIND_EXCEPTION, reason.take(200))
        }
    }
}

/** What a ServiceConnection callback says, before it is turned into a code. */
internal const val REASON_NULL_BINDER = "null_binder"
internal const val REASON_DISCONNECTED = "disconnected"
internal const val REASON_BINDING_DIED = "binding_died"
internal const val REASON_BIND_EXCEPTION = "bind_exception"
