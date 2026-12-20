package com.builder.htmlapp.engine.tts

/**
 * The counted numeral, before espeak reads it.
 *
 * Cairene has two shapes for 3-10: a long one when the number stands alone (خمسة xˈamsa) and a
 * short one before the thing counted (تلات كتب tˈalat kˈatab). espeak reads what it is given, so a
 * digit or a long form before a noun comes out long: talaːta kˈatab where the reference says
 * tˈalat kˈatab. This rewrites the word before the native call, which is where the reference's
 * numerals() rule sits too, and it keeps one word in and one word out so the text and the phonemes
 * stay aligned for the cross-word rules.
 *
 * Only 3-10, and only when a word follows: a number that ends a phrase counts nothing (عايز خمسة),
 * and 11 and up have no short shape to switch to.
 */
object ArzNumbers {

    private val SHORT: Map<String, String> = buildMap {
        /* the digits the page and the keyboard write */
        put("3", "تلات"); put("4", "أربع"); put("5", "خمس"); put("6", "ست")
        put("7", "سبع"); put("8", "تمن"); put("9", "تسع"); put("10", "عشر")
        /* and the long spellings, with and without the ة, in the colloquial and the MSA shapes */
        for (w in listOf("تلاتة", "تلاته", "ثلاثة", "ثلاثه", "ثلاث", "تلات")) put(w, "تلات")
        for (w in listOf("أربعة", "اربعة", "أربعه", "اربعه", "أربع", "اربع")) put(w, "أربع")
        for (w in listOf("خمسة", "خمسه", "خمس")) put(w, "خمس")
        for (w in listOf("ستة", "سته", "ست")) put(w, "ست")
        for (w in listOf("سبعة", "سبعه", "سبع")) put(w, "سبع")
        for (w in listOf("تمانية", "تمانيه", "تمنية", "تمن")) put(w, "تمن")
        for (w in listOf("تسعة", "تسعه", "تسع")) put(w, "تسع")
        for (w in listOf("عشرة", "عشره", "عشر")) put(w, "عشر")
    }

    private val WHITESPACE = Regex("\\s+")
    private val PAUSE = Regex("[،,.!?؛:…\"\\u061B\\u060C]$")
    private val PROCLITIC_ONLY = Regex("^[وف]$")
    private val HARAKAT = Regex("[\\u064B-\\u0652\\u0670]")

    /* الساعة 7 is a clock reading, not seven of something: the numeral keeps its long shape there
       (sˈabʕa, not sˈabʕ). */
    private val CLOCK_BEFORE = setOf("الساعة", "الساعه")

    /** The text with every counted numeral in its short shape; everything else untouched. */
    fun shortForms(text: String): String {
        val words = text.split(WHITESPACE).filter { it.isNotEmpty() }.toMutableList()
        if (words.size < 2) { return words.joinToString(" ") }
        for (i in 0 until words.size - 1) {
            val short = SHORT[HARAKAT.replace(words[i], "")] ?: continue
            val next = HARAKAT.replace(words[i + 1], "")
            if (next.isEmpty() || PAUSE.containsMatchIn(words[i]) || PROCLITIC_ONLY.matches(next)) { continue }
            if (i > 0 && HARAKAT.replace(words[i - 1], "") in CLOCK_BEFORE) { continue }
            words[i] = short
        }
        return words.joinToString(" ")
    }
}
