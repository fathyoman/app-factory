package com.builder.htmlapp.sufi

/**
 * The books, found without FTS5.
 *
 * The index is an FTS5 table, and FTS5 is not compiled into every Android SQLite build - his phone
 * answers "no such module: fts5", which used to mean the whole book chain refused with a healthy
 * pack. A scan over 20k passages is slower than a match, but it answers, and answering from the
 * books is the point.
 *
 * The terms are normalised (ة->ه, ى->ي, أ->ا) and the text on disk is not, so each term is expanded
 * into the spellings it could have on disk rather than searched with wildcards: a wildcard for
 * "التو_" matches "التوحيد" as happily as "التوبة", and the window fills with the wrong passages.
 */
object SufiScan {

    /** The words worth scanning for: normalised, no one-letter noise, at most eight. */
    fun termsOf(query: String): List<String> =
        NawahSufiIndex.normalize(query).split(" ")
            .filter { it.length >= 2 && !NawahSufiIndex.isStop(it) }
            .distinct()
            .take(8)

    /** Every spelling a normalised term could have in the text, capped so the SQL stays small.
     *
     *  The cap never cuts a spelling short. It used to stop as soon as the list grew past eight,
     *  which for a six-letter word returned four-letter beginnings: "النافع" came back as "النا",
     *  "النأ" and so on, and %النا% matches النار والناس as happily as anything else, so the scan
     *  filled with the wrong passages and pushed the right ones out of its window. Now a character
     *  is expanded only while the whole list still fits the cap; past that it is kept as written. */
    fun variants(term: String): List<String> {
        var out = listOf("")
        for (ch in term) {
            val opts = when (ch) {
                'ه' -> listOf("ه", "ة")
                'ي' -> listOf("ي", "ى", "ئ")
                'ا' -> listOf("ا", "أ", "إ", "آ")
                'و' -> listOf("و", "ؤ")
                else -> listOf(ch.toString())
            }
            out = if (opts.size > 1 && out.size * opts.size <= 12) {
                out.flatMap { pre -> opts.map { pre + it } }
            } else {
                out.map { it + ch }
            }
        }
        return out
    }

    /** `%spelling%` for every spelling of every term, term by term. Terms arrive from callers that
     *  may not have normalised them, so they are normalised here once, in one place. */
    fun groups(terms: List<String>): List<List<String>> =
        terms.map { t -> variants(NawahSufiIndex.normalize(t)) .map { "%" + it + "%" } }

    /** Any spelling of any term, in the normalised text or heading. Placeholders follow [groups]
     *  order. The columns are the normalised ones on purpose: `text` and `heading` carry the harakat
     *  of the printed page, so LIKE on them finds 377 passages for الصبر where the normalised column
     *  finds 509 - the same word, missed because of a diacritic. */
    fun clause(groups: List<List<String>>): String =
        groups.joinToString(" OR ") { pats ->
            "(" + pats.joinToString(" OR ") { "(p.body_norm LIKE ? OR p.heading_norm LIKE ?)" } + ")"
        }

    /** How many of the terms a passage holds: one point per term, however it is spelled. */
    fun rank(groups: List<List<String>>): String =
        groups.joinToString(" + ") { pats ->
            "((" + pats.joinToString(" + ") { "((p.body_norm LIKE ?) + (p.heading_norm LIKE ?))" } + ") > 0)"
        }

    private fun argsFor(groups: List<List<String>>): Array<String> =
        groups.flatMap { pats -> pats.flatMap { listOf(it, it) } }.toTypedArray()

    fun rankArgs(groups: List<List<String>>): Array<String> = argsFor(groups)

    fun clauseArgs(groups: List<List<String>>): Array<String> = argsFor(groups)

    /** A scan is not ranked, so ask for more than a match would and let coverage choose. */
    fun wide(limit: Int): Int = (limit * 8).coerceIn(limit, 200)
}
