package com.builder.htmlapp.engine

/**
 * Which button on the screen the request means, decided on the phone.
 *
 * «دوس على إرسال» used to be a model call: the whole screen went up as text and came back as a number.
 * The match is mostly words the phone already has. The scoring idea and the numbers come from takeoff
 * (no licence, so the code here is written from the description): a text similarity between the
 * request and the clickable labels, 0.45 to count as a hit, 0.15 of daylight before it beats the
 * runner-up, and only the best forty candidates looked at.
 *
 * Two packages are never picked, whatever they score: the permission controller and the package
 * installer. A press there grants something or installs something, and that is not a press to guess at.
 *
 * Pure: labels in, an answer out, so the thresholds are provable on the JVM.
 */
object ButtonPick {

    const val HIT_SCORE = 0.45
    const val MARGIN = 0.15
    const val MAX_CANDIDATES = 40

    /** Never picked by a guess: these two decide permissions and installs. */
    val NEVER = listOf("com.android.permissioncontroller", "com.google.android.packageinstaller")

    sealed class Pick {
        data class Hit(val index: Int, val label: String, val score: Double) : Pick()
        /** More than one close match: the caller should show these and ask, not guess. */
        data class Ambiguous(val best: List<Int>, val scores: List<Double>) : Pick()
        object None : Pick()
    }

    /** One clickable thing on the screen, as the picker sees it. */
    data class Cand(val pkg: String, val label: String, val clickable: Boolean)

    /** The words that say "press this" and nothing about which control it is. */
    private val FILLER = setOf("دوس", "دوسي", "اضغط", "اضغطي", "علي", "على", "زرار", "الزرار", "كليك", "click", "press", "tap", "on", "the")

    @JvmStatic
    fun pick(cands: List<Cand>, request: String): Pick {
        val wanted = normalise(request).split(' ').filter { it.isNotEmpty() && it !in FILLER }.joinToString(" ")
        if (wanted.isEmpty()) return Pick.None
        val usable = cands.withIndex()
            .filter { it.value.clickable && !never(it.value.pkg) && normalise(it.value.label).isNotEmpty() }
            .take(MAX_CANDIDATES)
        if (usable.isEmpty()) return Pick.None
        val scored = usable.map { it.index to score(wanted, normalise(it.value.label)) }
            .filter { it.second >= HIT_SCORE }
            .sortedByDescending { it.second }
        if (scored.isEmpty()) return Pick.None
        val best = scored[0]
        val runnerUp = scored.getOrNull(1)?.second ?: 0.0
        if (best.second - runnerUp < MARGIN) {
            return Pick.Ambiguous(scored.take(3).map { it.first }, scored.take(3).map { it.second })
        }
        return Pick.Hit(best.first, cands[best.first].label, best.second)
    }

    private fun never(pkg: String): Boolean {
        val p = pkg.lowercase()
        return NEVER.any { p == it || p.startsWith(it + ".") }
    }

    /** Lower case, no diacritics, no punctuation, single spaces: «إرسال» and «ارسال» are one word. */
    @JvmStatic
    fun normalise(s: String): String {
        val out = StringBuilder(s.length)
        var space = false
        for (ch in s) {
            val c = when (ch) {
                'أ', 'إ', 'آ', 'ٱ' -> 'ا'
                'ى' -> 'ي'
                'ة' -> 'ه'
                'ؤ' -> 'و'
                'ئ' -> 'ي'
                else -> ch
            }
            if (c.isLetterOrDigit()) {
                out.append(c.lowercaseChar())
                space = false
            } else if (!space && out.isNotEmpty()) {
                out.append(' ')
                space = true
            }
        }
        return out.toString().trim()
    }

    /**
     * How much of the request the label says. Whole-word hits count fully, a word that merely contains
     * another counts half, and the score is the share of the request that was found.
     */
    @JvmStatic
    fun score(request: String, label: String): Double {
        if (request.isEmpty() || label.isEmpty()) return 0.0
        if (request == label) return 1.0
        val want = request.split(' ').filter { it.isNotEmpty() }
        val have = label.split(' ').filter { it.isNotEmpty() }.toMutableList()
        var total = 0.0
        for (w in want) {
            val exact = have.indexOf(w)
            if (exact >= 0) {
                total += 1.0
                have.removeAt(exact)
                continue
            }
            val part = have.indexOfFirst { it.contains(w) || w.contains(it) }
            if (part >= 0) {
                total += 0.5
                have.removeAt(part)
            }
        }
        return total / want.size
    }
}
