package com.builder.htmlapp.engine.contract

/**
 * The last few foreground changes Nova actually saw, newest last.
 *
 * A single snapshot cannot prove an app was opened. A package that was already in front reads
 * exactly like one this call brought forward, and a fresh reading of the same package is still not
 * an opening: any unrelated event would refresh it. What proves an opening is a change, so this
 * keeps a short ring and the checker looks for the change rather than the state.
 *
 * Pure Kotlin, no Android imports: the rule is tested off the phone, and the service only records.
 */
object ForegroundLog {

    /** Eight is enough to hold a change and its predecessor across a few seconds of churn. */
    private const val CAP = 8

    private val lock = Any()
    private val items = ArrayList<Foreground>()

    /** Records one reading. Repeats of the package already in front are not new entries. */
    fun record(pkg: String, at: Long) {
        if (pkg.isEmpty() || at <= 0L) return
        synchronized(lock) {
            if (items.isNotEmpty() && items[items.size - 1].pkg == pkg) return
            items.add(Foreground(pkg, at))
            while (items.size > CAP) items.removeAt(0)
        }
    }

    fun recent(): List<Foreground> = synchronized(lock) { ArrayList(items) }

    /** For tests and for a service that reconnects. */
    fun clear() { synchronized(lock) { items.clear() } }

    /**
     * The moment [pkg] came to the front at or after [since], or null.
     *
     * An entry is a change: the reading before it must be a different package. The same package
     * twice is not an entry however fresh the second reading is, and a package whose newest reading
     * predates [since] was already there before the call.
     */
    fun entryInto(ring: List<Foreground>, pkg: String, since: Long): Foreground? {
        if (pkg.isEmpty()) return null
        for (i in ring.indices.reversed()) {
            val e = ring[i]
            if (e.pkg != pkg) continue
            if (e.at < since) return null
            val prev = if (i > 0) ring[i - 1] else null
            return if (prev != null && prev.pkg != pkg) e else null
        }
        return null
    }
}
