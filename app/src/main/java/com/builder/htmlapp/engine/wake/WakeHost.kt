package com.builder.htmlapp.engine.wake

/**
 * Who owns the wake word's lifetime.
 *
 * The loop lives in a Java bridge that only the release build compiles in, so it cannot be the thing
 * that decides when to stop: nothing in the app could reach it. This is the app-side owner that
 * always exists. The bridge registers itself here when it starts and leaves when it stops, and the
 * Activity stops everything from [stopAll] when it pauses or is destroyed — so a closed app cannot
 * keep opening the microphone, and a wake can never be delivered to a dead Activity.
 *
 * [mayDeliver] is the second half of the same rule: a listener that is still registered while the
 * Activity is finishing gets no callback, because the WebView behind it is gone.
 */
object WakeHost {

    /** What a wake bridge must offer so the host can stop it. */
    interface Listener {
        fun stopFromHost(reason: String)
    }

    private val live = java.util.Collections.synchronizedSet(
        java.util.Collections.newSetFromMap(java.util.WeakHashMap<Listener, Boolean>())
    )

    @Volatile private var appInFront = true

    fun register(l: Listener) { live.add(l) }

    fun unregister(l: Listener) { live.remove(l) }

    fun size(): Int = live.size

    /** True while the app is in front; the wake word only runs there. */
    fun inFront(): Boolean = appInFront

    /** Called from the Activity: the app is going to the background or going away. */
    fun onBackground(reason: String) {
        appInFront = false
        stopAll(reason)
    }

    /** Called from the Activity: the app is in front again. Nothing is started here; the page asks. */
    fun onForeground() { appInFront = true }

    /**
     * Stop every registered bridge. One listener that throws does not keep the rest running: this is
     * the path that has to close the microphone, so it does not stop at the first failure.
     */
    fun stopAll(reason: String) {
        val copy = synchronized(live) { live.toList() }
        for (l in copy) {
            try { l.stopFromHost(reason) } catch (t: Throwable) { }
            live.remove(l)
        }
    }

    /** A wake may only reach the page while the Activity can still take it. */
    fun mayDeliver(activityAlive: Boolean): Boolean = activityAlive && appInFront

    /** Test seam. */
    fun reset() {
        live.clear()
        appInFront = true
    }
}
