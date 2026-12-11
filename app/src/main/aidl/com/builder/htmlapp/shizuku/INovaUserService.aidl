// Nova's Shizuku user service.
//
// Shizuku forks a process for the app, loads com.builder.htmlapp.shizuku.NovaUserService into it by
// name through reflection, and hands this binder back to the app through bindUserService. That
// process runs as the shell user (uid 2000), or as root when Shizuku itself was started by a root
// manager. Nothing behind this interface runs inside Nova's own process.
//
// Five calls, one result shape. exec() answers "exit=N\ntimeout=0|1\n<combined output>", so a
// caller can tell a command that ran and failed from one that never started, and from one that hit
// its deadline. spawnDetached() answers a pid, or -1 when the launch failed.
//
// The transaction ids are part of the wire contract: they are fixed here so a service built from an
// older or newer app still answers the same slot, and so the client can name a slot in its own
// diagnostics. destroy() keeps the id Shizuku reserves for it (16777114); Shizuku calls it when it
// wants this service process gone, so it must never be renumbered.
package com.builder.htmlapp.shizuku;

interface INovaUserService {

    /**
     * Runs one command and waits for it, up to timeoutMs.
     *
     * @param argv     the command and its arguments, never a shell string that Nova joined itself
     * @param env      "KEY=VALUE" entries added to the inherited environment, may be null
     * @param dir      working directory, may be null
     * @param maxBytes cap on the combined output kept (clamped to 1024..512000)
     * @param timeoutMs hard deadline; the process group is killed when it passes
     * @return "exit=N\ntimeout=0|1\n<output>"; N is -1 when the launch failed, -130 when cancelled
     */
    String exec(in String[] argv, in String[] env, in String dir, int maxBytes, int timeoutMs) = 1;

    /**
     * Starts a command in its own session with its output appended to logPath, and returns its pid.
     * The child belongs to this service process, so it keeps running when Nova is killed.
     * Returns -1 when the launch failed.
     */
    int spawnDetached(in String[] argv, in String[] env, in String dir, in String logPath) = 2;

    /**
     * Kills a process this service started, together with its process group and children.
     * A pid this service has no record of is refused: after a pid is reused it belongs to somebody
     * else, and killing it would be worse than leaving a stale job alone.
     */
    boolean killProcess(int pid) = 3;

    /** The uid this service actually runs as (2000 for shell, 0 for root), for the diagnostics line. */
    int getUid() = 4;

    /** Interrupts the commands running right now and returns how many were stopped. */
    int cancel() = 5;

    /** Reserved by Shizuku: it calls this slot to stop the service process. Never renumber. */
    void destroy() = 16777114;
}
