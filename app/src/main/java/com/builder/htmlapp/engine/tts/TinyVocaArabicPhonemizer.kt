package com.builder.htmlapp.engine.tts

import com.builder.htmlapp.KemetoneDiacritizer
import com.builder.htmlapp.tts.TinyVocaPhones
import com.builder.htmlapp.tts.TinyVocaSymbols
import java.io.File

/**
 * Arabic text to the integer sequences a tiny-voca graph takes, for the Levantine and Saudi models.
 *
 * The models do not take text: they take phonemes from their own front end
 * (`tiny_voca.arabic_frontend`, one file per dialect). That front end is ported to
 * `com.builder.htmlapp.tts.TinyVocaText/Rules/Lexicon/LexiconSa/Frontend` and checked against the
 * Python reference: five sentences, token for token, stress and optional marks included, and the
 * audio that comes out is bit-for-bit the reference (`corr 1.000000`).
 *
 * Diacritization is the app's own `KemetoneDiacritizer` (rawi-v2 int8). The model's reference uses
 * CATT, but the owner listened to both on the same sentence and said there is no difference, so the
 * diacritizer already in the app is used and 93 MB of encoder/decoder stay out of the download.
 *
 * Nothing here throws to the caller: a failure returns null and the engine reports it, which is how
 * the app falls back to KemeTone instead of going silent.
 */
class TinyVocaArabicPhonemizer(
    modelJson: File,
    private val dialect: String = TinyVocaPhones.LEVANTINE
) : TinyVocaEngine.Phonemizer {

    private val table = TinyVocaSymbols(modelJson.readText(Charsets.UTF_8))
    private val symbols: List<String> = table.all()

    init { TinyVocaPhones.setDialect(dialect) }

    override fun phonemize(text: String): TinyVocaEngine.Phones? {
        val clean = text.trim()
        if (clean.isEmpty()) return null
        return try {
            val p = TinyVocaPhones.of(clean, table, symbols) { phrase -> KemetoneDiacritizer.diacritize(phrase) }
            if (p.size() == 0 || !p.sameLength()) null
            else TinyVocaEngine.Phones(p.tokens, p.stress)
        } catch (t: Throwable) {
            null
        }
    }
}
