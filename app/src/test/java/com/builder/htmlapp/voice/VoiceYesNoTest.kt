package com.builder.htmlapp.voice

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * الجواب المنطوق. القاعدة اللي بتفرق: «لأ» بتفوز لو الاتنين في نفس الجملة.
 */
class VoiceYesNoTest {

    @Test
    fun yesInEgyptian() {
        for (t in listOf("أيوه", "ايوه", "آه", "اه", "تمام", "ماشي", "اكيد", "نفّذ", "يلا")) {
            assertEquals("«$t» المفروض أيوه", VoiceYesNo.Answer.YES, VoiceYesNo.read(t))
        }
    }

    /* ٢٦ ديسمبر (مراجعة): فعل أمر («اتصل»، «ابعت») كان بيتقرا «أيوه» على أي سؤال مفتوح. */
    @Test
    fun aCommandIsNotAYes() {
        for (t in listOf("اتصل", "اتصل بماما", "ابعت للبشمهندس", "افتح النور")) {
            assertEquals("«$t» أمر مش جواب", VoiceYesNo.Answer.UNCLEAR, VoiceYesNo.readAnswer(t))
        }
    }

    @Test
    fun aLongSentenceIsNotAnAnswerEvenIfItSaysYes() {
        assertEquals(VoiceYesNo.Answer.UNCLEAR, VoiceYesNo.readAnswer("تمام، اتصل ببابا دلوقتي"))
        assertEquals(VoiceYesNo.Answer.YES, VoiceYesNo.readAnswer("تمام"))
        assertEquals(VoiceYesNo.Answer.YES, VoiceYesNo.readAnswer("ايوه يا نوفا"))
    }

    @Test
    fun noInEgyptian() {
        for (t in listOf("لأ", "لا", "بلاش", "استنى", "الغي", "بطل", "كفاية", "مش دلوقتي")) {
            assertEquals("«$t» المفروض لأ", VoiceYesNo.Answer.NO, VoiceYesNo.read(t))
        }
    }

    @Test
    fun noWinsWhenBothAreSaid() {
        assertEquals(VoiceYesNo.Answer.NO, VoiceYesNo.read("أيوه بس بلاش"))
        assertEquals(VoiceYesNo.Answer.NO, VoiceYesNo.read("تمام لأ استنى"))
    }

    @Test
    fun diacriticsAndHamzaAreTheSameWord() {
        assertEquals(VoiceYesNo.Answer.YES, VoiceYesNo.read("أَيْوَه"))
        assertEquals(VoiceYesNo.Answer.NO, VoiceYesNo.read("لَأ"))
    }

    @Test
    fun anythingElseIsUnclear() {
        assertEquals(VoiceYesNo.Answer.UNCLEAR, VoiceYesNo.read("ممكن أروح بعدين"))
        assertEquals(VoiceYesNo.Answer.UNCLEAR, VoiceYesNo.read(""))
        assertEquals(VoiceYesNo.Answer.UNCLEAR, VoiceYesNo.read("   "))
    }
}
