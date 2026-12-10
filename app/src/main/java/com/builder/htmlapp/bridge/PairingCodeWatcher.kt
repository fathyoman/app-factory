package com.builder.htmlapp.bridge

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Reads the six-digit pairing code out of the notification Android shows while wireless debugging is
 * pairing, so the owner never types it. Notification access is requested for this one step and given
 * back immediately: the listener disables its own component the moment it has the code.
 */
class PairingCodeWatcher : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val x = sbn.notification.extras
        val text = listOf(
            x.getCharSequence("android.title"),
            x.getCharSequence("android.text"),
            x.getCharSequence("android.bigText"),
            x.getCharSequence("android.subText"),
            x.getCharSequence("android.infoText")
        ).joinToString(" ").orEmpty()
        val found = parse(text)
        if (found != null) {
            code = found.first
            port = found.second
            Audit.log(this, "pair-code", "read from notification, port $port")
            disable(this)
        }
    }

    companion object {
        @Volatile var code: String = ""
        @Volatile var port: Int = 0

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

        fun disable(ctx: Context) = set(ctx, PackageManager.COMPONENT_ENABLED_STATE_DISABLED)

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
