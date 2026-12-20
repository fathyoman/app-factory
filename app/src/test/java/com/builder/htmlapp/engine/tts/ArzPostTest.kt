package com.builder.htmlapp.engine.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The port against the reference, word by word.
 *
 * The table below is generated, not written by hand: 91 espeak `arz` words (everyday Egyptian, plus
 * the shapes the rules exist for -- a loanword with a glide, a stem plus a stripped suffix, a
 * geminate, a CCC, a clitic before a hamza) run through the reference front end's own
 * `prepare_word`, `finish_word` and `cairene_stress`, and printed as it printed them. So this test
 * answers one question: does the Kotlin do exactly what the reference does. It does not judge
 * whether the reference is right -- that is what the phone recording is for.
 *
 * A drift fails with the word and the stage named, so the fix is local.
 */
class ArzPostTest {

    private data class Case(
        val raw: String,
        val prepared: String,
        val finished: String,
        val stressed: String
    )

    private val cases = listOf(
        Case("ʔilɡˈumʕa", "ʔilɡumʕa", "ʔilɡumʕa", "ʔilɡˈumʕa"),
        Case("idːˈunja", "iddunja", "ʔiddunja", "ʔiddˈunja"),
        Case("ʔinnahˈarda", "ʔinnaharda", "ʔinnaharda", "ʔinnahˈarda"),
        Case("fˈatħi", "fatħi", "fatħi", "fˈatħi"),
        Case("ʕˈaːjiz", "ʕaːjiz", "ʕaːjiz", "ʕˈaːjiz"),
        Case("ˈeːh", "eːh", "ʔeːh", "ʔˈeːh"),
        Case("lˈeːh", "leːh", "leːh", "lˈeːh"),
        Case("kˈida", "kida", "kida", "kˈida"),
        Case("mˈiʃ", "miʃ", "miʃ", "mˈiʃ"),
        Case("tamˈaːm", "tamaːm", "tamaːm", "tamˈaːm"),
        Case("xˈɑːlesˤ", "xɑːles", "xɑːles", "xˈɑːles"),
        Case("bˈukra", "bukra", "bukra", "bˈukra"),
        Case("ʔilʔusbˈuːʕ", "ʔilʔusbuːʕ", "ʔilʔusbuːʕ", "ʔilʔusbˈuːʕ"),
        Case("ʔiʃʃˈuɣl", "ʔiʃʃuɣl", "ʔiʃʃuɣl", "ʔiʃʃˈuɣl"),
        Case("ʔilmˈubajil", "ʔilmubajil", "ʔilmubajil", "ʔilmˈubajil"),
        Case("wuʔˈajj", "wuʔajj", "wuʔajj", "wuʔˈajj"),
        Case("fˈaːj", "faːj", "faːj", "fˈaːj"),
        Case("ʔinɡlˈiːzi", "ʔinɡliːzi", "ʔinɡiliːzi", "ʔinɡilˈiːzi"),
        Case("ʔoːnlˈaːjn", "ʔoːnlaːjn", "ʔonlajn", "ʔonlˈajn"),
        Case("sˈuːbar", "suːbar", "suːbar", "sˈuːbar"),
        Case("mˈarkit", "markit", "markit", "mˈarkit"),
        Case("takjˈiːf", "takjiːf", "takjiːf", "takjˈiːf"),
        Case("ʔisʕˈaːf", "ʔisʕaːf", "ʔisʕaːf", "ʔisʕˈaːf"),
        Case("ʃˈaʔːa", "ʃaʔʔa", "ʃaʔʔa", "ʃˈaʔʔa"),
        Case("miftˈaːħ", "miftaːħ", "miftaːħ", "miftˈaːħ"),
        Case("tilifˈoːn", "tilifoːn", "tilifoːn", "tilifˈoːn"),
        Case("rasˈaːjil", "rasaːjil", "rasaːjil", "rasˈaːjil"),
        Case("imteħˈaːn", "imteħaːn", "ʔimteħaːn", "ʔimteħˈaːn"),
        Case("nitˈaːjiɡ", "nitaːjiɡ", "nitaːjiɡ", "nitˈaːjiɡ"),
        Case("ħaɡˈaːt", "ħaɡaːt", "ħaɡaːt", "ħaɡˈaːt"),
        Case("ʕarfˈiːn", "ʕarfiːn", "ʕarfiːn", "ʕarfˈiːn"),
        Case("maːfˈiːʃ", "maːfiːʃ", "mafiːʃ", "mafˈiːʃ"),
        Case("bitˈaːʕhum", "bitaːʕhum", "bitaʕhum", "bitˈaʕhum"),
        Case("makˈanha", "makanha", "makanha", "makˈanha"),
        Case("mˈaːdːa", "maːdda", "madda", "mˈadda"),
        Case("saːʕtˈeːn", "saːʕteːn", "saʕteːn", "saʕtˈeːn"),
        Case("kˈeːsha", "keːsha", "keːsha", "kˈeːsha"),
        Case("zˈoːʔha", "zoːʔha", "zoːʔha", "zˈoːʔha"),
        Case("ʃaklˈuhum", "ʃakluhum", "ʃakluhum", "ʃaklˈuhum"),
        Case("nafsˈukum", "nafsukum", "nafsukum", "nafsˈukum"),
        Case("ʔˈultʃ", "ʔultʃ", "ʔultiʃ", "ʔˈultiʃ"),
        Case("ʔibnˈina", "ʔibnina", "ʔibnina", "ʔibnˈina"),
        Case("ʃaːfˈitha", "ʃaːfitha", "ʃaːfitha", "ʃaːfˈitha"),
        Case("ʕabdallˈaːh", "ʕabdallaːh", "ʕabdallaːh", "ʕabdallˈaːh"),
        Case("ˈaktar", "aktar", "ʔaktar", "ʔˈaktar"),
        Case("ʔizzˈaːj", "ʔizzaːj", "ʔizzaːj", "ʔizzˈaːj"),
        Case("ʔilbˈeːt", "ʔilbeːt", "ʔilbeːt", "ʔilbˈeːt"),
        Case("wuʔˈaːh", "wuʔaːh", "wuʔaːh", "wuʔˈaːh"),
        Case("tilifzjunˈaːt", "tilifzjunaːt", "tilifzijunaːt", "tilifzijunˈaːt"),
        Case("sˈanja", "sanja", "sanja", "sˈanja"),
        Case("xˈɑːsˤː", "xɑːss", "xɑːs", "xˈɑːs"),
        Case("ʔilmadrˈasa", "ʔilmadrasa", "ʔilmadrasa", "ʔilmadrˈasa"),
        Case("katˈabt", "katabt", "katabt", "katˈabt"),
        Case("katˈabtu", "katabtu", "katabtu", "katˈabtu"),
        Case("katabtˈaha", "katabtaha", "katabtaha", "katabtˈaha"),
        Case("makatabthˈumʃ", "makatabthumʃ", "makatabtuhumʃ", "makatabtuhˈumʃ"),
        Case("ʔinstaɡrˈaːm", "ʔinstaɡraːm", "ʔinsitaɡraːm", "ʔinsitaɡrˈaːm"),
        Case("bˈiːtza", "biːtza", "bitza", "bˈitza"),
        Case("ʒˈiːnz", "ʒiːnz", "ʒinz", "ʒˈinz"),
        Case("wiaːh", "wiʔaːh", "wiʔaːh", "wiʔˈaːh"),
        Case("tilifizjunaːt", "tilifizjunaːt", "tilifizjunaːt", "tilifizjunˈaːt"),
        Case("saːnja", "saːnja", "sanja", "sˈanja"),
        Case("ʕabdaːlllaːh", "ʕabdaːllaːh", "ʕabdallaːh", "ʕabdallˈaːh"),
        Case("bitaːʕhum", "bitaːʕhum", "bitaʕhum", "bitˈaʕhum"),
        Case("maːdda", "maːdda", "madda", "mˈadda"),
        Case("keːsha", "keːsha", "keːsha", "kˈeːsha"),
        Case("zoːʔha", "zoːʔha", "zoːʔha", "zˈoːʔha"),
        Case("xɑːs", "xɑːs", "xɑːs", "xˈɑːs"),
        Case("ʃakluhum", "ʃakluhum", "ʃakluhum", "ʃaklˈuhum"),
        Case("nafskum", "nafskum", "nafsukum", "nafsˈukum"),
        Case("ʔultʃ", "ʔultʃ", "ʔultiʃ", "ʔˈultiʃ"),
        Case("ibnna", "ibnna", "ʔibnina", "ʔibnˈina"),
        Case("katabtaha", "katabtaha", "katabtaha", "katabtˈaha"),
        Case("makatabtuhuːʃ", "makatabtuhuːʃ", "makatabtuhuːʃ", "makatabtuhˈuːʃ"),
        Case("ˈana", "ana", "ʔana", "ʔˈana"),
        Case("ilˈawwil", "ilawwil", "ʔilawwil", "ʔilˈawwil"),
        Case("ʔizzaːj", "ʔizzaːj", "ʔizzaːj", "ʔizzˈaːj"),
        Case("biʔʔamrak", "biʔʔamrak", "biʔamrak", "biʔˈamrak"),
        Case("ʔinstaɡraːm", "ʔinstaɡraːm", "ʔinsitaɡraːm", "ʔinsitaɡrˈaːm"),
        Case("biːtza", "biːtza", "bitza", "bˈitza"),
        Case("ʒiːnz", "ʒiːnz", "ʒinz", "ʒˈinz"),
        Case("ʃaːfitha", "ʃaːfitha", "ʃaːfitha", "ʃaːfˈitha"),
        Case("madrasa", "madrasa", "madrasa", "madrˈasa"),
        Case("katabit", "katabit", "katabit", "kˈatabit"),
        Case("katabitu", "katabitu", "katabitu", "katabˈitu"),
        Case("ʕagaBItak", "ʕaɡaBItak", "ʕaɡaBIitak", "ʕaɡaBIˈitak"),
        Case("ʔɑː", "ʔɑː", "ʔɑː", "ʔˈɑː"),
        Case("aɑ", "ɑː", "ʔɑː", "ʔˈɑː"),
        Case("aa", "aː", "ʔaː", "ʔˈaː"),
        Case("ˈalb", "alb", "ʔalb", "ʔˈalb"),
        Case("ˈilbeːt", "ilbeːt", "ʔilbeːt", "ʔilbˈeːt"),
    )

    @Test
    fun every_word_matches_the_reference_front_end() {
        val bad = ArrayList<String>()
        for (c in cases) {
            val pre = ArzPost.prepareWord(c.raw)
            if (pre != c.prepared) bad.add("prepare ${c.raw}: $pre != ${c.prepared}")
            val fin = ArzPost.finishWord(pre)
            if (fin != c.finished) bad.add("finish ${c.raw}: $fin != ${c.finished}")
            val st = ArzPost.caireneStress(fin)
            if (st != c.stressed) bad.add("stress ${c.raw}: $st != ${c.stressed}")
        }
        assertTrue(
            "the port drifted from the reference on ${bad.size} of ${cases.size} words:\n" +
                bad.joinToString("\n"),
            bad.isEmpty()
        )
    }

    @Test
    fun the_rules_the_model_needs_are_the_ones_in_the_table() {
        // Each of these is a rule the reference has and espeak does not; the value on the right is
        // what the reference prints for the word on the left.
        assertEquals("bitaʕhum", ArzPost.finishWord(ArzPost.prepareWord("bitaːʕhum")))
        assertEquals("madda", ArzPost.finishWord(ArzPost.prepareWord("maːdda")))
        assertEquals("ʔultiʃ", ArzPost.finishWord(ArzPost.prepareWord("ʔultʃ")))
        assertEquals("nafsukum", ArzPost.finishWord(ArzPost.prepareWord("nafskum")))
        assertEquals("ʔana", ArzPost.finishWord(ArzPost.prepareWord("ˈana")))
        assertEquals("biʔamrak", ArzPost.finishWord(ArzPost.prepareWord("biʔʔamrak")))
        assertEquals("wiʔaːh", ArzPost.finishWord(ArzPost.prepareWord("wiaːh")))
        assertEquals("tilifizjunaːt", ArzPost.finishWord(ArzPost.prepareWord("tilifizjunaːt")))
        assertEquals("kˈeːsha", ArzPost.caireneStress(ArzPost.finishWord(ArzPost.prepareWord("keːsha"))))
    }

    @Test
    fun a_line_keeps_its_words_and_gets_the_word_pass_each() {
        assertEquals(
            "ʔˈahlan jˈa fˈatħi ʔinnahˈarda ʔiddˈunja ħˈelwa",
            ArzPost.surfaceLine("ʔˈahlan jˈa fˈatħi\nʔinnahˈarda idːˈunja ħˈelwa")
        )
        assertEquals("", ArzPost.surfaceLine("   "))
        assertEquals("", ArzPost.surfaceLine("(arz)"))
    }

    @Test
    fun the_table_is_the_size_it_says() {
        assertTrue("the table lost cases: ${cases.size}", cases.size >= 90)
        assertTrue("no glide case", cases.any { it.raw == "tilifizjunaːt" })
        assertTrue("no geminate case", cases.any { it.raw == "idːˈunja" })
        assertTrue("no clitic case", cases.any { it.raw == "bitaːʕhum" })
        assertEquals("", ArzPost.stripMarkup("(arz)"))
        assertEquals("ɡamiːl", ArzPost.stripMarkup("(arz)ɡamiːl."))
    }

    @Test
    fun an_article_after_a_vowel_hands_its_consonant_to_the_host() {
        /* The reference on these lines: في البيت -> fi lbeːt, على الفاضي -> ʕala lfɑːdi,
           أكلت التفاحة -> ʔakalt ittuffaːħa (consonant before it: vowel kept, glottal gone). */
        assertEquals(
            "fˈi lbˈeːt",
            ArzPost.surfaceLine("fˈi ʔilbˈeːt", "في البيت")
        )
        assertEquals(
            "ʕˈala lfˈɑːdi",
            ArzPost.surfaceLine("ʕˈala ʔilfˈɑːdˤi", "على الفاضي")
        )
        assertEquals(
            "ʔakˈalt ittuffˈaːħa",
            ArzPost.surfaceLine("ʔakˈalt ʔittuffˈaːħa", "اكلت التفاحة")
        )
        /* A consonant before it keeps the article's vowel and loses only the glottal (min ilbeːt). */
        assertEquals(
            "rˈaːjeħ ilbˈeːt",
            ArzPost.surfaceLine("rˈaːjeħ ʔilbˈeːt", "رايح البيت")
        )
    }

    @Test
    fun a_word_that_is_not_an_article_keeps_its_glottal() {
        /* إن and إزاي come out of espeak as ʔiCC too, and the text is what tells them apart: the
           reference's rule reads the text word, so a phoneme-only rule would eat them. */
        assertEquals(
            "xˈɑːlid ʔˈinna",
            ArzPost.surfaceLine("xˈɑːlid ʔˈinna", "خالد إننا")
        )
        assertEquals(
            "mˈiʃ ʔˈizaj",
            ArzPost.surfaceLine("mˈiʃ ʔizaj", "مش إزاي")
        )
    }

    @Test
    fun a_line_whose_words_do_not_pair_keeps_the_word_pass_alone() {
        /* espeak spells a number out or drops a word; pairing the rest by position would elide an
           article onto the wrong host, so the line is left as the word pass made it. */
        assertEquals(
            "fˈi ʔilbˈeːt ʔiddˈunja",
            ArzPost.surfaceLine("fˈi ʔilbˈeːt ʔiddˈunja", "في البيت")
        )
    }

    @Test
    fun an_indefinite_feminine_head_takes_it_before_a_definite_partner() {
        /* sandhi.construct_state: جامعة القاهرة ɡamʕit ilqaːhira, مدرسة البنات madrˤasit ilbanaːt,
           and a place without the article counts as definite (مدينة نصر madiːnit nɑsˤr). */
        assertEquals("ɡˈamʕet ilqaːhˈira", ArzPost.surfaceLine("ɡˈamʕa ʔilqaːhˈira", "جامعة القاهرة"))
        assertEquals("madrˈasit ilbanˈaːt", ArzPost.surfaceLine("madrˈasa ʔilbanˈaːt", "مدرسة البنات"))
        assertEquals("madˈiːnit nˈɑsr", ArzPost.surfaceLine("madˈiːna nˈɑsr", "مدينة نصر"))
        assertEquals("ʃˈirkit ilkahrabˈaːʔ", ArzPost.surfaceLine("ʃˈirka ʔilkahrabˈaːʔ", "شركة الكهرباء"))
    }

    @Test
    fun the_guards_keep_a_predicate_from_becoming_a_construct() {
        /* أهم حاجة البركة: an elative before the head. حاجة حلوة النهارده: حلوة is an adjective, and
           النهارده is a definite adverb, so the ة-word is a predicate. الشقة الكبيرة: the head is
           already definite. */
        assertEquals("ʔahˈamm ħˈaːɡa lbˈaraka", ArzPost.surfaceLine("ʔˈahamm ħˈaːɡa ʔilbˈaraka", "أهم حاجة البركة"))
        assertEquals("ħˈaːɡa ħˈelwa nnahˈarda", ArzPost.surfaceLine("ħˈaːɡa ħˈelwa ʔinnahˈarda", "حاجة حلوة النهارده"))
        assertEquals("ʔiʃʃˈaʔʔa lkibˈiːra", ArzPost.surfaceLine("ʔiʃʃˈaʔʔa ʔilkibˈiːra", "الشقة الكبيرة"))
    }

    @Test
    fun the_article_after_a_consonant_loses_its_glottal_even_with_the_stress_mark_between() {
        /* The word pass places stress before these rules run, so the glottal and its vowel are split
           by ˈ (ʔˈilli). اللي is ال + لي, so after a consonant it keeps its vowel and loses only the
           glottal: the reference writes ˈilli, not ʔˈilli. */
        assertEquals(
            "mˈiʃ ʕˈaːrif ʔˈeːh ˈilli ħˈɑsɑl",
            ArzPost.surfaceLine("mˈiʃ ʕˈaːrif ˈeːh ʔˈilli ħˈɑsˤɑl", "مش عارف ايه اللي حصل")
        )
    }
}
