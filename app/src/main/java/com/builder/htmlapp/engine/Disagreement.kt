package com.builder.htmlapp.engine

/**
 * The moment the screen says a different number from the one the person said.
 *
 * A gate that only knows "this kind of action is allowed" lets a wrong amount through, because the
 * amount is a value and the value came from the screen: the model reads "450" off a total and presses
 * the button the person asked about for "200". Nobody compares the two.
 *
 * The comparison here is arithmetic, in the smallest unit of the money, not textual: 240 and 2400 are
 * different amounts and 1,299.00 and 1299 are the same one. Three things have to hold before the loop
 * stops on a disagreement, which is what keeps it quiet the rest of the time: the person named an
 * amount, the screen shows an amount, and not one of the screen's amounts is the one they named.
 *
 * Idea from Ultra-Agent's `agent/Disagreement.kt` (AGPL-3.0-only): description only, written from the
 * description, no code taken.
 */
object Disagreement {

    /** What the person said and what the screen shows, in minor units. */
    data class Conflict(val said: Long, val shown: List<Long>)

    /** Markers that make a bare number an amount. Without one, "2" is two tickets, not 2.00. */
    private val units = listOf(
        "egp", "usd", "eur", "gbp", "sar", "aed", "kwd", "qar", "jod", "mad", "try", "inr", "chf",
        "dollar", "dollars", "euro", "euros", "pound", "pounds",
        "جنيه", "دولار", "يورو", "ريال", "درهم", "دينار", "قرش", "ج.م", "ر.س", "د.إ",
        "$", "£", "€", "﷼"
    )

    private val number = Regex("\\d[\\d,]*(?:\\.\\d+)?")

    /** How far from the number a marker still belongs to it: "$ 1,299" and "1,299 EGP". */
    private const val NEAR = 8

    /** The most amounts quoted back in one message. */
    private const val QUOTE = 3

    /**
     * Every amount in [text], in minor units, in the order it appears. Arabic-Indic digits are folded
     * to ASCII by [IntentRouter.normalize] before anything is read, so "٢٠٠ جنيه" is the same amount
     * as "200 جنيه".
     */
    fun amounts(text: String): List<Long> {
        val t = IntentRouter.normalize(text)
        val out = ArrayList<Long>(4)
        for (m in number.findAll(t)) {
            val start = m.range.first
            val end = m.range.last + 1
            /* Part of a longer identifier: order4417, 1080x2400, 200kg. */
            if (start > 0 && t[start - 1].isLetterOrDigit()) continue
            if (end < t.length && t[end].isLetter()) continue
            val near = hasUnit(t.substring(maxOf(0, start - NEAR), start)) ||
                hasUnit(t.substring(end, minOf(t.length, end + NEAR)))
            val raw = m.value.replace(",", "")
            val dot = raw.indexOf('.')
            val minor = if (dot >= 0) {
                val frac = raw.substring(dot + 1)
                /* 1.234 is not money, and a single decimal with no marker ("4.5") is a rating. */
                if (frac.length > 2 || (frac.length < 2 && !near)) continue
                val whole = raw.substring(0, dot).toLongOrNull() ?: continue
                whole * 100L + frac.padEnd(2, '0').toLong()
            } else {
                if (!near || raw.length > 9) continue
                val whole = raw.toLongOrNull() ?: continue
                whole * 100L
            }
            if (minor > 0) out.add(minor)
        }
        return out.distinct()
    }

    /**
     * The disagreement to stop on, or null. Only the three conditions together count: an amount from
     * the person, amounts on the screen, and no match between them.
     */
    fun conflict(task: String, screen: String): Conflict? {
        val said = amounts(task)
        if (said.isEmpty()) return null
        val shown = amounts(screen)
        if (shown.isEmpty()) return null
        if (shown.any { it in said }) return null
        return Conflict(said.first(), shown)
    }

    /** What the person is told: both numbers, in the unit they are counted in, and no press. */
    fun say(conflict: Conflict): String {
        val shown = conflict.shown.take(QUOTE).joinToString(" / ") { major(it) }
        return "وقفت: إنت قلت ${major(conflict.said)} والشاشة بتقول $shown. " +
            "مش هضغط حاجة بتلتزم قبل ما نتأكد من الرقم."
    }

    /** Minor units back to something a person reads: 45000 -> 450, 1999 -> 19.99. */
    fun major(minor: Long): String =
        if (minor % 100L == 0L) (minor / 100L).toString()
        else String.format(java.util.Locale.US, "%d.%02d", minor / 100L, minor % 100L)

    private fun hasUnit(near: String): Boolean = units.any { u ->
        if (u.first().isLetter() && u.all { it.code < 128 }) {
            Regex("(?<![a-z])" + Regex.escape(u) + "(?![a-z])").containsMatchIn(near)
        } else {
            near.contains(u)
        }
    }
}
