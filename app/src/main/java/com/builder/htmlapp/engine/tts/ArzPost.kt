package com.builder.htmlapp.engine.tts

/**
 * The word half of the Egyptian front end: espeak's `arz` IPA becomes the surface form the model
 * was trained on.
 *
 * Ported from the reference front end, `code/arz_frontend/postprocess.py` at the commit the model
 * and the espeak tar are pinned to (608ae27), function for function and in the same order. The
 * order is load-bearing and not a matter of taste: [prepareWord] runs before anything that needs the
 * text, [finishWord] after it, and [caireneStress] last, because every earlier step moves syllables.
 *
 * What this does that espeak does not: espeak's rules run inside one dictionary word, but the
 * reference glues a stem and a stripped suffix together afterwards (عارف + ين), so the stem keeps
 * its length, the geminate stays spelled two ways, and a stem-final cluster meets a consonant with
 * no vowel between them. Those are the repairs here: one long vowel per word, a long vowel before
 * two consonants shortened, a CCC broken with an epenthetic vowel, a glottal onset on every
 * vowel-initial word, and stress re-placed by the Cairene rule.
 *
 * The parity test carries a table generated from the reference on 91 words, so a drift between the
 * two shows up as a failing case naming the word and the stage, not as a word that sounds odd.
 */
object ArzPost {

    private const val VOWELS = "aeiouɑ"
    private val VSET: Set<Char> = VOWELS.toSet()
    private val MARKS: Set<Char> = "ˈˌːˤ".toSet()
    private val STRIP: Set<Char> = "ˤ̪()[]{}.ˈˌ˞̃ʰʲʷ".toSet()

    private val LANG_MARK = Regex("\\((?:en|arz|[a-z-]{2,8})\\)")

    /**
     * Symbols the model has no token for, mapped onto their nearest phone. espeak's arz voice does
     * not emit any of these for Arabic letters, but an English fallback or a letter name would.
     */
    private val STRAY: Map<String, String> = mapOf(
        "aɪ" to "aj",
        "eɪ" to "eː",
        "oʊ" to "oː",
        "əʊ" to "oː",
        "aʊ" to "aw",
        "ɔɪ" to "oj",
        "ɪə" to "ija",
        "ə" to "a",
        "ɐ" to "a",
        "æ" to "a",
        "ʌ" to "a",
        "ɜ" to "e",
        "ɛ" to "e",
        "ɪ" to "i",
        "ɨ" to "i",
        "ʊ" to "u",
        "ɔ" to "o",
        "ɒ" to "o",
        "ø" to "e",
        "œ" to "e",
        "y" to "i",
        "ɚ" to "ar",
        "ᵻ" to "i",
        "ᵊ" to "",
        "θ" to "s",
        "ð" to "z",
        "ŋ" to "nɡ",
        "ɹ" to "r",
        "ɾ" to "r",
        "ɻ" to "r",
        "ʁ" to "ɣ",
        "χ" to "x",
        "ɫ" to "l",
        "ʤ" to "dʒ",
        "ʧ" to "tʃ",
        "ç" to "ʃ",
        "c" to "k",
        "g" to "ɡ",
        "ɟ" to "ɡ",
        "ʝ" to "j",
        "ɲ" to "nj",
        "ʎ" to "lj",
        "ɕ" to "ʃ",
        "ʂ" to "ʃ",
        "ʐ" to "ʒ",
        "ɖ" to "d",
        "ʈ" to "t",
        "β" to "b",
        "ɸ" to "f",
        "ʋ" to "w",
        "ɥ" to "w",
        "ɰ" to "w",
        "ʦ" to "ts",
        "ʣ" to "dz",
        "ʨ" to "tʃ",
        "ʥ" to "dʒ",
        "ɯ" to "u",
        "ɤ" to "o",
        "ʡ" to "ʔ",
        "ɦ" to "h",
        "ɧ" to "ʃ",
        "ɱ" to "m",
        "ɴ" to "n",
        "ɳ" to "n",
        "ɽ" to "r",
        "ʀ" to "r",
        "ᵝ" to "",
    )
    private val STRAY_RE = Regex(
        STRAY.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
    )

    private val GEMINATE = Regex("([^${VOWELS}ː])ː")
    private val TRIPLE = Regex("""([^aeiouɑː])\1\1+""")
    private val PROCLITIC_HIATUS = Regex("^([wblf]i|wu)(?=[aeiouɑ])")
    private val GLIDE = Regex("(?<=[^aeiouɑːj])iː?(?=[aeiouɑ])")
    private val BACK_PAIR = Regex("(?:ɑː?aː?|aː?ɑː?)")
    private val DOUBLE_VOWEL = Regex("""([aeiouɑ])ː?\1ː?""")
    private val LONG = Regex("([aeiouɑ])ː")
    private val INITIAL_VOWEL = Regex("^[aeiouɑ]")
    private val PROCLITIC_GLOTTAL = Regex("^((?:li|wi|wu|bi|fi|ha|ʕa|ka)ʔ)ʔ")
    private val SYL_VOWEL = Regex("[aeiouɑ]ː?")
    private val WHITESPACE = Regex("\\s+")

    /* Cross-word rule 1, from the reference's sandhi.elide_article: what follows a vowel-final word
       loses the glottal of its hamzat al-wasl, and an article's ʔi goes entirely, its consonant
       joining the host (fi lbeːt). After a consonant the article keeps its vowel and only the
       glottal goes (min ilbeːt). The text decides which words are articles: إن and إزاي also come
       out of espeak as ʔiCC and must never be touched. */
    private val VOWEL_END = Regex("[aeiouɑ]ː?$")
    private val ARTICLE = Regex("^ʔ?[ie](l|([^aeiouɑː])\\2)(.*)$")
    /* The word pass places stress before the article rules run, so the mark sits between the glottal
       and its vowel (ʔˈilli). A pattern that does not allow for it never fires on a real line: اللي
       after a consonant kept its ʔ (ʔˈilli) where the reference writes ˈilli. */
    private val HAMZAT_I_E = Regex("^ʔ[ˈˌ]?[ie]")
    private val TEXT_ARTICLE = Regex("^(?:و|ف|ب|ك|ل)?(?:ال|لل)")
    private val TEXT_HARAKAT = Regex("[\u064B-\u0652]")

    /* A pause stops every cross-word rule: the reference splits the text into clauses at punctuation
       and runs the rules inside one clause. أهلا يا فتحي، النهارده الدنيا حلوة elides الدنيا (same
       clause) and leaves النهارده alone (the comma is between them). */
    private val PAUSE_END = Regex("[،,.!?؛:…\"\u061B\u060C]$")
    private val WASL = Regex("^[ie][^aeiouɑːˈˌʔ][^aeiouɑːːˈˌ]")

    /* Cross-word rule 2, from the reference's sandhi.construct_state: an indefinite ة-noun before a
       definite noun is in the construct state and takes -it (جامعة القاهرة ɡamʕit ʔilqaːhira,
       مدينة نصر madiːnit nasˤr), -et after ħ / ʕ or an emphatic (شركة ʃirket). The guards are the
       reference's: a quantifier, a predicate pronoun or an elative before it means the ة-word is not
       a head (أهم حاجة البركة, كل حاجة), a definite adverb after it is no partner (حاجة حلوة النهارده),
       and a definite ة-word is already construct-free. */
    private val TEXT_H = Regex("[ةه]$")
    private val TEXT_DEFINITE = Regex("^(?:و|ف)?(?:ب|ك|ل)?(?:ال|لل)")
    private val ELATIVE = Regex("^(?:و|ف)?[أا][^\\s]{3}$")
    private val VERB_PREFIX = Regex("^(?:و|ف)?(?:ي|هي|بي|هت|بت|هن|بن|حي|حت|ما|م)")
    private val FINAL_A = Regex("[aɑ]$")
    private val FINAL_LONG_A = Regex("[aɑ]ː$")
    private val FINAL_AAH = Regex("[aɑ]ːh$")
    private val LOW_END = Regex("[ħʕ][aɑ]$")
    private val EMPHATIC_HEAD = Regex("[صضطظ][ةه]$")

    /** Step 1 on a whole espeak line: the language markers and the marks that are markup, not sound. */
    fun stripMarkup(ph: String): String =
        LANG_MARK.replace(ph) { "" }.filterNot { it in STRIP }

    /**
     * Steps 1-6: one espeak word becomes a canonical, inventory-only word.
     *
     * The glide rule is the one that matters for loanwords: espeak reads the و of تليفزيونات as a
     * full vowel, leaving two vowels in a row, a sequence the model has no example of; Cairene has a
     * glide there (tilifizjunaːt).
     */
    fun prepareWord(word: String): String {
        var w = stripMarkup(word)
        w = GEMINATE.replace(w) { m -> m.groupValues[1] + m.groupValues[1] }
        w = STRAY_RE.replace(w) { m -> STRAY.getValue(m.value) }
        w = GEMINATE.replace(w) { m -> m.groupValues[1] + m.groupValues[1] }
        w = w.replace("ːː", "ː")
        w = TRIPLE.replace(w) { m -> m.groupValues[1] + m.groupValues[1] }
        w = PROCLITIC_HIATUS.replace(w) { m -> m.groupValues[1] + "ʔ" }
        w = GLIDE.replace(w, "j")
        w = BACK_PAIR.replace(w, "ɑː")
        w = DOUBLE_VOWEL.replace(w) { m -> m.groupValues[1] + "ː" }
        return w
    }

    /**
     * Step 7: keep only the last long vowel of a word. Cairene keeps one long vowel per word, the
     * stressed one (حاجات ħagaːt, عارفين ʕarfiːn).
     */
    fun oneLongVowel(word: String): String {
        val longs = LONG.findAll(word).toList()
        if (longs.size < 2) return word
        val sb = StringBuilder()
        var last = 0
        for (m in longs.dropLast(1)) {
            sb.append(word, last, m.range.first + 1)
            last = m.range.last + 1
        }
        sb.append(word, last, word.length)
        return sb.toString()
    }

    private fun isCons(ch: Char): Boolean = ch !in VSET && ch !in MARKS

    /**
     * Step 8: a long vowel before two consonants shortens (بتاعهم bitaʕhum, مادة madda), except the
     * mid eː / oː, which Cairene keeps in a closed syllable (كيسها keːsha, زوقها zoːʔha). Word-finally
     * a long vowel before a geminate keeps its length and the geminate goes.
     */
    fun shortenVcc(word: String): String {
        val out = StringBuilder()
        var i = 0
        val n = word.length
        while (i < n) {
            val ch = word[i]
            if (ch in VSET && i + 1 < n && word[i + 1] == 'ː') {
                val rest = word.substring(i + 2)
                var j = 0
                val cons = StringBuilder()
                while (j < rest.length && isCons(rest[j])) { cons.append(rest[j]); j++ }
                if (cons.length >= 2) {
                    if (j == rest.length && cons.length == 2 && cons[0] == cons[1]) {
                        out.append(ch).append('ː').append(cons[0])
                        i = n
                        continue
                    }
                    if ((ch == 'e' || ch == 'o') && cons[0] != cons[1]) {
                        out.append(ch).append('ː')
                        i += 2
                        continue
                    }
                    out.append(ch)
                    i += 2
                    continue
                }
            }
            out.append(ch)
            i += 1
        }
        return out.toString()
    }

    /**
     * Step 9: no three consonants inside a word. Cairene breaks a stem-final cluster before a
     * consonant-initial suffix with an epenthetic vowel: u before -hu/-hum/-kum (شكلهم ʃakluhum,
     * نفسكم nafsukum), a before -ha (كتبتها katabtaha), i otherwise (قلتش ʔultiʃ).
     */
    fun breakCcc(word: String): String {
        val run = ArrayList<Int>()
        for (k in word.indices) {
            val ch = word[k]
            if (ch in MARKS) continue
            if (ch in VSET) { run.clear(); continue }
            run.add(k)
            if (run.size == 3) {
                val rest = word.substring(run[2])
                val v = when {
                    rest.startsWith("hu") || rest.startsWith("kum") -> 'u'
                    rest.startsWith("ha") -> 'a'
                    else -> 'i'
                }
                return breakCcc(word.substring(0, run[2]) + v + rest)
            }
        }
        return word
    }

    /** Step 10: every vowel-initial word carries a glottal onset in Cairene (ˈana -> ʔana). */
    fun initialGlottal(word: String): String =
        if (INITIAL_VOWEL.containsMatchIn(word)) INITIAL_VOWEL.replace(word) { "ʔ" + it.value } else word

    /** Step 11: ب/ل/و/ف before a hamza-initial host keep one glottal, not two (biʔʔamrak -> biʔamrak). */
    fun procliticGlottal(word: String): String =
        PROCLITIC_GLOTTAL.replace(word) { m -> m.groupValues[1] }

    /**
     * Steps 7-11.
     *
     * @param repairClusters false for hand-written IPA (loanwords), whose clusters are intended.
     * @param keepVcc true for a loan whose long vowel before a cluster is its own (بيتزا biːtza).
     */
    fun finishWord(word: String, repairClusters: Boolean = true, keepVcc: Boolean = false): String {
        var w = oneLongVowel(word)
        if (!keepVcc) w = shortenVcc(w)
        if (repairClusters) w = breakCcc(w)
        w = initialGlottal(w)
        w = procliticGlottal(w)
        return w
    }

    /**
     * A long vowel outside the stressed syllable is short in Cairene: شافتها ʃaːfitha becomes
     * ʃafitha once the stress is on -fit-. The reference applies this only to a stem that carries a
     * clitic, which it knows from the text; here the caller says so.
     */
    fun shortenUnstressed(word: String): String {
        val out = StringBuilder()
        var stressed = false
        var i = 0
        while (i < word.length) {
            val ch = word[i]
            if (ch == 'ˈ') {
                stressed = true
            } else if (ch in VSET) {
                if (i + 1 < word.length && word[i + 1] == 'ː') {
                    out.append(ch)
                    if (stressed) out.append('ː')
                    stressed = false
                    i += 2
                    continue
                }
                stressed = false
            }
            out.append(ch)
            i += 1
        }
        return out.toString()
    }

    /**
     * Step 12: one primary stress, by the Cairene rule (espeak's stressRule 16). A superheavy final
     * syllable (CVːC, CVCC) takes it; else a heavy penult; else the penult or antepenult that has an
     * even number of syllables between it and the closest preceding heavy syllable (madRAsa,
     * KAtabit, kataBItu, ʕagaBItak). Marks already there are dropped first.
     */
    fun caireneStress(word: String): String {
        val w = word.replace("ˈ", "").replace("ˌ", "")
        val nuclei = SYL_VOWEL.findAll(w).toList()
        val n = nuclei.size
        if (n == 0) return w

        fun consAfter(i: Int): Int {
            val end = if (i + 1 < n) nuclei[i + 1].range.first else w.length
            var c = 0
            for (k in nuclei[i].range.last + 1 until end) if (w[k] !in MARKS) c++
            return c
        }

        fun weight(i: Int): Int {
            var wt = if (nuclei[i].value.endsWith("ː")) 1 else 0
            val c = consAfter(i)
            if (c >= 2 || (c == 1 && i == n - 1)) wt += 1
            return wt
        }

        val last = n - 1
        val k = when {
            n == 1 -> 0
            (nuclei[last].value.endsWith("ː") && consAfter(last) >= 1) || consAfter(last) >= 2 -> last
            weight(last - 1) >= 1 -> last - 1
            else -> {
                var ref = -1
                for (i in last - 2 downTo 0) {
                    if (weight(i) >= 1) { ref = i; break }
                }
                if ((last - 1 - ref - 1) % 2 == 0) last - 1 else last - 2
            }
        }
        val pos = nuclei[k].range.first
        return w.substring(0, pos) + "ˈ" + w.substring(pos)
    }

    /**
     * A whole espeak line: each word through [surface], joined back with one space. This is the
     * reference's per-word pass over espeak's output, and the point where its IPA becomes the
     * model's.
     */
    fun surfaceLine(line: String): String =
        line.split(WHITESPACE).filter { it.isNotEmpty() }.joinToString(" ") { surface(it) }

    /**
     * A whole line with its text beside it: the per-word pass, then the cross-word rule that needs
     * the words.
     *
     * The two sides are only paired when they have the same number of words; a line where espeak
     * split or dropped one (a number, a spelled-out letter) keeps the word pass alone rather than
     * eliding an article onto the wrong host.
     */
    fun surfaceLine(line: String, text: String): String {
        val ipa = line.split(WHITESPACE).filter { it.isNotEmpty() }
        val words = text.split(WHITESPACE).filter { it.isNotEmpty() }
        val out = ipa.mapTo(ArrayList(ipa.size)) { surface(it) }
        if (words.size != out.size) { return out.joinToString(" ") }
        /* The reference's order: the ة takes -it first, so the article that follows it comes after a
           consonant and keeps its vowel (جامعة القاهرة ɡamʕit ilqaːhira). */
        constructState(out, words)
        elideArticle(out, words)
        return out.joinToString(" ")
    }

    /** Rule 1 in place: the article after a vowel, and the glottal of hamzat al-wasl anywhere. */
    private fun elideArticle(words: MutableList<String>, text: List<String>) {
        for (i in 1 until words.size) {
            val prev = words[i - 1]
            val cur = words[i]
            if (prev.isEmpty() || cur.isEmpty()) { continue }
            if (PAUSE_END.containsMatchIn(text[i - 1])) { continue }
            if (!TEXT_ARTICLE.containsMatchIn(TEXT_HARAKAT.replace(text[i], ""))) { continue }
            if (!VOWEL_END.containsMatchIn(prev)) {
                if (HAMZAT_I_E.containsMatchIn(cur)) { words[i] = cur.substring(1) }
                continue
            }
            val m = ARTICLE.find(cur) ?: continue
            val geminate = m.groupValues[2]
            val cons = if (geminate.isEmpty()) "l" else geminate
            var rest = if (geminate.isEmpty()) m.groupValues[3] else cons + m.groupValues[3]
            if (rest.isNotEmpty() && rest[0] in VOWELS && !WASL.containsMatchIn(rest)) { rest = "ʔ" + rest }
            words[i] = cons + rest
        }
    }

    /** Rule 2 in place: the ة of an indefinite head becomes -it / -et before a definite partner. */
    private fun constructState(words: MutableList<String>, text: List<String>) {
        for (i in 0 until words.size - 1) {
            val head = TEXT_HARAKAT.replace(text[i], "")
            if (head.length < 3 || !TEXT_H.containsMatchIn(head) || TEXT_DEFINITE.containsMatchIn(head)) { continue }
            if (head in ArzSandhiTables.NOT_NOUN) { continue }
            if (head.endsWith("ه") && VERB_PREFIX.containsMatchIn(head)) { continue }
            if (i > 0 && PAUSE_END.containsMatchIn(text[i - 1])) { continue }
            val prev = if (i > 0) TEXT_HARAKAT.replace(text[i - 1], "") else ""
            if (prev in ArzSandhiTables.PREDICATE_BEFORE || prev in ArzSandhiTables.QUANT_BEFORE ||
                ELATIVE.containsMatchIn(prev) || (prev to head) in ArzSandhiTables.IDIOMS || prev == "يا"
            ) { continue }
            val next = TEXT_HARAKAT.replace(text[i + 1], "")
            val definite = next.startsWith("ال") && next !in ArzSandhiTables.DEF_ADVERBS
            if (!definite && next !in ArzSandhiTables.PLACES) { continue }
            val last = words[i]
            if (last.isEmpty()) { continue }
            when {
                FINAL_AAH.containsMatchIn(last) && head.endsWith("ة") ->
                    words[i] = last.dropLast(1) + "t"
                FINAL_A.containsMatchIn(last) && !FINAL_LONG_A.containsMatchIn(last) ->
                    words[i] = last.dropLast(1) + (if (LOW_END.containsMatchIn(last) || EMPHATIC_HEAD.containsMatchIn(head)) "et" else "it")
            }
        }
    }

    /**
     * The espeak path as the reference runs it, for one word with no clitic: prepare, finish,
     * stress. `clitic` shortens a long vowel left outside the stress (the reference asks the text).
     */
    fun surface(espeakWord: String, clitic: Boolean = false): String {
        var w = finishWord(prepareWord(espeakWord))
        if (!w.contains("ˈ")) w = caireneStress(w)
        if (clitic) w = shortenUnstressed(w)
        return w
    }
}
