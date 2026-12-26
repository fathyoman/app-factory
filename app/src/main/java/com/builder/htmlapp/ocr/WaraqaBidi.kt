package com.builder.htmlapp.ocr

/**
 * Reading order for a line the model read left to right.
 *
 * The recogniser emits characters in the order they are printed on the page, left to right, so an
 * Arabic line comes back reversed. [logical] puts it back into the order the text is read and
 * stored in: the line is reversed with its brackets mirrored, and then every stretch that the
 * Unicode bidirectional algorithm resolves as left-to-right (Latin words, numbers, and the
 * punctuation that belongs to them) is reversed back into its own order.
 *
 * This is waraqa's `_reverse_runs` candidate (`src/waraqa/bidi.py`, Apache-2.0). Its embedding
 * levels are computed here from UAX #9's rules rather than taken from a platform library, so the
 * same code gives the same answer on the phone, in a JVM test, and in waraqa's own scorer.
 * [islands] is the fallback for anything the level pass cannot handle.
 */
internal object WaraqaBidi {

    private val MIRROR = mapOf(
        '(' to ')', ')' to '(',
        '[' to ']', ']' to '[',
        '{' to '}', '}' to '{',
        '<' to '>', '>' to '<',
        '«' to '»', '»' to '«',
        '‹' to '›', '›' to '‹',
    )
    private const val OPENERS = "([{"
    private const val CLOSERS = ")]}"
    private const val BRACKETS = "()[]{}"

    /** Visual (left-to-right) string to logical reading order. */
    fun logical(visual: String): String {
        if (!hasRtl(visual)) return visual
        return reverseRuns(visual)
    }

    private fun reverseRuns(visual: String): String {
        val rev = StringBuilder(visual.length)
        for (i in visual.length - 1 downTo 0) {
            val c = visual[i]
            rev.append(MIRROR[c] ?: c)
        }
        val text = rev.toString()
        val lv = levels(text, 1)
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            if (lv[i] % 2 == 0) {
                var j = i
                while (j < text.length && lv[j] % 2 == 0) j++
                for (k in j - 1 downTo i) {
                    val c = text[k]
                    out.append(MIRROR[c] ?: c)
                }
                i = j
            } else {
                out.append(text[i])
                i++
            }
        }
        return out.toString()
    }

    /** The fallback: reverse the line but keep each left-to-right stretch together. */
    private fun islands(visual: String): String {
        val kinds = CharArray(visual.length) { i ->
            val c = visual[i]
            when (kind(c)) {
                'L', 'E', 'A' -> 'L'   // Latin and numbers are one left-to-right run
                'R' -> 'R'
                else -> 'N'
            }
        }
        val tokens = ArrayList<String>()
        var i = 0
        while (i < visual.length) {
            if (kinds[i] == 'L') {
                var j = i
                var last = i
                while (j < visual.length && kinds[j] != 'R') {
                    if (kinds[j] == 'L') last = j
                    j++
                }
                while (last + 1 < visual.length && CLOSERS.indexOf(visual[last + 1]) >= 0 &&
                    openBrackets(visual.substring(i, last + 1)) > 0
                ) last++
                tokens.add(visual.substring(i, last + 1))
                i = last + 1
            } else {
                tokens.add(MIRROR[visual[i]]?.toString() ?: visual[i].toString())
                i++
            }
        }
        val out = StringBuilder(visual.length)
        for (t in tokens.asReversed()) out.append(t)
        return out.toString()
    }

    private fun openBrackets(s: String): Int {
        var n = 0
        for (c in s) {
            if (OPENERS.indexOf(c) >= 0) n++
            if (CLOSERS.indexOf(c) >= 0) n--
        }
        return n
    }

    // ---- UAX #9 -----------------------------------------------------------------------------

    /** One of L R AL EN AN ES ET CS NSM BN B S WS ON, from the platform's directional category. */
    private fun kind(c: Char): Char = when (Character.getDirectionality(c).toInt()) {
        0 -> 'L'    // LEFT_TO_RIGHT
        1 -> 'R'    // RIGHT_TO_LEFT
        2 -> 'r'    // RIGHT_TO_LEFT_ARABIC
        3 -> 'E'    // EUROPEAN_NUMBER
        4 -> 'S'    // EUROPEAN_NUMBER_SEPARATOR
        5 -> 'T'    // EUROPEAN_NUMBER_TERMINATOR
        6 -> 'A'    // ARABIC_NUMBER
        7 -> 'C'    // COMMON_NUMBER_SEPARATOR
        8 -> 'B'    // BLOCK_SEPARATOR
        9 -> 'P'    // SEGMENT_SEPARATOR
        10 -> 'W'   // WHITE_SPACE_NEUTRAL
        11 -> 'N'   // NON_SPACING_MARK
        12 -> 'X'   // BOUNDARY_NEUTRAL
        else -> 'O' // OTHER_NEUTRALS and the explicit formatting codes
    }

    /** Embedding level per character, base 1 = right-to-left paragraph. */
    fun levels(text: String, base: Int): IntArray {
        val n = text.length
        val types = CharArray(n) { kind(text[it]) }
        val real = IntArray(n) { it }.filter { types[it] != 'X' }.toIntArray()
        val t = CharArray(real.size) { types[real[it]] }
        val sos = if (base % 2 == 1) 'R' else 'L'
        val embedding = sos

        for (k in t.indices) {                                   // W1
            if (t[k] == 'N') t[k] = if (k > 0) t[k - 1] else sos
        }
        var last = sos
        for (k in t.indices) {                                   // W2
            when {
                t[k] == 'R' || t[k] == 'L' || t[k] == 'r' -> last = t[k]
                t[k] == 'E' && last == 'r' -> t[k] = 'A'
            }
        }
        for (k in t.indices) if (t[k] == 'r') t[k] = 'R'          // W3
        for (k in 1 until t.size - 1) {                          // W4
            if (t[k] == 'S' && t[k - 1] == 'E' && t[k + 1] == 'E') t[k] = 'E'
            else if (t[k] == 'C' && t[k - 1] == t[k + 1] && (t[k - 1] == 'E' || t[k - 1] == 'A')) t[k] = t[k - 1]
        }
        for (r in runs(t) { it == 'T' }) {                       // W5
            val hasEn = (r[0] > 0 && t[r[0] - 1] == 'E') || (r[1] < t.size && t[r[1]] == 'E')
            if (hasEn) for (k in r[0] until r[1]) t[k] = 'E'
        }
        for (k in t.indices) if (t[k] == 'S' || t[k] == 'T' || t[k] == 'C') t[k] = 'O'  // W6
        last = sos
        for (k in t.indices) {                                   // W7
            when {
                t[k] == 'R' || t[k] == 'L' -> last = t[k]
                t[k] == 'E' && last == 'L' -> t[k] = 'L'
            }
        }

        // N0: a bracket pair takes the direction of what is inside it
        val chars = CharArray(real.size) { text[real[it]] }
        for (pair in bracketPairs(chars, t)) {
            val open = pair[0]
            val close = pair[1]
            var hasR = false
            var hasL = false
            for (k in open + 1 until close) {
                val s = strong(t[k])
                if (s == 'R') hasR = true
                if (s == 'L') hasL = true
            }
            if (!hasR && !hasL) continue
            val direction = if ((embedding == 'R' && hasR) || (embedding == 'L' && hasL)) {
                embedding
            } else {
                var before = sos
                for (q in open - 1 downTo 0) {
                    val s = strong(t[q])
                    if (s != null) {
                        before = s
                        break
                    }
                }
                before
            }
            t[open] = direction
            t[close] = direction
        }

        for (r in runs(t) { it == 'B' || it == 'P' || it == 'W' || it == 'O' }) {  // N1, N2
            val before = if (r[0] > 0) asStrong(t[r[0] - 1]) else sos
            val after = if (r[1] < t.size) asStrong(t[r[1]]) else sos
            val fill = if (before == after) before else embedding
            for (k in r[0] until r[1]) t[k] = fill
        }

        val resolved = IntArray(t.size)
        for (k in t.indices) {                                   // I1, I2
            resolved[k] = if (base % 2 == 0) {
                base + when {
                    t[k] == 'R' -> 1
                    t[k] == 'E' || t[k] == 'A' -> 2
                    else -> 0
                }
            } else {
                base + if (t[k] == 'L' || t[k] == 'E' || t[k] == 'A') 1 else 0
            }
        }
        val levels = IntArray(n) { base }
        for (k in real.indices) levels[real[k]] = resolved[k]
        for (k in 0 until n) {                                   // boundary neutrals take a neighbour's level
            if (types[k] == 'X') {
                levels[k] = when {
                    k > 0 -> levels[k - 1]
                    k + 1 < n -> levels[k + 1]
                    else -> base
                }
            }
        }
        var k = n - 1                                                // L1: trailing white space
        while (k >= 0 && (types[k] == 'W' || types[k] == 'X' || types[k] == 'P' || types[k] == 'B')) {
            levels[k] = base
            k--
        }
        return levels
    }

    private fun strong(t: Char): Char? = when (t) {
        'R', 'E', 'A' -> 'R'
        'L' -> 'L'
        else -> null
    }

    /** N1: numbers count as right-to-left. */
    private fun asStrong(t: Char): Char = if (t == 'R' || t == 'E' || t == 'A') 'R' else t

    private inline fun runs(items: CharArray, test: (Char) -> Boolean): List<IntArray> {
        val out = ArrayList<IntArray>()
        var start = -1
        for (k in items.indices) {
            if (test(items[k])) {
                if (start < 0) start = k
            } else if (start >= 0) {
                out.add(intArrayOf(start, k))
                start = -1
            }
        }
        if (start >= 0) out.add(intArrayOf(start, items.size))
        return out
    }

    private fun bracketPairs(chars: CharArray, t: CharArray): List<IntArray> {
        val stack = ArrayList<IntArray>()
        val pairs = ArrayList<IntArray>()
        for (k in chars.indices) {
            if (t[k] != 'O') continue
            val c = chars[k]
            if (OPENERS.indexOf(c) >= 0) {
                if (stack.size < 63) stack.add(intArrayOf(CLOSERS[OPENERS.indexOf(c)].code, k))
            } else if (CLOSERS.indexOf(c) >= 0) {
                for (depth in stack.size - 1 downTo 0) {
                    if (stack[depth][0] == c.code) {
                        pairs.add(intArrayOf(stack[depth][1], k))
                        while (stack.size > depth) stack.removeAt(stack.size - 1)
                        break
                    }
                }
            }
        }
        pairs.sortBy { it[0] }
        return pairs
    }

    fun hasRtl(s: String): Boolean {
        for (c in s) {
            val k = kind(c)
            if (k == 'R' || k == 'r') return true
        }
        return false
    }
}
