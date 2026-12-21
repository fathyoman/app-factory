package com.builder.htmlapp.band

/**
 * What the live band is allowed to look like on this phone.
 *
 * The band is one ongoing notification that moves while a task runs and removes itself when the task
 * ends. Android 13 and later will not show it until the user has granted POST_NOTIFICATIONS, and a
 * user can turn the channel off; in either case the app must show the band inside the page instead of
 * going quiet. A task that finishes while the band is up must leave nothing behind.
 *
 * The decisions live here, away from the notification manager, so they can be tested on a desktop
 * JVM: what is on screen is the part that needs a phone.
 */
object BandShape {

    const val NOTIFICATION = "notification"
    const val IN_APP = "inapp"

    /** The smallest Android that needs the runtime permission (13 / Tiramisu). */
    const val NEEDS_PERMISSION_FROM_SDK = 33

    /**
     * Which shape the band takes. [permissionGranted] is only consulted where the platform asks for
     * it; on older phones a granted notification setting is enough.
     */
    fun choose(sdk: Int, permissionGranted: Boolean, notificationsEnabled: Boolean): String {
        if (!notificationsEnabled) return IN_APP
        if (sdk >= NEEDS_PERMISSION_FROM_SDK && !permissionGranted) return IN_APP
        return NOTIFICATION
    }

    /** "٣ من ٥ · بقرا الإيصال" - the step it is on, and how far along the task is. */
    fun line(done: Int, total: Int, text: String): String {
        val t = text.trim()
        if (total <= 0) return t
        val d = done.coerceIn(0, total)
        return "$d/$total · $t"
    }

    /** Percent for the bar, 0 when the task has not said how many steps it has. */
    fun percent(done: Int, total: Int): Int {
        if (total <= 0) return 0
        return (100 * done.coerceIn(0, total) / total)
    }

    /** The band is ongoing exactly while the task runs: no dismiss, and gone at the end. */
    fun ongoing(running: Boolean): Boolean = running
}
