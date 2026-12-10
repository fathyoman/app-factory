package com.builder.htmlapp.engine

/**
 * Whether the thing the model aimed at is still the thing on the screen.
 *
 * The service used to hold a node from the last screen read and press it later. Between the read and
 * the press the screen can change, and a stale node either points at a different control or at
 * nothing. Pressing it anyway is how an agent taps "send" when it meant "cancel".
 *
 * The decision is kept here, away from AccessibilityNodeInfo, so the four ways a press can go wrong
 * can be tested without a phone: the element is gone, there is more than one of it, it is not shown,
 * or something else is lying on top of it.
 */

/** What the press was aimed at, recorded when the screen was read. Percentages of the screen. */
data class TapIdentity(
    val pkg: String,
    val resId: String?,
    val text: String,
    val cls: String,
    val leftPct: Int,
    val topPct: Int,
    val rightPct: Int,
    val bottomPct: Int
)

/** One node as the screen looks now, in paint order: later in the list is drawn on top. */
data class TapCand(
    val pkg: String,
    val resId: String?,
    val text: String,
    val cls: String,
    val leftPct: Int,
    val topPct: Int,
    val rightPct: Int,
    val bottomPct: Int,
    val visible: Boolean,
    val clickable: Boolean
) {
    /** Same app, same class, same identity fields where they are known, and the same place. */
    fun sameAs(that: TapIdentity): Boolean {
        if (pkg != that.pkg || cls != that.cls) return false
        if (!resId.isNullOrBlank() && !that.resId.isNullOrBlank() && resId != that.resId) return false
        if (text.isNotBlank() && that.text.isNotBlank() && text != that.text) return false
        return near(leftPct, that.leftPct) && near(topPct, that.topPct) &&
            near(rightPct, that.rightPct) && near(bottomPct, that.bottomPct)
    }

    fun covers(x: Int, y: Int): Boolean = x >= leftPct && x <= rightPct && y >= topPct && y <= bottomPct

    private fun near(a: Int, b: Int): Boolean = if (a > b) a - b <= TOLERANCE_PCT else b - a <= TOLERANCE_PCT

    companion object {
        /** A control can shift a few percent as a banner or a keyboard comes and goes. */
        const val TOLERANCE_PCT = 6
    }
}

sealed class TapChoice {
    /** [index] is the position in the screen list to press. */
    data class Hit(val index: Int) : TapChoice()

    /** Refused by name, with what was seen, so the log says why instead of failing quietly. */
    data class Refused(val reason: String, val detail: String) : TapChoice()
}

object TapGuard {
    const val DISAPPEARED = "disappeared"
    const val AMBIGUOUS = "ambiguous"
    const val HIDDEN = "hidden"
    const val OBSTRUCTED = "obstructed"

    /** The press was aimed at a read of the screen that is no longer the current one. */
    const val VERSION_MISMATCH = "version_mismatch"

    /**
     * A press is aimed at one read of the screen, and the numbers in that read only mean what they
     * meant there. If the screen has been read again since, the same number can be a different
     * control, so the press is refused by name instead of being re-aimed at whatever took its place.
     */
    fun refuseStale(aimedAt: Long, current: Long): TapChoice.Refused? =
        if (aimedAt == current) null
        else TapChoice.Refused(VERSION_MISMATCH,
            "the press was aimed at screen " + aimedAt + ", the screen is at " + current)

    /**
     * Finds the one node the press may go to, or refuses. Never picks "the nearest one": a press on
     * the wrong control is worse than a refused press, because a refusal can be reported.
     */
    fun choose(identity: TapIdentity, screen: List<TapCand>): TapChoice {
        val hits = ArrayList<Int>()
        for (i in screen.indices) if (screen[i].sameAs(identity)) hits.add(i)
        if (hits.isEmpty()) {
            return TapChoice.Refused(DISAPPEARED, "no " + identity.cls + " in " + identity.pkg +
                " at " + identity.leftPct + "," + identity.topPct)
        }
        if (hits.size > 1) {
            return TapChoice.Refused(AMBIGUOUS, hits.size.toString() + " " + identity.cls + " match" +
                " in " + identity.pkg + " (id=" + (identity.resId ?: "-") + ", text=" +
                clip(identity.text) + ")")
        }
        val at = hits[0]
        val target = screen[at]
        if (!target.visible) {
            return TapChoice.Refused(HIDDEN, "the " + target.cls + " is not visible")
        }
        val cx = (target.leftPct + target.rightPct) / 2
        val cy = (target.topPct + target.bottomPct) / 2
        for (i in at + 1 until screen.size) {
            val over = screen[i]
            if (!over.visible || !over.covers(cx, cy)) continue
            /* Something drawn after the target and covering its middle is on top of it. Pressing
               there lands on that, not on what was asked for. */
            if (over.leftPct <= target.leftPct && over.topPct <= target.topPct &&
                over.rightPct >= target.rightPct && over.bottomPct >= target.bottomPct
            ) {
                return TapChoice.Refused(OBSTRUCTED, over.cls + " covers the " + target.cls +
                    " at " + cx + "," + cy)
            }
        }
        return TapChoice.Hit(at)
    }

    private fun clip(s: String): String = if (s.length <= 40) s else s.substring(0, 40) + "…"
}
