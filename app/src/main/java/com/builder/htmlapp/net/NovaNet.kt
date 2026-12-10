package com.builder.htmlapp.net

import android.content.Context

/**
 * The one place that knows whether Nova is allowed to touch the network.
 *
 * The page owns the switch and mirrors it here, because half of Nova's network lives behind the
 * bridge: the speech engines, the three downloaders and the update check. A flag only in the page
 * would be a promise the app could not keep.
 */
object NovaNet {

    private const val PREFS = "nova"
    private const val KEY = "offline"

    @JvmStatic
    fun isOffline(ctx: Context): Boolean = try {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)
    } catch (t: Throwable) {
        false
    }

    @JvmStatic
    fun setOffline(ctx: Context, on: Boolean) {
        try {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
        } catch (_: Throwable) {
        }
    }

    /** One sentence, in his words, naming what was refused. */
    @JvmStatic
    fun refuse(what: String): String = "«" + what + "» محتاج نت. الوضع بدون نت شغال."
}
