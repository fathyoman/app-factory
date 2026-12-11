package com.builder.htmlapp.access

import com.builder.htmlapp.shizuku.ExecFailure
import com.builder.htmlapp.shizuku.FailureCode
import com.builder.htmlapp.shizuku.ShizukuExec
import org.json.JSONObject

/**
 * One door's answer, plus the one fact a router needs to act on it: whether the command provably
 * never ran, so the other door may run it without repeating a real action on the phone.
 */
internal class DoorAttempt(val result: CapResult, val retryable: Boolean, val code: String = "")

/** A door the router can choose: how to ask whether it is usable, and how to run one capability. */
internal interface Door {
    val label: String
    fun available(): Set<Capability>

    /** The first thing that would stop a call right now, or null when nothing would. Must not bind. */
    fun probe(): ExecFailure?
    fun attempt(capability: Capability, args: Map<String, String>): DoorAttempt
}

/**
 * The router: Shizuku when it is usable, the wireless-debugging bridge otherwise, and never a
 * command that fails because a door was closed.
 *
 * Two rules make the fallback safe rather than optimistic:
 *  - the door is picked by a cheap pre-flight, never by a fifteen-second bind, so a phone without
 *    Shizuku does not pay that wait on every command;
 *  - a command is re-sent to the other door only when the first door proves it never started it
 *    ([DoorAttempt.retryable]). A deadline, a non-zero exit or a binder that died mid-call are
 *    answers, not transport failures, and repeating them could run something twice.
 *
 * A door that just failed is skipped for a short while, so one broken Shizuku does not cost every
 * command its bind attempt; the skip ends on its own and the next command tries Shizuku again.
 */
internal class DoorRouter(
    private val shizuku: Door,
    private val bridge: Door,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : Backend {

    enum class Choice(val label: String) { SHIZUKU("shizuku"), BRIDGE("adb-shell") }

    private class Decision(val choice: Choice, val why: String, val code: FailureCode?)

    @Volatile private var skipShizukuUntil = 0L
    @Volatile private var lastFallback = ""
    @Volatile private var lastChoice: Choice? = null

    override val name: String get() = decide().choice.label

    override fun available(): Set<Capability> {
        val all = LinkedHashSet<Capability>()
        runCatching { all.addAll(shizuku.available()) }
        runCatching { all.addAll(bridge.available()) }
        return all
    }

    override fun run(capability: Capability, args: Map<String, String>): CapResult {
        val decision = decide()
        lastChoice = decision.choice
        if (decision.choice == Choice.SHIZUKU) {
            val attempt = try {
                shizuku.attempt(capability, args)
            } catch (t: Throwable) {
                DoorAttempt(
                    CapResult(false, "", "الشيزوكو وقعت: " + (t.message ?: t.javaClass.simpleName)),
                    true,
                    FailureCode.NO_TRANSPORT.code,
                )
            }
            // It ran (whether it worked or not): that is the answer, and it is not re-sent.
            if (attempt.result.ok || !attempt.retryable) return attempt.result
            // It never ran: skip this door for a while and let the bridge carry the command.
            skipShizukuUntil = clock() + SKIP_MS
            lastFallback = attempt.result.why.ifBlank { attempt.code }
            lastChoice = Choice.BRIDGE
        }
        return try {
            bridge.attempt(capability, args).result
        } catch (t: Throwable) {
            CapResult(false, "", "الجسر فشل: " + (t.message ?: t.javaClass.simpleName))
        }
    }

    /** Which door is live right now, why, and what the owner can do about it when it is the bridge. */
    fun status(): JSONObject {
        val decision = decide()
        val json = JSONObject()
        json.put("door", decision.choice.label)
        json.put("why", decision.why)
        val note = note(decision)
        if (note.isNotEmpty()) json.put("note", note)
        val skipLeft = skipShizukuUntil - clock()
        if (skipLeft > 0) json.put("skippedForMs", skipLeft)
        if (lastFallback.isNotBlank()) json.put("lastFallback", lastFallback)
        runCatching { json.put("shizuku", JSONObject(ShizukuExec.statusJson())) }
        runCatching { json.put("bridge", JSONObject().put("name", bridge.label).put("caps", bridge.available().size)) }
        return json
    }

    /** Asks for the Shizuku grant in-app, and always leaves the owner with something to read. */
    fun requestPermission(): String {
        val asked = runCatching { ShizukuExec.requestPermission() }.getOrDefault(false)
        skipShizukuUntil = 0L
        return if (asked) "" else ShizukuExec.permissionHint()
    }

    /** Lets the next command try Shizuku again, for after the owner granted it. */
    fun reset() {
        skipShizukuUntil = 0L
        lastFallback = ""
        ShizukuExec.reset()
    }

    private fun decide(): Decision {
        val now = clock()
        if (now < skipShizukuUntil) {
            return Decision(Choice.BRIDGE, lastFallback.ifBlank { "الشيزوكو مش متاحة دلوقتي" }, null)
        }
        val problem = try {
            shizuku.probe()
        } catch (t: Throwable) {
            ExecFailure(FailureCode.NO_TRANSPORT, t.javaClass.simpleName)
        }
        if (problem == null) return Decision(Choice.SHIZUKU, "الشيزوكو شغالة ومأخدة إذنها", null)
        return Decision(Choice.BRIDGE, problem.code.why, problem.code)
    }

    private fun note(decision: Decision): String = when (decision.code) {
        FailureCode.PERMISSION_DENIED -> ShizukuExec.permissionHint()
        FailureCode.SHIZUKU_MISSING ->
            "الشيزوكو مش متسطّب على الموبايل. نوفا شغالة على جسر التصحيح اللاسلكي، ولو نزّلت الشيزوكو هتستخدمه لوحدها."
        FailureCode.SHIZUKU_NOT_RUNNING ->
            "الشيزوكو متسطّب بس مش شغال دلوقتي. افتحه وسيبه شغال، ونوفا هتستخدمه لوحدها."
        FailureCode.VERSION_UNSUPPORTED ->
            "نسخة الشيزوكو قديمة ومش بتدعم خدمة التنفيذ. حدّثه، ولحد ساعتها نوفا على جسر التصحيح اللاسلكي."
        else -> ""
    }

    private companion object {
        /** How long a door that just failed is skipped before it is tried again. */
        const val SKIP_MS = 60_000L
    }
}

/** The Shizuku door: present, running, granted and new enough, or a code saying which of those failed. */
internal object ShizukuDoor : Door {
    override val label: String = "shizuku"

    override fun available(): Set<Capability> = ShizukuBackend.available()

    override fun probe(): ExecFailure? {
        val ctx = Broker.context() ?: return ExecFailure(FailureCode.NOT_ATTACHED)
        ShizukuExec.attach(ctx)
        return ShizukuExec.probe()
    }

    override fun attempt(capability: Capability, args: Map<String, String>): DoorAttempt =
        ShizukuBackend.attempt(capability, args)
}

/** The wireless-debugging bridge: the door Nova already had, and the one that must never be blocked. */
internal object BridgeDoor : Door {
    override val label: String = "adb-shell"

    override fun available(): Set<Capability> = AdbShellBackend.available()

    override fun probe(): ExecFailure? =
        if (available().isEmpty()) ExecFailure(FailureCode.NO_TRANSPORT, "the bridge is not connected") else null

    override fun attempt(capability: Capability, args: Map<String, String>): DoorAttempt =
        // The bridge is the last door, so there is nowhere to retry to.
        DoorAttempt(AdbShellBackend.run(capability, args), false)
}

/** The door the app uses. One instance, so the skip and the last reason survive between screens. */
internal val Doors: DoorRouter = DoorRouter(ShizukuDoor, BridgeDoor)
