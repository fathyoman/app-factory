package com.builder.htmlapp.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * بوابة الكلام: كل سبب من الأسباب الخمسة بيتجاهل، والكلام المعقول بيعدي.
 */
class VoiceGateTest {

    private val now = 1_000_000L

    private fun decide(
        text: String = "اتصل بماما",
        confidence: Double = 0.8,
        ms: Long = 1200,
        lastActionAt: Long = 0,
        lastSpoken: String = "",
        lastSpokenAt: Long = 0,
        pendingConfirm: Boolean = false
    ) = VoiceGate.decide(text, confidence, ms, now, lastActionAt, lastSpoken, lastSpokenAt, pendingConfirm)

    @Test
    fun aPlainCommandPasses() {
        val d = decide()
        assertTrue(d is VoiceGate.Decision.Heard)
        assertEquals("اتصل بماما", (d as VoiceGate.Decision.Heard).text)
    }

    @Test
    fun twoLettersAreNoiseNotASentence() {
        // «لا» اللي جاية من باب بيتقفل مش أمر؛ أما «لا يا نوفا» فهي جملة قصيرة ولها رد.
        assertTrue(decide(text = "لا") is VoiceGate.Decision.Drop)
    }

    @Test
    fun aShortSentenceIsRepeatedAndAskedNotSwallowed() {
        // ٢٦ ديسمبر: السكوت عند الشك اتلغى. جملة قصيرة = نوفا تردّدها وتسأل.
        val d = decide(text = "روحي")
        assertTrue("a short sentence has to be asked back, not dropped", d is VoiceGate.Decision.Ask)
        assertEquals("روحي", (d as VoiceGate.Decision.Ask).text)
    }

    @Test
    fun weakConfidenceIsRepeatedAndAskedNotSwallowed() {
        val d = decide(confidence = 0.2)
        assertTrue("a doubtful read has to be said back, not dropped", d is VoiceGate.Decision.Ask)
        assertEquals("اتصل بماما", (d as VoiceGate.Decision.Ask).text)
    }

    @Test
    fun aBreathIsDropped() {
        assertTrue(decide(ms = 120) is VoiceGate.Decision.Drop)
    }

    @Test
    fun rightAfterAnActionIsDropped() {
        assertTrue(decide(lastActionAt = now - 500) is VoiceGate.Decision.Drop)
        assertTrue(decide(lastActionAt = now - VoiceGate.COOLDOWN_MS - 1) is VoiceGate.Decision.Heard)
    }

    @Test
    fun novaHearingItselfIsDropped() {
        /* نفس الجملة اللي قالها نوفا قبل ثانية: ده صوتها راجع في الميك. */
        val d = decide(
            text = "أيوه يا فتحي أتصل بماما",
            lastSpoken = "يا فتحي، أتصل بماما؟",
            lastSpokenAt = now - 1000
        )
        assertTrue(d is VoiceGate.Decision.Drop)
    }

    @Test
    fun theSameWordsLongAfterwardsAreNotEcho() {
        val d = decide(
            text = "أيوه يا فتحي أتصل بماما",
            lastSpoken = "يا فتحي، أتصل بماما؟",
            lastSpokenAt = now - VoiceGate.ECHO_WINDOW_MS - 1
        )
        assertTrue(d is VoiceGate.Decision.Heard)
    }

    @Test
    fun overlapIsMeasuredOnWords() {
        assertEquals(1.0, VoiceGate.overlap("أتصل بماما", "يا فتحي أتصل بماما؟"), 0.001)
        assertEquals(0.0, VoiceGate.overlap("افتح يوتيوب", "ظبطت المنبه"), 0.001)
    }

    /* ---------- الجواب القصير على سؤال معلّق (٢٦ ديسمبر) ----------
       «أيوه» كانت بتاخد Ask فبتولّد سؤال جديد للأبد، و«لا» كانت بتتشال كضجة. */
    @Test
    fun aShortYesAnswersTheOpenQuestion() {
        for (t in listOf("أيوه", "ايوه", "نعم", "تمام", "ماشي", "آه")) {
            val d = decide(text = t, pendingConfirm = true)
            assertTrue(t + " لازم يكون جواب", d is VoiceGate.Decision.Heard)
        }
    }

    @Test
    fun aShortNoAnswersTheOpenQuestion() {
        for (t in listOf("لا", "لأ", "بلاش", "مش")) {
            val d = decide(text = t, pendingConfirm = true)
            assertTrue(t + " لازم يكون جواب", d is VoiceGate.Decision.Heard)
        }
    }

    @Test
    fun withoutAnOpenQuestionAShortYesIsStillAsked() {
        assertTrue(decide(text = "أيوه", pendingConfirm = false) is VoiceGate.Decision.Ask)
    }

    @Test
    fun withoutAnOpenQuestionATwoLetterNoIsStillNoise() {
        assertTrue(decide(text = "لا", pendingConfirm = false) is VoiceGate.Decision.Drop)
    }

    @Test
    fun answerRecognisesYesAndNo() {
        assertEquals("yes", VoiceGate.answer("أيوه"))
        assertEquals("no", VoiceGate.answer("لأ"))
        assertEquals(null, VoiceGate.answer("افتح يوتيوب"))
    }
}
