package com.builder.htmlapp.access

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput

/**
 * The send mark on the pairing notification. The owner types the six digits there and taps send; this
 * reads the reply, finds the pairing port, pairs, and turns the notification into the answer.
 *
 * The code is not logged, not stored and not echoed back: only the outcome is written to the audit log.
 */
class PairingReplyReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val typed = try {
            RemoteInput.getResultsFromIntent(intent)?.getCharSequence(PairingNotify.KEY_CODE)?.toString().orEmpty()
        } catch (_: Throwable) {
            ""
        }
        val digits = Regex("\\d{6}").find(typed)?.value
        if (digits == null) {
            PairingNotify.post(context, "الكود لازم ٦ أرقام. اكتبه تاني ودوس إرسال.")
            return
        }
        val app = context.applicationContext
        val pending = goAsync()
        Thread({
            try {
                val port = waitForPort(app, 8_000L)
                val result = if (port <= 0) {
                    "الكود وصل، بس مش لاقي بورت الإقران. افتح «إقران جهاز باستخدام رمز الإقران» وسيب الشاشة مفتوحة، وبعدها اكتب البورت من خانة الإقران اليدوي."
                } else {
                    Access.pair(app, port, digits)
                }
                if (result == "اتربط") PairingCodeWatcher.disable(app)
                PairingNotify.done(app, result)
                Audit.log(app, "pair-notif", result.take(120))
            } catch (t: Throwable) {
                PairingNotify.done(app, "الربط فشل: " + (t.message ?: t.javaClass.simpleName))
            } finally {
                try { pending.finish() } catch (_: Throwable) {}
            }
        }, "nova-pair-reply").start()
    }

    /**
     * The port comes from mDNS while the pairing dialog is open, or from the dialog's own text. Both
     * are given a few seconds: the dialog is usually drawn a moment after the owner taps send.
     */
    private fun waitForPort(ctx: Context, budgetMs: Long): Int {
        val deadline = System.currentTimeMillis() + budgetMs
        var tries = 0
        while (System.currentTimeMillis() < deadline) {
            val mdns = PairingPortDiscovery.port
            if (mdns > 0) return mdns
            val fromDialog = try {
                com.builder.htmlapp.NovaAccessibilityService.instance?.let { svc ->
                    Pairing.readCode(svc)?.second ?: 0
                } ?: 0
            } catch (_: Throwable) {
                0
            }
            if (fromDialog > 0) return fromDialog
            val fromNotification = PairingCodeWatcher.port
            if (fromNotification > 0) return fromNotification
            if (tries == 0) {
                // Nothing is listening yet: start the discovery now, it may resolve in a second.
                PairingPortDiscovery.start(ctx)
            }
            tries++
            try { Thread.sleep(400) } catch (_: InterruptedException) { return 0 }
        }
        return 0
    }
}
