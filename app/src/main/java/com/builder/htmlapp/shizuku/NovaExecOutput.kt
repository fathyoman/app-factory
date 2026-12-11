package com.builder.htmlapp.shizuku

/**
 * The one shape a finished command comes back in, from the Shizuku user service and from the
 * app_process bootstrap alike: an exit code, whether the deadline hit, and the combined output.
 *
 * Three endings have to stay apart, because they mean different things to whoever asked:
 * a command that ran and returned non-zero (exit=N), a command that never started (exit=-1), and a
 * command that was still running when its deadline passed (timeout=1, and its process group is
 * already dead). Collapsing them into one "failed" string is what makes a layer untrustworthy.
 */
internal class ExecOutput(val exit: Int, val timedOut: Boolean, val text: String) {

    val ok: Boolean get() = exit == 0 && !timedOut

    /** True when the service could not even start the process, so nothing ran. */
    val launchFailed: Boolean get() = exit == LAUNCH_FAILED && !timedOut

    val cancelled: Boolean get() = exit == CANCELLED_EXIT

    companion object {
        /** No process was started. */
        const val LAUNCH_FAILED = -1

        /** The command was interrupted through cancel(), 128 + SIGINT. */
        const val CANCELLED_EXIT = -130

        private const val EXIT = "exit="
        private const val TIMEOUT = "timeout="

        fun format(exit: Int, timedOut: Boolean, text: String): String =
            EXIT + exit + "\n" + TIMEOUT + (if (timedOut) "1" else "0") + "\n" + text

        /**
         * Reads the two header lines and keeps everything after them verbatim, including output that
         * itself contains "exit=". A payload that is not in this shape is reported as a launch
         * failure with the whole text kept, so nothing the phone printed is lost.
         */
        fun parse(raw: String): ExecOutput {
            val firstBreak = raw.indexOf('\n')
            if (firstBreak < 0) return ExecOutput(LAUNCH_FAILED, false, raw)
            val secondBreak = raw.indexOf('\n', firstBreak + 1)
            val head = raw.substring(0, firstBreak)
            val mid = if (secondBreak < 0) raw.substring(firstBreak + 1) else raw.substring(firstBreak + 1, secondBreak)
            val body = if (secondBreak < 0) "" else raw.substring(secondBreak + 1)
            val exit = if (head.startsWith(EXIT)) {
                head.removePrefix(EXIT).trim().toIntOrNull() ?: LAUNCH_FAILED
            } else {
                LAUNCH_FAILED
            }
            val timedOut = mid.startsWith(TIMEOUT) && mid.removePrefix(TIMEOUT).trim() == "1"
            return ExecOutput(exit, timedOut, body)
        }
    }
}
