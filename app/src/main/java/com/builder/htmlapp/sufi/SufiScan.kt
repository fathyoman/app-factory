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

    /** Every spelling a normalised term could have in the text, capped so the SQL stays small. */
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
            out = out.flatMap { pre -> opts.map { pre + it } }
            if (out.size > 8) return out.take(8)
        }
        return out
    }

    /** `%spelling%` for every spelling of every term, term by term. */
    fun groups(terms: List<String>): List<List<String>> =
        terms.map { t -> variants(t).map { "%" + it + "%" } }

    /** Any spelling of any term, in text or heading. Placeholders follow [groups] order. */
    fun clause(groups: List<List<String>>): String =
        groups.joinToString(" OR ") { pats ->
            "(" + pats.joinToString(" OR ") { "(p.text LIKE ? OR p.heading LIKE ?)" } + ")"
        }

    /** How many of the terms a passage holds: one point per term, however it is spelled. */
    fun rank(groups: List<List<String>>): String =
        groups.joinToString(" + ") { pats ->
            "((" + pats.joinToString(" + ") { "((p.text LIKE ?) + (p.heading LIKE ?))" } + ") > 0)"
        }

    private fun argsFor(groups: List<List<String>>): Array<String> =
        groups.flatMap { pats -> pats.flatMap { listOf(it, it) } }.toTypedArray()

    fun rankArgs(groups: List<List<String>>): Array<String> = argsFor(groups)

    fun clauseArgs(groups: List<List<String>>): Array<String> = argsFor(groups)

    /** A scan is not ranked, so ask for more than a match would and let coverage choose. */
    fun wide(limit: Int): Int = (limit * 8).coerceIn(limit, 200)
}
