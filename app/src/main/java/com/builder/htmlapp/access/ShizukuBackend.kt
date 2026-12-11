package com.builder.htmlapp.access

import com.builder.htmlapp.shizuku.ExecFailure
import com.builder.htmlapp.shizuku.FailureCode
import com.builder.htmlapp.shizuku.ShizukuExec

/**
 * The same capabilities, carried by Shizuku instead of the wireless-debugging bridge.
 *
 * This is the second [Backend], and it exists so the tools above never learn which door is open: a
 * tool asks the broker for a capability, the broker asks its backend, and this backend runs the very
 * same command string the adb backend builds ([capabilityCommand]) after the very same allowlist
 * ([AccessPolicy]) - so switching the door cannot widen what Nova may do.
 *
 * The command goes through `sh -c` on purpose. Nova's allowlist is written against shell syntax
 * (`input text hello world`, `am start -n pkg/.Act`), and running the identical string keeps the
 * meaning identical. It is not the page's text: [AccessPolicy.allowed] has already refused anything
 * that is not one of the listed shapes.
 *
 * Nothing calls [Broker.use] with this yet: which door Nova actually uses is a product decision, and
 * the layer is built to be ready for it, not to switch it on its own.
 */
internal object ShizukuBackend : Backend {

    override val name: String = "shizuku"

    override fun available(): Set<Capability> {
        val ctx = Broker.context() ?: return emptySet()
        ShizukuExec.attach(ctx)
        return if (ShizukuExec.canRun()) Capability.values().toSet() else emptySet()
    }

    override fun run(capability: Capability, args: Map<String, String>): CapResult =
        attempt(capability, args).result

    /**
     * The same call, plus the one fact a router needs: whether the command provably never ran, so the
     * other door may run it. A refused command, a missing argument and a real non-zero exit all say
     * "do not retry"; only a transport that never submitted the command says "retry".
     */
    fun attempt(capability: Capability, args: Map<String, String>): DoorAttempt {
        val ctx = Broker.context()
            ?: return DoorAttempt(CapResult(false, "", "الجسر لسه ما اتربطش بالتطبيق."), false)
        ShizukuExec.attach(ctx)
        val cmd = capabilityCommand(capability, args)
        if (cmd.isBlank()) return DoorAttempt(CapResult(false, "", "الأمر ناقص بيانات، فمش هنفّذه."), false)
        if (!AccessPolicy.allowed(cmd)) {
            Audit.log(ctx, "refused", cmd.take(160))
            return DoorAttempt(CapResult(false, "", "الأمر ده مش مسموح في الجسر: " + cmd.take(80)), false)
        }
        Audit.log(ctx, "shizuku", cmd.take(200))
        val outcome = ShizukuExec.exec(arrayOf("/system/bin/sh", "-c", cmd))
        val output = outcome.output
        if (outcome.ok) {
            if (Access.looksLikeError(output)) return DoorAttempt(CapResult(false, output, Access.explain(output)), false)
            return DoorAttempt(CapResult(true, output, ""), false)
        }
        val failure = outcome.failure
        return DoorAttempt(
            CapResult(false, output, why(failure, output)),
            outcome.safeToRetry,
            failure?.code?.code.orEmpty(),
        )
    }

    /** The owner's sentence for a failure: the phone's own refusal when there is one, else the code. */
    private fun why(failure: ExecFailure?, output: String): String {
        if (output.isNotBlank() && Access.looksLikeError(output)) return Access.explain(output)
        val code = failure?.code ?: FailureCode.NO_TRANSPORT
        return code.why
    }
}
