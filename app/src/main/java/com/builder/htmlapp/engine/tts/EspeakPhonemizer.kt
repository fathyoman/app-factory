package com.builder.htmlapp.engine.tts

/**
 * The last seam before the graph: raw espeak output becomes the two integer arrays the model takes.
 *
 * The native side is one call — text in, IPA out — and it is injected, so the whole chain after it is
 * real code with tests: clean the IPA with the model's own rules, gate it on the model's token set,
 * turn the tokens into ids, and put each stress mark on the token that follows it.
 *
 * What is deliberately not here: any text rewriting. Numbers to words, homographs, gender agreement
 * and sandhi belong to the front end's own modules, and guessing at them in Kotlin before they are
 * ported would be a second, wrong implementation of the same thing.
 */
class EspeakPhonemizer(private val native: Native) : TinyVocaEngine.Phonemizer {

    /** The native call. Returns raw IPA, or null when it could not phonemise the text. */
    fun interface Native {
        fun phonemize(text: String): String?
    }

    override fun phonemize(text: String): TinyVocaEngine.Phones? {
        /* The counted numeral is rewritten before espeak reads it (تلات كتب, not talaːta kˈatab);
           the text handed to the later stages stays as it was typed, so the two stay aligned. */
        val spoken = ArzNumbers.shortForms(text)
        val ipa = try { native.phonemize(spoken) } catch (t: Throwable) { null } ?: return null
        /* espeak's rules run inside one dictionary word; the reference's word pass repairs what that
           leaves behind (a second long vowel, a CCC, a missing glottal onset, the stress). */
        val surface = ArzPost.surfaceLine(ipa, text)
        val cleaned = try { TinyVocaClean.clean(surface, text) } catch (e: IllegalArgumentException) { return null }
        if (cleaned.isEmpty()) { return null }
        val tokens = try { TinyVocaTokens.tokens(cleaned) } catch (e: IllegalArgumentException) { return null }
        if (tokens.isEmpty()) { return null }
        val (ids, stress) = try { TinyVocaIds.encode(tokens) } catch (e: IllegalArgumentException) { return null }
        if (ids.isEmpty()) { return null }
        return TinyVocaEngine.Phones(
            tokens = LongArray(ids.size) { ids[it].toLong() },
            stress = LongArray(stress.size) { stress[it].toLong() }
        )
    }
}
