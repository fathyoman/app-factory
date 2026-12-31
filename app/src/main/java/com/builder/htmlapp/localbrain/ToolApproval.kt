package com.builder.htmlapp.localbrain

import android.content.Context
import com.builder.htmlapp.GateNotifier
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * The one place the tool loop asks the phone owner before it acts.
 *
 * Only three kinds of tool get here — send, delete, and a change to the device; money is refused
 * outright before the question is even asked, and everything else runs without asking. That split
 * lives in [ToolSkillAdapter.needsApproval]; this object only carries the question and the wait.
 *
 * Three outcomes, and the difference matters:
 *  - APPROVED: the owner tapped «موافق».
 *  - DENIED: the owner tapped «رفض», or the question could not be shown at all (fail-closed).
 *  - NO_ANSWER: nobody tapped inside [WAIT_MS]. The loop stops with one Arabic line instead of
 *    reading silence as consent, and the notification stays where it is until it is tapped.
 *
 * A tap that lands after the wait changes nothing: the question is already out of [asks], so
 * [answer] returns false and no tool runs late in a conversation that has moved on.
 */
object ToolApproval {
    /** Three minutes: enough time to pick the phone up, short enough that a task never hangs. */
    const val WAIT_MS = 3L * 60L * 1000L

    private class Ask(val token: String) {
        val latch = CountDownLatch(1)

        @Volatile
        var answer: Approval = Approval.NO_ANSWER
    }

    private val asks = ConcurrentHashMap<String, Ask>()
    private val seq = AtomicLong(0)

    /**
     * Asks, and blocks this tool step until the owner answers or the wait runs out.
     * A question that cannot be shown is a refusal, never a pass.
     */
    @JvmStatic
    fun ask(ctx: Context, label: String): Approval {
        val qid = "tool-" + seq.incrementAndGet()
        val a = Ask(UUID.randomUUID().toString().replace("-", "").substring(0, 16))
        asks[qid] = a
        try {
            GateNotifier.show(ctx.applicationContext, qid, a.token, text(label))
        } catch (t: Throwable) {
            asks.remove(qid)
            return Approval.DENIED
        }
        val got = try {
            a.latch.await(WAIT_MS, TimeUnit.MILLISECONDS)
        } catch (t: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        asks.remove(qid)
        return if (got) a.answer else Approval.NO_ANSWER
    }

    /**
     * A tap on the approval notification. Returns true when the tap belonged to a tool question,
     * answered or already expired, so the page gate never gets a number it did not issue.
     */
    @JvmStatic
    fun answer(id: String, token: String, approved: Boolean): Boolean {
        val a = asks[id] ?: return false
        if (a.token != token) return false
        asks.remove(id)
        a.answer = if (approved) Approval.APPROVED else Approval.DENIED
        a.latch.countDown()
        return true
    }

    /** النص اللي بيظهر في الإشعار: اسم الأداة والوسايط اللي الموديل طلبها، من غير أي تنفيذ. */
    private fun text(label: String): String =
        "نوفا عايز ينفّذ: " + label + "\nمن غير موافقتك مش هيتنفّذ حاجة."
}
