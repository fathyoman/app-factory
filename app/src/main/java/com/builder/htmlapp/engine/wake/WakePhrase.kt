package com.builder.htmlapp.engine.wake

/**
 * The wake phrase, matched on what the recogniser heard.
 *
 * There is no wake-word code in the app at all today: the order says so, and a search of app/src and
 * ai-agent finds none. The listening policy is: one capture is open, its transcript is checked here,
 * and only a transcript that *starts* with the phrase wakes Nova. Anything else is ignored, so a
 * conversation in the room does not trigger it.
 *
 * Matching is on normalised Arabic, because a recogniser writes يا نَوْفَا, يا نوفا, يانوفا and يا
 * نوفي for the same two words: diacritics, tatweel, punctuation and the alef/ya/ta-marbuta variants
 * are folded before comparing. A phrase in the middle of a sentence does not wake it; only the start
 * does, which is what stops «قولت لنوفا» from counting.
 */
object WakePhrase {

    /** What the owner says. The first is the one the app shows; the rest are heard as the same. */
    val PHRASES: List<String> = listOf("يا نوفا", "يا نوفي", "نوفا")

    /** Fold the ways a recogniser writes the same Arabic word into one form. */
    fun normalize(text: String): String {
        val out = StringBuilder(text.length)
        for (ch in text) {
            when {
                /* Harakat, tanween, shadda, sukun, superscript alef, tatweel. */
                ch in '\u064B'..'\u065F' || ch == '\u0670' || ch == '\u0640' -> {}
                ch == '\u0623' || ch == '\u0625' || ch == '\u0622' || ch == '\u0671' -> out.append('\u0627')
                ch == '\u0649' -> out.append('\u064A')
                ch == '\u0629' -> out.append('\u0647')
                ch == '\u0624' -> out.append('\u0648')
                ch == '\u0626' -> out.append('\u064A')
                ch.isLetterOrDigit() || ch == ' ' -> out.append(ch.lowercaseChar())
                else -> out.append(' ')
            }
        }
        return out.toString().replace(Regex("\\s+"), " ").trim()
    }

    /** True when the transcript begins with one of [phrases] after normalisation. */
    fun matches(transcript: String, phrases: List<String> = PHRASES): Boolean =
        phraseIn(transcript, phrases) != null

    /**
     * The words after the phrase, or null when the transcript does not start with it. An empty string
     * means the phrase was heard with nothing after it, which is a wake with no command yet.
     */
    fun strip(transcript: String, phrases: List<String> = PHRASES): String? {
        val found = phraseIn(transcript, phrases) ?: return null
        val n = normalize(transcript)
        return n.substring(found.length).trim()
    }

    /** The normalised phrase that matched at the start, or null. */
    private fun phraseIn(transcript: String, phrases: List<String>): String? {
        val n = normalize(transcript)
        if (n.isEmpty()) { return null }
        for (p in phrases) {
            val np = normalize(p)
            if (np.isEmpty()) { continue }
            if (n == np || n.startsWith(np + " ")) { return np }
            /* A recogniser often joins the two words: «يانوفا». */
            val joined = np.replace(" ", "")
            if (n.startsWith(joined) && (n.length == joined.length || n[joined.length] == ' ')) { return joined }
        }
        return null
    }
}
