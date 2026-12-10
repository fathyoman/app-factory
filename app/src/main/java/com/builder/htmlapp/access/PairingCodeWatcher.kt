package com.builder.htmlapp.access

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Reads the six-digit pairing code out of the notification Android shows while wireless debugging is
 * pairing, so the owner never types it. Notification access is requested for this one step and given
 * back as soon as the code has been used: the listener stays enabled until a pairing succeeds, so a
 * second attempt does not find it switched off.
 */
class PairingCodeWatcher : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        scan(sbn)
    }

    /**
     * The pairing notification is often already on screen when the owner grants access, so the
     * notifications that arrived before the listener started are read too.
     */
    override fun onListenerConnected() {
        try {
            activeNotifications?.forEach { scan(it) }
        } catch (_: Throwable) {
        }
    }

    private fun scan(sbn: StatusBarNotification) {
        val x = sbn.notification?.extras ?: return
        val text = listOf(
            x.getCharSequence("android.title"),
            x.getCharSequence("android.text"),
            x.getCharSequence("android.bigText"),
            x.getCharSequence("android.subText"),
            x.getCharSequence("android.infoText")
        ).joinToString(" ").orEmpty()
        val found = parse(text) ?: return
        code = found.first
        port = found.second
        readAt = System.currentTimeMillis()
        Audit.log(this, "pair-code", "read from notification, port $port")
    }

    companion object {
        @Volatile var code: String = ""
        @Volatile var port: Int = 0

        /** When the code was read, so a code from ten minutes ago is not tried again. */
        @Volatile var readAt: Long = 0L

        /** How long a read code stays worth trying. */
        const val FRESH_MS = 180_000L

        /** Pulls the code and the port out of the pairing notification's text. */
        fun parse(text: String): Pair<String, Int>? {
            if (text.isBlank()) return null
            val looksPairing = text.contains("pair", true) || text.contains("إقران") || text.contains("اقتران") || text.contains("ربط")
            val codeMatch = Regex("\\b(\\d{6})\\b").find(text) ?: return null
            val portMatch = Regex(":(\\d{4,5})\\b").find(text)
            if (!looksPairing && portMatch == null) return null
            return codeMatch.groupValues[1] to (portMatch?.groupValues?.get(1)?.toIntOrNull() ?: 0)
        }

        fun enable(ctx: Context) = set(ctx, PackageManager.COMPONENT_ENABLED_STATE_ENABLED)

        fun disable(ctx: Context) {
            set(ctx, PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
            code = ""
            port = 0
            readAt = 0L
        }

        fun isEnabled(ctx: Context): Boolean = try {
            ctx.packageManager.getComponentEnabledSetting(ComponentName(ctx, PairingCodeWatcher::class.java)) !=
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        } catch (t: Throwable) { false }

        private fun set(ctx: Context, state: Int) {
            try {
                ctx.packageManager.setComponentEnabledSetting(
                    ComponentName(ctx, PairingCodeWatcher::class.java),
                    state,
                    PackageManager.DONT_KILL_APP
                )
            } catch (_: Throwable) {}
        }
    }
}
