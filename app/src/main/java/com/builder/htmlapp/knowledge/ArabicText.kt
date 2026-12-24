package com.builder.htmlapp.knowledge

/**
 * Arabic normalization, the same table the index was built with.
 *
 * The build side lives in `tools/salma/salma_norm.py` and the page mirrors it in
 * `ai-agent/nova-knowledge.js`; all three are checked against
 * `tools/salma/fixtures/normalization.json`. If one of them changes, the index has
 * to be rebuilt, so the table carries a version and the database stores it in
 * `meta.norm_version`.
 *
 * Folding rules, read off the shipped index rather than assumed: alef with hamza,
 * with madda and wasla all fold to bare alef; alef maqsura and ya-with-hamza fold
 * to ya; waw-with-hamza folds to waw; ta marbuta folds to ha; tashkeel, tatweel and
 * Quranic marks are dropped; Latin is lower-cased; standalone hamza and digits are
 * left alone.
 */
object ArabicText {
    const val VERSION = 1

    private val FOLD = mapOf(
        '\u0623' to '\u0627', '\u0625' to '\u0627', '\u0622' to '\u0627', '\u0671' to '\u0627',
        '\u0672' to '\u0627', '\u0673' to '\u0627', '\u0649' to '\u064A', '\u0626' to '\u064A',
        '\u0624' to '\u0648', '\u0629' to '\u0647'
    )

    private fun isDropped(c: Char): Boolean =
        (c in '\u064B'..'\u0652') || c == '\u0670' || c == '\u0640' ||
            (c in '\u06D6'..'\u06ED') || (c in '\u08F0'..'\u08F2') ||
            (c in '\u200B'..'\u200F') || c == '\u061C' || (c in '\u202A'..'\u202E') ||
            (c in '\u2066'..'\u2069') || c == '\uFEFF'

    fun normalize(text: String): String {
        val sb = StringBuilder(text.length)
        for (c in text) {
            if (isDropped(c)) continue
            /* ٢٤ ديسمبر: المسافات غير الفاصلة (U+00A0 وأخواتها) كانت بتلزق الكلمتين في
               بعض، و\s+ في جافا ASCII فمش بتفصلها. بتتوحّد لمسافة عادية — مش بتتشال. */
            if (c == '\u00A0' || c == '\u2007' || c == '\u202F' || c == '\u2009' || c == '\u200A') {
                sb.append(' ')
                continue
            }
            val f = FOLD[c]
            sb.append(f ?: if (c in 'A'..'Z') c.lowercaseChar() else c)
        }
        return sb.toString()
    }

    /** Question words that carry no topic, and Egyptian words mapped to the MSA the books use. */
    private val STOP = (
        "ايه إيه ازاي إزاي ليه فين امتى إمتى كام هل ولا مش يعني عايز عاوز بتاع بتاعت " +
            "كده كدا دلوقتي كمان عشان بس زي يا بقى ده دي دا هو هي انا أنا انت أنت ممكن لو سمحت " +
            "طب كده كدة بقا معلش خلاص مين بيقول بقول بتقول اقول " +
            "في من عن على الى إلى مع ان أن إن ما لا هذا هذه ذلك التي الذي كان كانت يكون " +
            "او أو ثم كما ولكن لكن اذا إذا لم لن قد لقد كل بعض غير بين حتى هناك فيه فيها " +
            "شي حاجه عاوزة عايزة"
        ).split(' ').filter { it.isNotEmpty() }
            /* ٢٤ ديسمبر: الكلمات دي لازم تتطبّع وقت التعريف. normalize بيحوّل 0649→064A،
               فـ«على» و«إلى» في القايمة عمرهم ما كانوا يطابقوا «علي» و«الي» اللي
               tokens() بتطلعهم — والكلمتين كانوا بيفضلوا في الاستعلام كأنهم دلاليين. */
            .map { normalize(it) }.toSet()

    private val EXPAND = mapOf(
        "ازاي" to listOf("كيف"), "ايه" to listOf("ما"), "ليه" to listOf("لماذا"),
        "فين" to listOf("اين"), "امتى" to listOf("متى"), "عايز" to listOf("اريد"),
        "عاوز" to listOf("اريد"), "حاجه" to listOf("شيء"), "حاجة" to listOf("شيء"),
        "دلوقتي" to listOf("الان"), "كمان" to listOf("ايضا"), "عشان" to listOf("لان"),
        "زي" to listOf("مثل"), "افسر" to listOf("تفسير", "فسر", "تاويل"),
        "افسرلي" to listOf("تفسير", "تاويل"), "حلمي" to listOf("حلم", "رؤيا", "رويا"),
        "حلم" to listOf("رؤيا", "رويا"), "احلامي" to listOf("احلام", "رؤيا"),
        "الرقيه" to listOf("رقيه", "رقية", "شرعيه"), "مش" to listOf("ليس"),
        "حكم" to listOf("حكم", "حلال", "حرام"), "حلال" to listOf("حلال", "حرام", "يجوز"),
        "حرام" to listOf("حرام", "حلال", "يجوز")
    )

    private fun trimEdges(t: String): String =
        t.trim { it.isWhitespace() || !(it.isLetterOrDigit()) }

    /**
     * Query tokens. Two-letter tokens are dropped (they are particles in Arabic);
     * when nothing else is left they are kept so a short question still searches.
     */
    fun tokens(text: String): List<String> {
        val all = ArrayList<String>()
        for (raw in normalize(text).split(Regex("\\s+"))) {
            val t = trimEdges(raw)
            if (t.isEmpty()) continue
            if (t.all { it.isDigit() }) continue
            all.add(t)
        }
        val pool = all.filter { it.length >= 3 }.ifEmpty { all.filter { it.length >= 2 } }
        return pool.distinct()
    }

    /** AND-groups of alternatives: stopwords removed, Egyptian words expanded. */
    fun groups(text: String): List<List<String>> {
        val out = ArrayList<List<String>>()
        val seen = HashSet<String>()
        for (t in tokens(text)) {
            if (t in STOP) continue
            val alts = ArrayList<String>()
            alts.add(t)
            EXPAND[t]?.forEach { if (it != t) alts.add(it) }
            val key = alts.sorted().joinToString("|")
            if (seen.add(key)) out.add(alts)
        }
        return out
    }

    private fun quoted(t: String) = "\"" + t.replace("\"", "") + "\""

    /** FTS5 MATCH string. Every token is quoted, so no input can be read as syntax. */
    fun expression(groups: List<List<String>>, and: Boolean = true): String {
        if (groups.isEmpty()) return ""
        if (!and) return groups.flatten().distinct().joinToString(" OR ") { quoted(it) }
        return groups.joinToString(" AND ") { g ->
            if (g.size == 1) quoted(g[0]) else g.joinToString(" OR ", "(", ")") { quoted(it) }
        }
    }
}
